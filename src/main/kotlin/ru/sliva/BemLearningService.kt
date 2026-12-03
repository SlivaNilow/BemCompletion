package ru.sliva

import com.google.gson.GsonBuilder
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.StartupActivity
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.xml.XmlTag
import com.intellij.util.Alarm
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean

@Service(Service.Level.PROJECT)
class BemLearningService(private val project: Project) : Disposable {

    data class PatternStat(
        var row: String = "",
        var context: String = ROOT_CONTEXT,
        var tag: String = "div",
        var occurrences: Int = 0,
        var components: Int = 0,
        var files: MutableList<String> = mutableListOf()
    )

    data class ModifierStat(
        var baseSuffix: String = "",
        var modifier: String = "",
        var occurrences: Int = 0,
        var components: Int = 0
    )

    data class SkeletonStat(
        var context: String = ROOT_CONTEXT,
        var rows: MutableList<String> = mutableListOf(),
        var tags: MutableList<String> = mutableListOf(),
        var nested: Boolean = true,
        var occurrences: Int = 0,
        var components: Int = 0
    )

    data class Profile(
        var projectKey: String = "",
        var rulesSignature: String = "",
        var patterns: MutableList<PatternStat> = mutableListOf(),
        var modifiers: MutableList<ModifierStat> = mutableListOf(),
        var skeletons: MutableList<SkeletonStat> = mutableListOf()
    )

    data class LearningDatabase(
        var version: Int = DATABASE_VERSION,
        var profiles: MutableMap<String, Profile> = linkedMapOf()
    )

    data class RankedSuggestion(
        val row: String,
        val tag: String,
        val components: Int,
        val occurrences: Int,
        val reason: String,
        val local: Boolean
    )

    data class ModifierSuggestion(
        val suffix: String,
        val components: Int,
        val occurrences: Int
    )

    data class SkeletonSuggestion(
        val rows: List<String>,
        val tags: List<String>,
        val nested: Boolean,
        val components: Int
    )

    private data class ParsedBem(
        val block: String,
        val baseSuffix: String,
        val modifier: String?
    )

    private data class Count(
        var occurrences: Int = 0,
        val files: MutableSet<String> = linkedSetOf()
    )

    private data class FileAnalysis(
        val patterns: Map<String, Int>,
        val modifiers: Map<String, Int>,
        val skeletons: Map<String, Int>
    )

    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val logger = Logger.getInstance(BemLearningService::class.java)
    private val alarm = Alarm(Alarm.ThreadToUse.POOLED_THREAD, this)
    private val scanScheduled = AtomicBoolean(false)
    private val lock = Any()

    @Volatile
    private var database = LearningDatabase()

    @Volatile
    private var initialized = false

    @Volatile
    private var status = "Learning is disabled"

    fun initialize() {
        if (initialized) return
        initialized = true
        loadDatabase()

        EditorFactory.getInstance().eventMulticaster.addDocumentListener(
            object : DocumentListener {
                override fun documentChanged(event: DocumentEvent) {
                    if (isTemplateDocument(event.document)) scheduleRescan()
                }
            },
            this
        )

        project.messageBus.connect(this).subscribe(
            VirtualFileManager.VFS_CHANGES,
            object : BulkFileListener {
                override fun after(events: List<VFileEvent>) {
                    if (events.any { isTemplatePath(it.path) }) scheduleRescan()
                }
            }
        )

        scheduleRescan()
    }

    fun scheduleRescan() {
        if (project.isDisposed || !scanScheduled.compareAndSet(false, true)) return
        status = "Learning database rebuild scheduled"
        alarm.addRequest({
            scanScheduled.set(false)
            rescan()
        }, RESCAN_DELAY_MS)
    }

    fun clearCurrentProfile() {
        val profileId = project.service<BemSettingsState>().getLearningProfileId()
        synchronized(lock) {
            database.profiles.remove(profileId)
        }
        saveDatabase()
        status = "Current project profile cleared"
    }

    fun statisticsText(): String {
        val settings = project.service<BemSettingsState>()
        if (!isLearningEnabled(settings)) {
            return "Learning is disabled. Fill Source directory and Portable learning file."
        }
        val rulesSignature = project.service<BemSettingsService>().rules().signature()
        val profiles = synchronized(lock) {
            database.profiles.values.filter { it.rulesSignature == rulesSignature }
        }
        val patterns = profiles.sumOf { it.patterns.size }
        val modifiers = profiles.sumOf { it.modifiers.size }
        val skeletons = profiles.sumOf { it.skeletons.size }
        return buildString {
            appendLine(status)
            appendLine("Compatible profiles: ${profiles.size}")
            appendLine("Patterns: $patterns")
            appendLine("Modifiers: $modifiers")
            appendLine("Skeletons: $skeletons")
            appendLine()
            profiles.flatMap { it.patterns }
                .sortedWith(
                    compareByDescending<PatternStat> { it.components }
                        .thenByDescending { it.occurrences }
                )
                .take(100)
                .forEach {
                    appendLine(
                        "${it.context} | <${it.tag}> | ${it.row} | " +
                                "${it.components} components / ${it.occurrences} uses"
                    )
                }
        }
    }

    fun rankedRows(
        context: String,
        currentFile: String?,
        typedTag: String?
    ): List<RankedSuggestion> {
        val settings = project.service<BemSettingsState>()
        if (!isLearningEnabled(settings)) return emptyList()
        val ignoredRows = settings.getIgnoredLearnedPatterns()
        val localFile = currentFileKey(currentFile, settings)

        val signature = project.service<BemSettingsService>().rules().signature()
        val allPatterns = synchronized(lock) {
            database.profiles.values
                .filter { it.rulesSignature == signature }
                .flatMap { it.patterns }
                .filter { it.row !in ignoredRows }
                .map { it.copy(files = it.files.toMutableList()) }
        }
        val tagPatterns = if (typedTag == null) {
            allPatterns
        } else {
            allPatterns.filter { it.tag.startsWith(typedTag) }
        }

        var selectedContext = context
        var contextual = collectContext(tagPatterns, selectedContext, localFile)
        if (contextual.isEmpty()) {
            selectedContext = fallbackContext(context)
            contextual = collectContext(tagPatterns, selectedContext, localFile)
        }
        if (contextual.isEmpty() && typedTag != null) {
            selectedContext = TAG_CONTEXT_PREFIX + typedTag
            contextual = collectAll(tagPatterns, localFile)
        }

        return contextual.values
            .sortedWith(
                compareByDescending<RankedSuggestion> { it.local }
                    .thenByDescending { it.components }
                    .thenByDescending { it.occurrences }
                    .thenBy { it.row }
            )
            .take(MAX_CONTEXT_SUGGESTIONS)
            .map { it.copy(reason = describeContext(selectedContext)) }
    }

    private fun collectAll(
        patterns: List<PatternStat>,
        currentFile: String?
    ): Map<String, RankedSuggestion> {
        val result = linkedMapOf<String, RankedSuggestion>()
        for (pattern in patterns) {
            val key = pattern.tag + KEY_SEPARATOR + pattern.row
            val old = result[key]
            result[key] = RankedSuggestion(
                row = pattern.row,
                tag = pattern.tag,
                components = (old?.components ?: 0) + pattern.components,
                occurrences = (old?.occurrences ?: 0) + pattern.occurrences,
                reason = "",
                local = (old?.local == true) ||
                        (currentFile != null && currentFile in pattern.files)
            )
        }
        return result
    }

    fun modifierSuggestions(baseSuffix: String): List<ModifierSuggestion> {
        val settings = project.service<BemSettingsState>()
        if (!isLearningEnabled(settings)) return emptyList()
        val signature = project.service<BemSettingsService>().rules().signature()
        val counts = HashMap<String, Pair<Int, Int>>()

        synchronized(lock) {
            database.profiles.values
                .filter { it.rulesSignature == signature }
                .flatMap { it.modifiers }
                .filter { it.baseSuffix == baseSuffix }
                .forEach {
                    val old = counts[it.modifier] ?: (0 to 0)
                    counts[it.modifier] =
                        old.first + it.components to old.second + it.occurrences
                }
        }

        return counts.map { (modifier, count) ->
            ModifierSuggestion(baseSuffix + modifier, count.first, count.second)
        }.sortedWith(
            compareByDescending<ModifierSuggestion> { it.components }
                .thenByDescending { it.occurrences }
        )
    }

    fun skeletonSuggestions(context: String): List<SkeletonSuggestion> {
        val settings = project.service<BemSettingsState>()
        if (!isLearningEnabled(settings)) return emptyList()
        val signature = project.service<BemSettingsService>().rules().signature()
        val counts = HashMap<String, SkeletonSuggestion>()

        synchronized(lock) {
            database.profiles.values
                .filter { it.rulesSignature == signature }
                .flatMap { it.skeletons }
                .filter { it.context == context }
                .forEach {
                    val key = it.tags.joinToString(",") + "|" + it.rows.joinToString(",")
                    val old = counts[key]
                    counts[key] = SkeletonSuggestion(
                        rows = it.rows,
                        tags = it.tags,
                        nested = it.nested,
                        components = (old?.components ?: 0) + it.components
                    )
                }
        }

        return counts.values.sortedByDescending { it.components }.take(MAX_SKELETONS)
    }

    private fun collectContext(
        patterns: List<PatternStat>,
        context: String,
        currentFile: String?
    ): Map<String, RankedSuggestion> {
        val result = linkedMapOf<String, RankedSuggestion>()
        for (pattern in patterns) {
            if (pattern.context != context) continue
            val key = pattern.tag + KEY_SEPARATOR + pattern.row
            val old = result[key]
            result[key] = RankedSuggestion(
                row = pattern.row,
                tag = pattern.tag,
                components = (old?.components ?: 0) + pattern.components,
                occurrences = (old?.occurrences ?: 0) + pattern.occurrences,
                reason = "",
                local = (old?.local == true) ||
                        (currentFile != null && currentFile in pattern.files)
            )
        }
        return result
    }

    private fun rescan() {
        val settings = project.service<BemSettingsState>()
        if (!isLearningEnabled(settings)) {
            synchronized(lock) { database = LearningDatabase() }
            status = "Learning is disabled"
            return
        }

        val source = resolveProjectPath(settings.getSourcePath()) ?: return
        if (!Files.isDirectory(source)) {
            status = "Source directory does not exist: $source"
            logger.warn(status)
            synchronized(lock) { database = LearningDatabase() }
            return
        }

        loadDatabase()
        val templateNames = settings.getTemplateFileNames()
        val exclusions = resolveExclusions(source, settings.getExcludedPaths())
        val paths = try {
            Files.walk(source).use { stream ->
                stream.filter {
                    Files.isRegularFile(it)
                            && it.fileName.toString() in templateNames
                            && exclusions.none { excluded -> it.normalize().startsWith(excluded) }
                }.toList()
            }
        } catch (error: Exception) {
            status = "Unable to scan source directory"
            logger.warn(status, error)
            return
        }

        val rules = project.service<BemSettingsService>().rules()
        val profile = try {
            ReadAction.compute<Profile, RuntimeException> {
                buildProfile(paths, source, rules)
            }
        } catch (error: Exception) {
            status = "Unable to analyze templates: ${error.message}"
            logger.warn(status, error)
            return
        }

        synchronized(lock) {
            database.profiles.entries.removeIf {
                it.key != settings.getLearningProfileId()
                        && it.value.projectKey == profile.projectKey
            }
            database.profiles[settings.getLearningProfileId()] = profile
        }
        saveDatabase()
        status = "Analyzed ${paths.size} templates"
    }

    private fun buildProfile(
        paths: List<Path>,
        source: Path,
        rules: BemSettingsService.Rules
    ): Profile {
        val patternCounts = HashMap<String, Count>()
        val modifierCounts = HashMap<String, Count>()
        val skeletonCounts = HashMap<String, Count>()

        for (path in paths) {
            val relative = source.relativize(path).toString().replace('\\', '/')
            val analysis = analyzeTemplate(path, rules)
            mergeCounts(patternCounts, analysis.patterns, relative)
            mergeCounts(modifierCounts, analysis.modifiers, relative)
            mergeCounts(skeletonCounts, analysis.skeletons, relative)
        }

        return Profile(
            projectKey = project.basePath.orEmpty().replace('\\', '/'),
            rulesSignature = rules.signature(),
            patterns = patternCounts.map { (key, count) ->
                val parts = key.split(KEY_SEPARATOR)
                PatternStat(
                    context = parts[0],
                    tag = parts[1],
                    row = parts[2],
                    occurrences = count.occurrences,
                    components = count.files.size,
                    files = count.files.toMutableList()
                )
            }.toMutableList(),
            modifiers = modifierCounts.map { (key, count) ->
                val parts = key.split(KEY_SEPARATOR)
                ModifierStat(
                    baseSuffix = parts[0],
                    modifier = parts[1],
                    occurrences = count.occurrences,
                    components = count.files.size
                )
            }.toMutableList(),
            skeletons = skeletonCounts.map { (key, count) ->
                val parts = key.split(KEY_SEPARATOR)
                SkeletonStat(
                    context = parts[0],
                    tags = parts[1].split(SKELETON_SEPARATOR).toMutableList(),
                    rows = parts[2].split(SKELETON_SEPARATOR).toMutableList(),
                    nested = true,
                    occurrences = count.occurrences,
                    components = count.files.size
                )
            }.toMutableList()
        )
    }

    private fun mergeCounts(
        target: MutableMap<String, Count>,
        source: Map<String, Int>,
        file: String
    ) {
        for ((key, occurrences) in source) {
            target.getOrPut(key) { Count() }.apply {
                this.occurrences += occurrences
                files.add(file)
            }
        }
    }

    private fun analyzeTemplate(
        path: Path,
        rules: BemSettingsService.Rules
    ): FileAnalysis {
        val patterns = HashMap<String, Int>()
        val modifiers = HashMap<String, Int>()
        val skeletons = HashMap<String, Int>()
        val virtualFile = LocalFileSystem.getInstance().findFileByNioFile(path)
            ?: return FileAnalysis(patterns, modifiers, skeletons)
        val psiFile = PsiManager.getInstance(project).findFile(virtualFile)
            ?: return FileAnalysis(patterns, modifiers, skeletons)
        val tags = linkedSetOf<XmlTag>()
        psiFile.viewProvider.allFiles.forEach {
            tags.addAll(PsiTreeUtil.findChildrenOfType(it, XmlTag::class.java))
        }

        for (tag in tags) {
            val classes = staticClasses(tag)
            val utilities = classes.filter { isUtilityClass(it, rules) }

            for (cls in classes) {
                val bem = parseBemClass(cls, rules) ?: continue
                val context = contextForTag(tag, bem.block, rules)
                val row = buildRow(bem.baseSuffix, utilities)
                for (storedContext in listOf(context, fallbackContext(context)).distinct()) {
                    val key = listOf(storedContext, tag.name.lowercase(), row)
                        .joinToString(KEY_SEPARATOR)
                    patterns[key] = (patterns[key] ?: 0) + 1
                }
                if (bem.modifier != null) {
                    val key = bem.baseSuffix + KEY_SEPARATOR + bem.modifier
                    modifiers[key] = (modifiers[key] ?: 0) + 1
                }
            }
        }

        for (parent in tags) {
            val block = findTagBlock(parent, rules) ?: continue
            val chain = firstChildChain(parent, block, rules)
            if (chain.size >= 2) {
                val context = contextForPosition(
                    parent,
                    block,
                    parent.textRange.startOffset + 1,
                    rules
                )
                val key = listOf(
                    context,
                    chain.joinToString(SKELETON_SEPARATOR) { it.first },
                    chain.joinToString(SKELETON_SEPARATOR) { it.second }
                ).joinToString(KEY_SEPARATOR)
                skeletons[key] = (skeletons[key] ?: 0) + 1
            }
        }

        return FileAnalysis(patterns, modifiers, skeletons)
    }

    private fun firstChildChain(
        parent: XmlTag,
        block: String,
        rules: BemSettingsService.Rules
    ): List<Pair<String, String>> {
        val result = ArrayList<Pair<String, String>>()
        var current = parent

        while (result.size < MAX_SKELETON_LENGTH) {
            val next = current.subTags.firstNotNullOfOrNull { child ->
                val classes = staticClasses(child)
                val bem = classes.mapNotNull { parseBemClass(it, rules) }
                    .firstOrNull { it.block == block }
                    ?: return@firstNotNullOfOrNull null
                child to buildRow(
                    bem.baseSuffix,
                    classes.filter { isUtilityClass(it, rules) }
                )
            } ?: break

            result.add(next.first.name.lowercase() to next.second)
            current = next.first
        }

        return result
    }

    private fun loadDatabase() {
        val settings = project.service<BemSettingsState>()
        if (!isLearningEnabled(settings)) return
        val path = learningFilePath() ?: return
        if (!Files.isRegularFile(path)) {
            synchronized(lock) { database = LearningDatabase() }
            return
        }
        try {
            val loaded = gson.fromJson(Files.readString(path), LearningDatabase::class.java)
            synchronized(lock) {
                database = if (loaded?.version == DATABASE_VERSION) loaded
                else LearningDatabase()
            }
        } catch (error: Exception) {
            status = "Unable to read learning database"
            logger.warn("$status: $path", error)
        }
    }

    private fun saveDatabase() {
        val path = learningFilePath() ?: return
        val json = synchronized(lock) { gson.toJson(database) }
        try {
            path.parent?.let { Files.createDirectories(it) }
            val temporary = path.resolveSibling(path.fileName.toString() + ".tmp")
            Files.writeString(temporary, json)
            try {
                Files.move(
                    temporary,
                    path,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Exception) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (error: Exception) {
            status = "Unable to write learning database"
            logger.warn("$status: $path", error)
        }
    }

    private fun learningFilePath(): Path? {
        val settings = project.service<BemSettingsState>()
        if (!isLearningEnabled(settings)) return null
        return resolveProjectPath(settings.getLearningFile())
    }

    private fun isLearningEnabled(settings: BemSettingsState): Boolean {
        return settings.getSourcePath().isNotBlank()
                && settings.getLearningFile().isNotBlank()
                && settings.getTemplateFileNames().isNotEmpty()
    }

    private fun resolveProjectPath(value: String): Path? {
        if (value.isBlank()) return null
        return try {
            val path = Path.of(value)
            if (path.isAbsolute) path.normalize()
            else project.basePath?.let { Path.of(it).resolve(path).normalize() }
        } catch (error: Exception) {
            logger.warn("Invalid BEM path: $value", error)
            null
        }
    }

    private fun resolveExclusions(source: Path, values: List<String>): List<Path> {
        return values.mapNotNull {
            try {
                val path = Path.of(it)
                if (path.isAbsolute) path.normalize() else source.resolve(path).normalize()
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun currentFileKey(path: String?, settings: BemSettingsState): String? {
        if (path == null) return null
        val source = resolveProjectPath(settings.getSourcePath()) ?: return null
        return try {
            val file = Path.of(path).normalize()
            if (file.startsWith(source)) {
                source.relativize(file).toString().replace('\\', '/')
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun isTemplateDocument(document: Document): Boolean {
        val file = FileDocumentManager.getInstance().getFile(document) ?: return false
        return isTemplatePath(file.path)
    }

    private fun isTemplatePath(path: String): Boolean {
        val settings = project.service<BemSettingsState>()
        if (!isLearningEnabled(settings)) return false
        val normalized = try {
            Path.of(path).normalize()
        } catch (_: Exception) {
            return false
        }
        if (normalized.fileName?.toString() !in settings.getTemplateFileNames()) return false
        val source = resolveProjectPath(settings.getSourcePath()) ?: return false
        return normalized.startsWith(source)
    }

    override fun dispose() = Unit

    companion object {
        const val ROOT_CONTEXT = "@root"

        fun contextForPosition(
            parentTag: XmlTag,
            block: String,
            offset: Int,
            rules: BemSettingsService.Rules
        ): String {
            val parentBem = staticClasses(parentTag)
                .mapNotNull { parseBemClass(it, rules) }
                .firstOrNull { it.block == block }
            val parentContext = parentBem?.baseSuffix ?: ROOT_CONTEXT
            val previousSuffix = parentTag.subTags.asSequence()
                .filter { it.textRange.startOffset < offset }
                .mapNotNull { child ->
                    staticClasses(child)
                        .mapNotNull { parseBemClass(it, rules) }
                        .firstOrNull { it.block == block }
                        ?.baseSuffix
                }
                .lastOrNull()
            return if (previousSuffix == null) {
                "$parentContext$FIRST_SUFFIX"
            } else {
                "$parentContext$AFTER_SEPARATOR$previousSuffix"
            }
        }

        private fun contextForTag(
            tag: XmlTag,
            block: String,
            rules: BemSettingsService.Rules
        ): String {
            val parent = tag.parentTag ?: return "$ROOT_CONTEXT$FIRST_SUFFIX"
            return contextForPosition(parent, block, tag.textRange.startOffset, rules)
        }

        private fun fallbackContext(context: String): String {
            val after = context.indexOf(AFTER_SEPARATOR)
            if (after >= 0) return context.substring(0, after)
            return context.removeSuffix(FIRST_SUFFIX)
        }

        private fun describeContext(context: String): String {
            if (context.startsWith(TAG_CONTEXT_PREFIX)) {
                return "for <${context.removePrefix(TAG_CONTEXT_PREFIX)}>"
            }
            val after = context.indexOf(AFTER_SEPARATOR)
            if (after >= 0) {
                return "after " + context.substring(after + AFTER_SEPARATOR.length)
            }
            if (context.endsWith(FIRST_SUFFIX)) {
                val parent = context.removeSuffix(FIRST_SUFFIX)
                return if (parent == ROOT_CONTEXT) "first in block" else "first in $parent"
            }
            return if (context == ROOT_CONTEXT) "in block" else "in $context"
        }

        private fun staticClasses(tag: XmlTag): List<String> {
            return tag.getAttributeValue("class").orEmpty()
                .trim()
                .split(WHITESPACE_REGEX)
                .filter { STATIC_CLASS_REGEX.matches(it) }
        }

        private fun parseBemClass(
            cls: String,
            rules: BemSettingsService.Rules
        ): ParsedBem? {
            val separatorIndex = cls.indexOf(rules.elementSeparator)
            if (separatorIndex <= 0) return null
            val block = cls.substring(0, separatorIndex)
            val suffix = cls.substring(separatorIndex)
            val modifierIndex = suffix.indexOf(
                rules.modifierSeparator,
                startIndex = rules.elementSeparator.length
            )
            return if (modifierIndex >= 0) {
                ParsedBem(
                    block,
                    suffix.substring(0, modifierIndex),
                    suffix.substring(modifierIndex)
                )
            } else {
                ParsedBem(block, suffix, null)
            }
        }

        private fun findTagBlock(
            tag: XmlTag,
            rules: BemSettingsService.Rules
        ): String? {
            val classes = staticClasses(tag)
            return classes.firstOrNull { cls ->
                !cls.contains(rules.elementSeparator)
                        && rules.javaScriptPrefixes.none { cls.startsWith(it) }
                        && rules.utilityPrefixes.none { cls.startsWith(it) }
                        && rules.libraryPrefixes.none { cls.startsWith(it) }
            } ?: classes.mapNotNull { parseBemClass(it, rules) }.firstOrNull()?.block
        }

        private fun isUtilityClass(
            cls: String,
            rules: BemSettingsService.Rules
        ): Boolean {
            return !cls.startsWith(rules.elementSeparator)
                    && rules.utilityPrefixes.any { cls.startsWith(it) }
        }

        private fun buildRow(baseSuffix: String, utilities: List<String>): String {
            return if (utilities.isEmpty()) baseSuffix
            else baseSuffix + utilities.joinToString(separator = ".", prefix = ".")
        }

        private const val DATABASE_VERSION = 7
        private const val RESCAN_DELAY_MS = 600
        private const val MAX_CONTEXT_SUGGESTIONS = 3
        private const val MAX_SKELETONS = 2
        private const val MAX_SKELETON_LENGTH = 3
        private const val KEY_SEPARATOR = "\u0001"
        private const val SKELETON_SEPARATOR = "\u0002"
        private const val FIRST_SUFFIX = ":first"
        private const val AFTER_SEPARATOR = ":after="
        private const val TAG_CONTEXT_PREFIX = "@tag:"
        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val STATIC_CLASS_REGEX = Regex("""[A-Za-z_][A-Za-z0-9_-]*""")
    }
}

class BemLearningStartupActivity : StartupActivity.DumbAware {
    override fun runActivity(project: Project) {
        project.service<BemLearningService>().initialize()
    }
}
