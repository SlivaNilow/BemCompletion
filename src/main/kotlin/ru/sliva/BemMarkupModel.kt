package ru.sliva

import com.intellij.openapi.components.service
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.xml.XmlTag

/**
 * Структура блока, снятая с готовой разметки.
 *
 * Динамика игнорируется полностью: PHP-вставки заменяются пробелом, а дальше
 * работает обычное совпадение по префиксу блока. Поэтому `<?=$block;?>__item`
 * отсеивается сам, а универсальный шаблон просто не даёт корневого блока.
 */
object BemMarkupModel {

    private val PHP_INSERT = Regex("""<\?.*?\?>""", RegexOption.DOT_MATCHES_ALL)
    private val PHP_TAIL = Regex("""<\?.*""", RegexOption.DOT_MATCHES_ALL)

    class Element(val suffix: String) {
        val modifiers = LinkedHashSet<String>()
        val states = LinkedHashSet<String>()
    }

    class Block(val name: String) {
        /** элементы блока в порядке появления в разметке */
        val elements = LinkedHashMap<String, Element>()
        /** дочерние самостоятельные блоки: ключ вида "-arrow" */
        val satellites = LinkedHashMap<String, Block>()
        val states = LinkedHashSet<String>()

        fun element(suffix: String): Element {
            return elements.getOrPut(suffix) { Element(suffix) }
        }
    }

    fun scan(file: PsiFile): Block? {

        val settings = file.project.service<BemSettingsService>()
        val rules = settings.rules()
        val ignoredTags = settings.ignoredTags()
        val ignoredClasses = settings.ignoredClasses()

        val tags = PsiTreeUtil.findChildrenOfType(file, XmlTag::class.java)

        val root = tags
            .asSequence()
            .filter { !ignoredTags.contains(it.name.lowercase()) }
            .flatMap { classesOf(it).asSequence() }
            .firstOrNull { isBlockName(it, ignoredClasses, rules) }
            ?: return null

        val block = Block(root)

        for (tag in tags) {

            val classes = classesOf(tag)
            val states = classes.filter { isState(it, rules) }
            val touched = ArrayList<Element>()

            for (cls in classes) {

                if (cls == root) {
                    block.states.addAll(states)
                    continue
                }

                if (!cls.startsWith(root)) {
                    continue
                }

                val tail = cls.removePrefix(root)

                if (tail.startsWith(rules.elementSeparator)) {
                    touched.add(addElement(block, tail, rules))
                    continue
                }

                if (tail.startsWith("-")) {
                    touched.addAll(addSatellite(block, tail, rules))
                }
            }

            touched.forEach { it.states.addAll(states) }
        }

        return block
    }

    private fun addElement(
        block: Block,
        tail: String,
        rules: BemSettingsService.Rules
    ): Element {

        val body = tail.removePrefix(rules.elementSeparator)
        val modifierIndex = body.indexOf(rules.modifierSeparator)

        if (modifierIndex <= 0) {
            return block.element(rules.elementSeparator + body)
        }

        val element = block.element(rules.elementSeparator + body.substring(0, modifierIndex))
        element.modifiers.add(body.substring(modifierIndex))

        return element
    }

    /**
     * "-arrow" — сам дочерний блок, "-arrow__line" — его элемент.
     * Возвращает элементы, которым можно приписать состояния этого тега.
     */
    private fun addSatellite(
        block: Block,
        tail: String,
        rules: BemSettingsService.Rules
    ): List<Element> {

        val separatorIndex = tail.indexOf(rules.elementSeparator)

        if (separatorIndex < 0) {
            val name = tail.substringBefore(rules.modifierSeparator)
            val satellite = block.satellites.getOrPut(name) { Block(name) }

            if (name != tail) {
                satellite.states.add(tail.removePrefix(name))
            }

            return emptyList()
        }

        val name = tail.substring(0, separatorIndex)
        val satellite = block.satellites.getOrPut(name) { Block(name) }

        return listOf(addElement(satellite, tail.substring(separatorIndex), rules))
    }

    fun classesOf(tag: XmlTag): List<String> {

        val attribute = tag.getAttribute("class") ?: return emptyList()
        val raw = attribute.value ?: return emptyList()

        /* вставку меняем на пробел, а не удаляем: иначе куски классов склеятся */
        val cleaned = raw
            .replace(PHP_INSERT, " ")
            .replace(PHP_TAIL, " ")

        return cleaned
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
    }

    fun isBlockName(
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

    private fun isState(cls: String, rules: BemSettingsService.Rules): Boolean {
        return cls.startsWith(rules.modifierSeparator + "is-")
    }
}
