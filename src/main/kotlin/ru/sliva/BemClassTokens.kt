package ru.sliva

import com.intellij.openapi.util.TextRange
import com.intellij.psi.xml.XmlAttribute
import com.intellij.psi.xml.XmlAttributeValue
import com.intellij.psi.xml.XmlTag

/**
 * Классы атрибута вместе с их позициями внутри значения —
 * чтобы инспекции подчёркивали конкретный класс, а не весь тег.
 */
object BemClassTokens {

    class Token(val value: String, val range: TextRange)

    private val CLASS_NAME = Regex("""[A-Za-z_][A-Za-z0-9_-]*""")

    fun classAttribute(tag: XmlTag): XmlAttribute? {
        return tag.getAttribute("class")
    }

    fun valueElement(tag: XmlTag): XmlAttributeValue? {
        return classAttribute(tag)?.valueElement
    }

    /** позиции считаются относительно XmlAttributeValue */
    fun tokens(tag: XmlTag): List<Token> {

        val valueElement = valueElement(tag) ?: return emptyList()
        val text = valueElement.text

        return CLASS_NAME.findAll(text)
            .filter { isOutsidePhp(text, it.range.first) }
            .map { Token(it.value, TextRange(it.range.first, it.range.last + 1)) }
            .toList()
    }

    /** классы из PHP-вставок игнорируем: там может быть переменная, а не класс */
    private fun isOutsidePhp(text: String, offset: Int): Boolean {

        val open = text.lastIndexOf("<?", offset)

        if (open < 0) {
            return true
        }

        val close = text.indexOf("?>", open)

        return close in 0 until offset
    }
}
