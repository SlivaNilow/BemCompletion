package ru.sliva

import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.XmlElementVisitor
import com.intellij.psi.xml.XmlTag

/**
 * Класс блока есть в разметке, но не описан в соседнем style.scss.
 *
 * Молчит, если файла стилей рядом нет или в нём нет корневого селектора блока —
 * иначе подсветка полезет в чужие шаблоны и в компоненты кита.
 */
class BemMissingStyleInspection : LocalInspectionTool() {

    override fun buildVisitor(holder: ProblemsHolder, isOnTheFly: Boolean): PsiElementVisitor {

        val file = holder.file
        val templateFile = file.virtualFile
        val project = file.project

        if (templateFile == null) {
            return PsiElementVisitor.EMPTY_VISITOR
        }

        val styles = project.service<BemStyleIndexService>().styleFileFor(templateFile)
            ?: return PsiElementVisitor.EMPTY_VISITOR

        val root = styles.root ?: return PsiElementVisitor.EMPTY_VISITOR
        val rules = project.service<BemSettingsService>().rules()

        return object : XmlElementVisitor() {

            override fun visitXmlTag(tag: XmlTag) {

                val valueElement = BemClassTokens.valueElement(tag) ?: return

                for (token in BemClassTokens.tokens(tag)) {

                    val suffix = suffixOf(token.value, root, rules) ?: continue

                    if (styles.contains(suffix)) {
                        continue
                    }

                    holder.registerProblem(
                        valueElement,
                        "Нет стилей: «${token.value}» не описан в style.scss рядом.",
                        ProblemHighlightType.WEAK_WARNING,
                        token.range
                    )
                }
            }
        }
    }

    /** "faq__name" -> "__name", "faq-arrow" -> "-arrow", чужие классы -> null */
    private fun suffixOf(
        cls: String,
        root: String,
        rules: BemSettingsService.Rules
    ): String? {

        if (cls == root || !cls.startsWith(root)) {
            return null
        }

        val tail = cls.removePrefix(root)

        if (tail.startsWith(rules.elementSeparator)) {
            return tail.substringBefore(rules.modifierSeparator)
        }

        if (tail.startsWith("-")) {
            return tail.substringBefore(rules.modifierSeparator)
        }

        return null
    }
}
