package ru.sliva

import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.XmlElementVisitor
import com.intellij.psi.xml.XmlTag

/**
 * Правила разметки: тип у кнопки, обёртки у иконок и картинок, alt у изображения.
 */
class BemMarkupInspection : LocalInspectionTool() {

    override fun buildVisitor(holder: ProblemsHolder, isOnTheFly: Boolean): PsiElementVisitor {

        return object : XmlElementVisitor() {

            override fun visitXmlTag(tag: XmlTag) {

                when (tag.name.lowercase()) {
                    "button" -> checkButton(tag, holder)
                    "svg" -> checkIcon(tag, holder)
                    "img" -> checkImage(tag, holder)
                }
            }
        }
    }

    private fun checkButton(tag: XmlTag, holder: ProblemsHolder) {

        if (tag.getAttribute("type") != null) {
            return
        }

        holder.registerProblem(
            tag,
            "У кнопки нет type: без него внутри формы это submit.",
            ProblemHighlightType.WARNING
        )
    }

    private fun checkIcon(tag: XmlTag, holder: ProblemsHolder) {

        val utility = utilityPrefix(tag) ?: return
        val wrapper = tag.parentTag ?: return

        if (hasClass(wrapper, utility + "icon")) {
            return
        }

        holder.registerProblem(
            tag,
            "SVG без обёртки ${utility}icon: строчная иконка даёт лишние отступы, " +
                    "а размер задаётся на обёртке.",
            ProblemHighlightType.WEAK_WARNING
        )
    }

    private fun checkImage(tag: XmlTag, holder: ProblemsHolder) {

        val utility = utilityPrefix(tag) ?: return

        if (tag.getAttribute("alt") == null) {
            holder.registerProblem(
                tag,
                "У картинки нет alt.",
                ProblemHighlightType.WARNING
            )
        }

        val wrapper = tag.parentTag ?: return

        if (hasClass(wrapper, utility + "image") || hasClass(wrapper, utility + "icon")) {
            return
        }

        holder.registerProblem(
            tag,
            "Картинка без обёртки ${utility}image.",
            ProblemHighlightType.WEAK_WARNING
        )
    }

    private fun utilityPrefix(tag: XmlTag): String? {
        return tag.project.service<BemSettingsService>()
            .rules()
            .utilityPrefixes
            .firstOrNull()
    }

    private fun hasClass(tag: XmlTag, name: String): Boolean {
        return BemMarkupModel.classesOf(tag).contains(name)
    }
}
