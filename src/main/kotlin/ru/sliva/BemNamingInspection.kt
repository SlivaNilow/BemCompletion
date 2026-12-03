package ru.sliva

import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.XmlElementVisitor
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.xml.XmlTag

/**
 * Правила именования: имя элемента одним словом и элемент своего блока.
 */
class BemNamingInspection : LocalInspectionTool() {

    override fun buildVisitor(holder: ProblemsHolder, isOnTheFly: Boolean): PsiElementVisitor {

        return object : XmlElementVisitor() {

            override fun visitXmlTag(tag: XmlTag) {

                val valueElement = BemClassTokens.valueElement(tag) ?: return
                val settings = tag.project.service<BemSettingsService>()
                val rules = settings.rules()
                val separator = rules.elementSeparator

                val ownerBlock = ownerBlock(tag)

                for (token in BemClassTokens.tokens(tag)) {

                    val separatorIndex = token.value.indexOf(separator)

                    if (separatorIndex <= 0) {
                        continue
                    }

                    val block = token.value.substring(0, separatorIndex)
                    val element = token.value
                        .substring(separatorIndex + separator.length)
                        .substringBefore(rules.modifierSeparator)

                    if (element.contains("-")) {
                        holder.registerProblem(
                            valueElement,
                            "Имя элемента пишется одним словом: «$element» содержит дефис. " +
                                    "Если частей много — это отдельный блок ${block}-$element.",
                            ProblemHighlightType.WEAK_WARNING,
                            token.range
                        )
                    }

                    if (ownerBlock != null && block != ownerBlock && !block.startsWith("$ownerBlock-")) {
                        holder.registerProblem(
                            valueElement,
                            "Элемент чужого блока: «${token.value}» внутри блока «$ownerBlock». " +
                                    "Либо это элемент $ownerBlock, либо тегу нужен класс блока $block.",
                            ProblemHighlightType.WEAK_WARNING,
                            token.range
                        )
                    }
                }
            }
        }
    }

    /** ближайший блок выше по дереву, сам тег не учитываем */
    private fun ownerBlock(tag: XmlTag): String? {
        val parent = PsiTreeUtil.getParentOfType(tag, XmlTag::class.java) ?: return null
        return BemCompletionContributor.findBlockForTag(parent)
    }
}
