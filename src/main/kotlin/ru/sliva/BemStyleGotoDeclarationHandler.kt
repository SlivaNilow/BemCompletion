package ru.sliva

import com.intellij.codeInsight.navigation.actions.GotoDeclarationHandler
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.xml.XmlAttribute
import com.intellij.psi.xml.XmlAttributeValue

/**
 * Ctrl+клик по классу в шаблоне ведёт к его селектору в соседнем style.scss.
 */
class BemStyleGotoDeclarationHandler : GotoDeclarationHandler {

    override fun getGotoDeclarationTargets(
        sourceElement: PsiElement?,
        offset: Int,
        editor: Editor?
    ): Array<PsiElement>? {

        val element = sourceElement ?: return null
        val project = element.project

        val valueElement = PsiTreeUtil.getParentOfType(element, XmlAttributeValue::class.java)
            ?: return null

        val attribute = valueElement.parent as? XmlAttribute ?: return null

        if (!attribute.name.equals("class", ignoreCase = true)) {
            return null
        }

        val tag = attribute.parent as? com.intellij.psi.xml.XmlTag ?: return null
        val token = tokenAt(tag, offset - valueElement.textRange.startOffset) ?: return null

        val templateFile = element.containingFile?.virtualFile ?: return null
        val styleIndex = project.service<BemStyleIndexService>()
        val styleVirtualFile = styleIndex.findStyleFile(templateFile) ?: return null
        val styleFile = PsiManager.getInstance(project).findFile(styleVirtualFile) ?: return null

        val root = styleIndex.styleFileFor(templateFile)?.root ?: return null

        if (token.value == root) {
            return targetAt(styleFile, ".$root")
        }

        if (!token.value.startsWith(root)) {
            return null
        }

        val rules = project.service<BemSettingsService>().rules()
        val suffix = token.value
            .removePrefix(root)
            .substringBefore(rules.modifierSeparator)

        if (suffix.isBlank()) {
            return null
        }

        return targetAt(styleFile, "&$suffix")
    }

    private fun tokenAt(
        tag: com.intellij.psi.xml.XmlTag,
        offsetInValue: Int
    ): BemClassTokens.Token? {
        return BemClassTokens.tokens(tag).firstOrNull { it.range.contains(offsetInValue) }
    }

    /** ищем объявление селектора по тексту: разбирать SCSS PSI ради перехода незачем */
    private fun targetAt(styleFile: com.intellij.psi.PsiFile, selector: String): Array<PsiElement>? {

        val text = styleFile.text

        for (match in Regex(Regex.escape(selector) + """\s*[{,:.]""").findAll(text)) {

            val target = styleFile.findElementAt(match.range.first) ?: continue

            return arrayOf(target)
        }

        return null
    }

    override fun getActionText(context: com.intellij.openapi.actionSystem.DataContext): String? = null
}
