package ru.sliva

import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.completion.PrioritizedLookupElement
import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.openapi.components.service
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.xml.XmlAttribute
import com.intellij.psi.xml.XmlAttributeValue
import com.intellij.psi.xml.XmlTag

/**
 * Подсказки внутри class="…": доклассить уже набранный тег.
 * Здесь нет ни точки, ни Emmet — вставляется голое имя класса.
 */
object BemAttributeCompletion {

    private const val ELEMENT_PRIORITY = 100000.0
    private const val JS_PRIORITY = 95000.0
    private const val STATE_PRIORITY = 90000.0

    fun isClassAttributeContext(element: PsiElement): Boolean {
        return findClassAttribute(element) != null
    }

    fun addCompletions(
        element: PsiElement,
        offset: Int,
        result: CompletionResultSet
    ) {

        val attribute = findClassAttribute(element) ?: return
        val tag = attribute.parent as? XmlTag ?: return

        val document = element.containingFile.viewProvider.document ?: return
        val prefix = currentWord(document.charsSequence, offset)

        /*
            Блок ищем от родителя, а не от самого тега: элементы блока живут
            на потомках, и на собственном теге предлагать block__element нечего.
        */
        val parentTag = PsiTreeUtil.getParentOfType(tag, XmlTag::class.java) ?: return
        val block = BemCompletionContributor.findBlockForTag(parentTag) ?: return

        val settings = element.project.service<BemSettingsService>()
        val rules = settings.rules()
        val existing = existingClasses(attribute, offset, document.charsSequence)

        val output = result.withPrefixMatcher(prefix)
        output.restartCompletionOnAnyPrefixChange()

        addElementClasses(element, block, existing, output)
        addJavaScriptHooks(tag, block, existing, rules, output)
        addStateClasses(settings, existing, output)
    }

    /** block__element плюс сопутствующие utility-классы одной вставкой */
    private fun addElementClasses(
        element: PsiElement,
        block: String,
        existing: Set<String>,
        result: CompletionResultSet
    ) {

        val settings = element.project.service<BemSettingsService>()
        val rows = LinkedHashSet<String>()

        rows.addAll(element.project.service<BemStyleIndexService>().suffixesFor(element))
        rows.addAll(settings.dictionary())

        for ((index, row) in rows.withIndex()) {

            val parts = row.split(".", limit = 2)
            val suffix = parts[0]

            if (suffix.isBlank()) {
                continue
            }

            val classes = buildList {
                add(block + suffix)
                parts.getOrNull(1)
                    ?.split(".")
                    ?.filter { it.isNotBlank() }
                    ?.forEach { add(it) }
            }

            if (classes.any { existing.contains(it) }) {
                continue
            }

            val text = classes.joinToString(" ")

            result.addElement(
                PrioritizedLookupElement.withPriority(
                    LookupElementBuilder.create(text)
                        .withPresentableText(text)
                        .withLookupString(suffix.trimStart('_', '-'))
                        .withBoldness(true),
                    ELEMENT_PRIORITY - index
                )
            )
        }
    }

    /**
     * Хук по правилам — js-block-part, а не js-block__part.
     * Имя собирается из BEM-классов самого тега, поэтому оно всегда согласовано.
     */
    private fun addJavaScriptHooks(
        tag: XmlTag,
        block: String,
        existing: Set<String>,
        rules: BemSettingsService.Rules,
        result: CompletionResultSet
    ) {

        val prefix = rules.javaScriptPrefixes.firstOrNull() ?: return
        val hooks = LinkedHashSet<String>()

        for (cls in classesOf(tag)) {

            if (!cls.startsWith(block)) {
                continue
            }

            val suffix = cls.removePrefix(block)
                .removePrefix(rules.elementSeparator)
                .replace(rules.elementSeparator, "-")
                .replace(rules.modifierSeparator, "-")
                .trim('-')

            hooks.add(
                if (suffix.isBlank()) prefix + block else "$prefix$block-$suffix"
            )
        }

        if (hooks.isEmpty()) {
            hooks.add(prefix + block)
        }

        for ((index, hook) in hooks.withIndex()) {

            if (existing.contains(hook)) {
                continue
            }

            result.addElement(
                PrioritizedLookupElement.withPriority(
                    LookupElementBuilder.create(hook)
                        .withTailText("  js hook", true),
                    JS_PRIORITY - index
                )
            )
        }
    }

    private fun addStateClasses(
        settings: BemSettingsService,
        existing: Set<String>,
        result: CompletionResultSet
    ) {

        for ((index, state) in settings.stateClasses().withIndex()) {

            if (existing.contains(state)) {
                continue
            }

            result.addElement(
                PrioritizedLookupElement.withPriority(
                    LookupElementBuilder.create(state)
                        .withTailText("  state", true),
                    STATE_PRIORITY - index
                )
            )
        }
    }

    private fun findClassAttribute(element: PsiElement): XmlAttribute? {

        val value = PsiTreeUtil.getParentOfType(element, XmlAttributeValue::class.java)
            ?: return null

        val attribute = value.parent as? XmlAttribute ?: return null

        return attribute.takeIf { it.name.equals("class", ignoreCase = true) }
    }

    private fun classesOf(tag: XmlTag): List<String> {
        return (tag.getAttribute("class")?.value ?: "")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
    }

    /** уже перечисленные в атрибуте классы, кроме того слова, которое набирается */
    private fun existingClasses(
        attribute: XmlAttribute,
        offset: Int,
        text: CharSequence
    ): Set<String> {

        val valueElement = attribute.valueElement ?: return emptySet()
        val range = valueElement.valueTextRange
        val start = range.startOffset
        val end = range.endOffset

        if (offset < start || offset > end) {
            return emptySet()
        }

        val wordStart = wordStart(text, offset)
        val wordEnd = wordEnd(text, offset, end)

        val head = text.subSequence(start, wordStart).toString()
        val tail = text.subSequence(wordEnd, end).toString()

        return (head + " " + tail)
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .toSet()
    }

    private fun currentWord(text: CharSequence, offset: Int): String {
        return text.subSequence(wordStart(text, offset), offset).toString()
    }

    private fun wordStart(text: CharSequence, offset: Int): Int {
        var start = offset
        while (start > 0 && BemCompletionContributor.isPrefixChar(text[start - 1])) {
            start--
        }
        return start
    }

    private fun wordEnd(text: CharSequence, offset: Int, limit: Int): Int {
        var end = offset
        while (end < limit && BemCompletionContributor.isPrefixChar(text[end])) {
            end++
        }
        return end
    }
}
