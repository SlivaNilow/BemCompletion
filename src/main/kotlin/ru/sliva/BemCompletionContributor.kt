package ru.sliva

import com.intellij.codeInsight.completion.*
import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.patterns.PlatformPatterns
import com.intellij.psi.PsiElement
import com.intellij.util.ProcessingContext
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Document
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.xml.XmlTag
import com.intellij.psi.xml.XmlText

class BemCompletionContributor : CompletionContributor() {

    private data class BlockContext(
        val block: String,
        val tag: XmlTag
    )

    internal companion object {

        fun findParentBlock(element: PsiElement): String? {
            return findParentBlockContext(element)?.block
        }

        fun isCompletionContext(element: PsiElement): Boolean {
            return PsiTreeUtil.getParentOfType(element, XmlText::class.java) != null
        }

        fun isPrefixChar(c: Char): Boolean {
            return (c in 'a'..'z')
                    || (c in 'A'..'Z')
                    || (c in '0'..'9')
                    || c == '-'
                    || c == '_'
        }

        /**
         * BEM-ввод начинается с точки в начале строки или сразу после тега.
         * Точка внутри предложения подсказки не открывает.
         */
        fun isBemDot(document: Document, dotOffset: Int): Boolean {

            val lineStart = document.getLineStartOffset(document.getLineNumber(dotOffset))
            val before = document.charsSequence
                .subSequence(lineStart, dotOffset)
                .toString()

            return before.isBlank() || before.trimEnd().endsWith(">")
        }

        /** блок для конкретного тега: сам тег тоже проверяется */
        fun findBlockForTag(tag: XmlTag): String? {

            val settings = tag.project.service<BemSettingsService>()
            val ignoredTags = settings.ignoredTags()
            val ignoredClasses = settings.ignoredClasses()
            val rules = settings.rules()

            var current: XmlTag? = tag

            while (current != null) {

                val attr = current.getAttribute("class")

                if (attr != null && !ignoredTags.contains(current.name.lowercase())) {

                    val firstClass = (attr.value ?: "")
                        .trim()
                        .split(Regex("\\s+"))
                        .firstOrNull { isBlockClass(it, ignoredClasses, rules) }

                    if (firstClass != null) {
                        return firstClass
                    }
                }

                current = PsiTreeUtil.getParentOfType(current, XmlTag::class.java)
            }

            return null
        }

        private fun findParentBlockContext(element: PsiElement): BlockContext? {

            var tag = PsiTreeUtil.getParentOfType(element, XmlTag::class.java)
            val settings = element.project.service<BemSettingsService>()
            val ignoredTags = settings.ignoredTags()
            val ignoredClasses = settings.ignoredClasses()
            val rules = settings.rules()

            while (tag != null) {

                val attr = tag.getAttribute("class")

                if (attr != null && !ignoredTags.contains(tag.name.lowercase())) {

                    val value = attr.value ?: ""

                    val firstClass = value
                        .trim()
                        .split(Regex("\\s+"))
                        .firstOrNull { isBlockClass(it, ignoredClasses, rules) }

                    if (firstClass != null) {
                        return BlockContext(firstClass, tag)
                    }
                }

                tag = PsiTreeUtil.getParentOfType(tag, XmlTag::class.java)
            }

            return null
        }

        private fun isBlockClass(
            cls: String,
            ignoredClasses: Set<String>,
            rules: BemSettingsService.Rules
        ): Boolean {
            return cls.isNotBlank()
                    && rules.javaScriptPrefixes.none { cls.startsWith(it) }
                    && rules.utilityPrefixes.none { cls.startsWith(it) }
                    && rules.libraryPrefixes.none { cls.startsWith(it) }
                    && !cls.contains(rules.elementSeparator)
                    && !ignoredClasses.contains(cls)
        }
    }

    private data class Variant(
        val value: String,
        val used: Boolean,
        val emmetPrefix: String?,
        val rank: Int,
        val learningInfo: String?,
        val learnedTag: String?,
        val aliases: List<String>
    )

    init {

        extend(
            CompletionType.BASIC,
            PlatformPatterns.psiElement(),
            object : CompletionProvider<CompletionParameters>() {

                override fun addCompletions(
                    parameters: CompletionParameters,
                    context: ProcessingContext,
                    result: CompletionResultSet
                ) {

                    val editor = parameters.editor
                    val document = editor.document

                    if (BemAttributeCompletion.isClassAttributeContext(parameters.position)) {
                        BemAttributeCompletion.addCompletions(
                            parameters.position,
                            parameters.offset,
                            result
                        )
                        return
                    }

                    if (!isCompletionContext(parameters.position)) {
                        return
                    }

                    val offset = parameters.offset

                    val text = document.charsSequence

                    var dot = -1

                    var i = offset - 1

                    while (i >= 0) {

                        val c = text[i]

                        if (c == '.') {
                            dot = i
                            break
                        }

                        if (c == '\n' || c == '\r')
                            break

                        /* только ASCII: иначе точка в русском тексте ловится как начало класса */
                        if (!isPrefixChar(c))
                            break

                        i--
                    }

                    if (dot >= 0 && !isBemDot(document, dot)) {
                        return
                    }

                    val prefix = if (dot >= 0)
                        text.subSequence(dot + 1, offset).toString()
                    else
                        ""

                    val blockContext = findParentBlockContext(parameters.position) ?: return
                    val block = blockContext.block

                    /*
                        Платформа фильтрует список своим матчером. Отдаём ему наш префикс,
                        иначе приходится подсовывать лишние lookup-строки и фильтровать руками.
                    */
                    val output = result.withPrefixMatcher(prefix)
                    output.restartCompletionOnAnyPrefixChange()

                    val variants = buildVariants(parameters.position, blockContext, prefix)
                    for (variant in variants) {

                        val item = variant.value

                        val hasDot = dot >= 0

                        val insertText =
                            if (variant.emmetPrefix != null)
                                variant.emmetPrefix + item
                            else if (hasDot)
                                item.substring(1)
                            else
                                item

                        var lookup = LookupElementBuilder
                            .create(insertText)
                            .withPresentableText(item)
                            .withLookupString(block)
                            .withLookupString("." + block)
                            .withLookupString(item.substring(1))
                            .withBoldness(true)

                        for (alias in variant.aliases) {
                            lookup = lookup.withLookupString(alias)
                        }

                        if (variant.learningInfo != null) {
                            lookup = lookup.withTailText(variant.learningInfo, true)
                        }

                        lookup = lookup.withInsertHandler { insertionContext, _ ->

                            if (variant.emmetPrefix != null && hasDot) {
                                val startOffset = insertionContext.startOffset

                                if (
                                    startOffset > 0
                                    && insertionContext.document.charsSequence[startOffset - 1] == '.'
                                ) {
                                    insertionContext.document.deleteString(startOffset - 1, startOffset)
                                    insertionContext.editor.caretModel.moveToOffset(
                                        insertionContext.tailOffset
                                    )
                                }
                            }

                            BemInsertSupport.expandAndContinue(insertionContext)
                        }

                        output.addElement(
                            PrioritizedLookupElement.withPriority(
                                lookup,
                                priorityOf(variant)
                            )
                        )
                    }

                    if (dot < 0) {
                        addSkeletonCompletions(
                            parameters.position,
                            blockContext,
                            output
                        )
                    }
                }

            }
        )

    }

    private fun buildVariants(
        element: PsiElement,
        blockContext: BlockContext,
        prefix: String
    ): List<Variant> {

        val result = ArrayList<Variant>()

        val settings = element.project.service<BemSettingsService>()
        val contextSuffix = findContextSuffix(element, blockContext)
        val learned = element.project
            .service<BemLearningService>()
            .rankedRows(
                contextSuffix,
                element.containingFile.virtualFile?.path,
                prefix.takeIf { it.matches(HTML_TAG_PREFIX_REGEX) }
            )
        val learnedByRow = LinkedHashMap<String, BemLearningService.RankedSuggestion>()
        learned.forEach { learnedByRow.putIfAbsent(it.row, it) }
        val modifierRows = modifierRows(element, blockContext.block, prefix)
        val configuredDictionary = dictionaryWithEmmetFallbacks(settings)
        val dictionary = (
                modifierRows.map { it.first }
                        + learned.map { it.row }
                        + configuredDictionary
                ).distinct()
        val usedSuffixes = collectUsedSuffixes(
            blockContext.tag,
            blockContext.block,
            settings.rules()
        )

        for ((rank, row) in dictionary.withIndex()) {

            val parts = row.split(".", limit = 2)
            val suffix = parts[0]

            var value = "." + blockContext.block + suffix

            if (parts.size == 2) {
                value += "." + parts[1]
            }

            result.add(
                Variant(
                    value = value,
                    used = usedSuffixes.contains(suffix),
                    emmetPrefix = settings.emmetPrefix(parts.getOrNull(1))
                        ?: learnedByRow[row]?.tag?.takeUnless { it == "div" },
                    rank = rank,
                    learningInfo = modifierRows.firstOrNull { it.first == row }?.second
                        ?: learnedByRow[row]?.let {
                            val local = if (it.local) ", current component" else ""
                            "  learned ${it.reason}: ${it.components} components, " +
                                    "${it.occurrences} uses$local"
                        },
                    learnedTag = learnedByRow[row]?.tag,
                    aliases = buildAliases(
                        suffix,
                        parts.getOrNull(1),
                        settings.emmetPrefix(parts.getOrNull(1)),
                        settings.rules()
                    )
                )
            )
        }

        return result.sortedByDescending { priorityOf(it) }
    }

    private fun dictionaryWithEmmetFallbacks(
        settings: BemSettingsService
    ): List<String> {
        val dictionary = settings.dictionary()
        val result = ArrayList(dictionary)
        val headingTemplate = dictionary.firstOrNull { row ->
            val utility = row.substringAfter(".", missingDelimiterValue = "")
            HEADING_UTILITY_REGEX.matches(utility)
        }

        if (headingTemplate != null) {
            val suffix = headingTemplate.substringBefore(".")
            for (selector in settings.emmetPrefixes().keys) {
                val utility = selector.removePrefix(".")
                if (HEADING_UTILITY_REGEX.matches(utility)) {
                    result.add("$suffix.$utility")
                }
            }
        }

        return result.distinct()
    }

    private fun buildAliases(
        suffix: String,
        utilityClasses: String?,
        emmetPrefix: String?,
        rules: BemSettingsService.Rules
    ): List<String> {
        return buildList {
            add(suffix.removePrefix(rules.elementSeparator).removePrefix("-"))
            utilityClasses
                ?.split(".")
                ?.filter { it.isNotBlank() }
                ?.forEach { add(it.trimStart('_', '-')) }
            emmetPrefix
                ?.substringBefore("[")
                ?.substringBefore(".")
                ?.takeIf { it.isNotBlank() }
                ?.let { add(it) }
        }.distinct()
    }

    private fun priorityOf(variant: Variant): Double {
        return when {
            variant.used -> 90000.0 - variant.rank
            variant.learningInfo != null -> 110000.0 - variant.rank
            else -> 100000.0 - variant.rank
        }
    }

    private fun findContextSuffix(element: PsiElement, blockContext: BlockContext): String {
        val parentTag = PsiTreeUtil.getParentOfType(element, XmlTag::class.java)
        if (parentTag == null) {
            return BemLearningService.ROOT_CONTEXT
        }
        return BemLearningService.contextForPosition(
            parentTag,
            blockContext.block,
            element.textRange.startOffset,
            element.project.service<BemSettingsService>().rules()
        )
    }

    private fun modifierRows(
        element: PsiElement,
        block: String,
        prefix: String
    ): List<Pair<String, String>> {
        val rules = element.project.service<BemSettingsService>().rules()
        if (!prefix.startsWith(block + rules.elementSeparator)) {
            return emptyList()
        }
        val suffix = prefix.removePrefix(block)
        val modifierIndex = suffix.indexOf(
            rules.modifierSeparator,
            startIndex = rules.elementSeparator.length
        )
        if (modifierIndex < 0) {
            return emptyList()
        }
        val baseSuffix = suffix.substring(0, modifierIndex)
        return element.project.service<BemLearningService>()
            .modifierSuggestions(baseSuffix)
            .map {
                it.suffix to
                        "  modifier: ${it.components} components, ${it.occurrences} uses"
            }
    }

    private fun addSkeletonCompletions(
        element: PsiElement,
        blockContext: BlockContext,
        result: CompletionResultSet
    ) {
        val context = findContextSuffix(element, blockContext)
        if (!context.endsWith(":first")) {
            return
        }
        val suggestions = element.project.service<BemLearningService>()
            .skeletonSuggestions(context)

        for ((index, skeleton) in suggestions.withIndex()) {
            val rendered = renderSkeleton(
                blockContext.block,
                skeleton.rows,
                skeleton.tags
            )
            val title = "Structure: " + skeleton.rows.joinToString(" → ") {
                it.substringBefore(".")
            }
            val lookup = LookupElementBuilder.create(rendered)
                .withPresentableText(title)
                .withTailText("  learned: ${skeleton.components} components", true)
                .withInsertHandler { insertionContext, _ ->
                    BemInsertSupport.reformatAndContinue(insertionContext)
                }
            result.addElement(
                PrioritizedLookupElement.withPriority(lookup, 105000.0 - index)
            )
        }
    }

    private fun renderSkeleton(
        block: String,
        rows: List<String>,
        tags: List<String>
    ): String {
        fun renderAt(index: Int, depth: Int): String {
            val row = rows[index]
            val tag = tags[index]
            val parts = row.split(".")
            val classes = buildList {
                add(block + parts[0])
                addAll(parts.drop(1))
            }.joinToString(" ")
            val attributes = if (tag == "button") {
                " type=\"button\" class=\"$classes\""
            } else {
                " class=\"$classes\""
            }
            if (tag in VOID_TAGS) {
                return "<$tag$attributes>"
            }
            if (index == rows.lastIndex) {
                return "<$tag$attributes></$tag>"
            }
            val indent = "\t".repeat(depth + 1)
            val closingIndent = "\t".repeat(depth)
            return buildString {
                append("<$tag$attributes>")
                append("\n")
                append(indent)
                append(renderAt(index + 1, depth + 1))
                append("\n")
                append(closingIndent)
                append("</$tag>")
            }
        }

        return renderAt(0, 0)
    }

    /**
     * Обход поддерева блока кэшируется: список нужен на каждый вызов completion,
     * а меняется только вместе с самим файлом.
     */
    private fun collectUsedSuffixes(
        tag: XmlTag,
        block: String,
        rules: BemSettingsService.Rules
    ): Set<String> {

        return CachedValuesManager.getCachedValue(tag) {

            val result = HashSet<String>()

            collectUsedSuffixes(tag, block, rules, result)

            CachedValueProvider.Result.create(
                result as Set<String>,
                tag.containingFile
            )
        }
    }

    private fun collectUsedSuffixes(
        tag: XmlTag,
        block: String,
        rules: BemSettingsService.Rules,
        result: MutableSet<String>
    ) {

        val attr = tag.getAttribute("class")
        val value = attr?.value ?: ""

        val classes = value
            .trim()
            .split(Regex("\\s+"))

        for (cls in classes) {

            if (
                cls.startsWith(block + rules.elementSeparator)
                || cls.startsWith(block + "-")
            ) {
                result.add(cls.removePrefix(block))
            }
        }

        for (subTag in tag.subTags) {
            collectUsedSuffixes(subTag, block, rules, result)
        }
    }

    private val VOID_TAGS = setOf(
        "area", "base", "br", "col", "embed", "hr", "img", "input",
        "link", "meta", "param", "source", "track", "wbr"
    )

    private val HTML_TAG_PREFIX_REGEX = Regex("""[a-z][a-z0-9-]*""")
    private val HEADING_UTILITY_REGEX = Regex("""_h[1-6]""")


}
