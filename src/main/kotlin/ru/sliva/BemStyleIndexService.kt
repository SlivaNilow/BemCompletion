package ru.sliva

import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager

/**
 * Чтение соседнего style.scss как словаря конкретного блока.
 *
 * Разбираем только структуру — вложенные селекторы вида &__element, &-child,
 * &_modifier и &._is-state. Значения свойств не интересуют, поэтому обходимся
 * построчным разбором без подключения CSS PSI.
 */
@Service(Service.Level.PROJECT)
class BemStyleIndexService(private val project: Project) {

    data class StyleEntry(
        /** строка вида "__title" или "-arrow" */
        val suffix: String,
        /** вложенные суффиксы: для "-arrow" это "__line" */
        val children: List<String>,
        val modifiers: List<String>,
        val states: List<String>
    )

    data class StyleFile(
        val root: String?,
        val entries: List<StyleEntry>
    ) {
        fun contains(suffix: String): Boolean {
            if (entries.any { it.suffix == suffix }) {
                return true
            }
            return entries.any { entry ->
                entry.children.any { entry.suffix + it == suffix }
            }
        }

        fun allSuffixes(): List<String> {
            return buildList {
                for (entry in entries) {
                    add(entry.suffix)
                    entry.children.forEach { add(entry.suffix + it) }
                }
            }
        }
    }

    /** суффиксы, уже описанные в стилях блока, в порядке появления в файле */
    fun suffixesFor(element: PsiElement): List<String> {
        return styleFileFor(element)?.allSuffixes().orEmpty()
    }

    fun styleFileFor(element: PsiElement): StyleFile? {
        val templateFile = element.containingFile?.virtualFile ?: return null
        return styleFileFor(templateFile)
    }

    fun styleFileFor(templateFile: VirtualFile): StyleFile? {
        val styleVirtualFile = findStyleFile(templateFile) ?: return null
        val text = readText(styleVirtualFile) ?: return null
        return parse(text)
    }

    fun findStyleFile(templateFile: VirtualFile): VirtualFile? {
        val directory = templateFile.parent ?: return null
        val names = project.service<BemSettingsService>().styleFileNames()

        for (name in names) {
            val candidate = directory.findChild(name)
            if (candidate != null && candidate.isValid && !candidate.isDirectory) {
                return candidate
            }
        }

        return null
    }

    private fun readText(file: VirtualFile): String? {
        val psi = PsiManager.getInstance(project).findFile(file)
        if (psi != null) {
            return psi.text
        }
        return try {
            String(file.contentsToByteArray(), file.charset)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Разбор построчный: считаем глубину по фигурным скобкам и запоминаем,
     * какие & -селекторы объявлены на первом и втором уровне внутри корня.
     */
    fun parse(text: String): StyleFile {

        var root: String? = null
        var depth = 0
        var rootDepth = -1

        val entries = LinkedHashMap<String, MutableStyleEntry>()
        var current: MutableStyleEntry? = null
        var currentDepth = -1

        for (rawLine in text.lines()) {

            val line = stripComment(rawLine).trim()

            if (line.isEmpty()) {
                continue
            }

            val opens = line.count { it == '{' }
            val closes = line.count { it == '}' }

            if (opens > 0) {

                val selector = line.substringBefore("{").trim()

                if (depth == 0 && root == null && selector.startsWith(".")) {
                    root = selector
                        .removePrefix(".")
                        .substringBefore(" ")
                        .substringBefore(",")
                        .substringBefore(":")
                    rootDepth = depth
                }

                if (root != null && depth == rootDepth + 1) {
                    val suffix = suffixOf(selector)
                    if (suffix != null) {
                        current = entries.getOrPut(suffix) { MutableStyleEntry(suffix) }
                        currentDepth = depth
                    }
                } else if (current != null && depth == currentDepth + 1) {
                    val suffix = suffixOf(selector)
                    if (suffix != null) {
                        current.add(suffix)
                    }
                }
            }

            depth += opens - closes

            if (current != null && depth <= currentDepth) {
                current = null
                currentDepth = -1
            }

            if (depth <= rootDepth) {
                rootDepth = -1
            }
        }

        return StyleFile(
            root = root,
            entries = entries.values.map { it.toEntry() }
        )
    }

    private fun stripComment(line: String): String {
        val index = line.indexOf("//")
        return if (index >= 0) line.substring(0, index) else line
    }

    /** "&__title" -> "__title", "&-arrow" -> "-arrow", всё остальное -> null */
    private fun suffixOf(selector: String): String? {

        val cleaned = selector
            .substringBefore(",")
            .trim()

        if (!cleaned.startsWith("&")) {
            return null
        }

        val tail = cleaned.removePrefix("&").trim()

        if (tail.isEmpty() || !(tail.startsWith("_") || tail.startsWith("-"))) {
            return null
        }

        if (tail.startsWith("._")) {
            return null
        }

        val stop = tail.indexOfFirst { it == ' ' || it == ':' || it == '.' || it == '[' }
        val suffix = if (stop >= 0) tail.substring(0, stop) else tail

        return suffix.takeIf { it.isNotBlank() }
    }

    private class MutableStyleEntry(val suffix: String) {

        private val children = LinkedHashSet<String>()
        private val modifiers = LinkedHashSet<String>()
        private val states = LinkedHashSet<String>()

        fun add(nested: String) {
            when {
                nested.startsWith("__") -> children.add(nested)
                nested.startsWith("_is-") -> states.add(nested)
                nested.startsWith("_") -> modifiers.add(nested)
                else -> children.add(nested)
            }
        }

        fun toEntry(): StyleEntry {
            return StyleEntry(
                suffix = suffix,
                children = children.toList(),
                modifiers = modifiers.toList(),
                states = states.toList()
            )
        }
    }
}
