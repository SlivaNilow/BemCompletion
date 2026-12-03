package ru.sliva

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.ProblemDescriptor
import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.openapi.components.service
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager

/**
 * Обратная проверка: селектор описан в style.scss, а в разметке рядом не встречается.
 * Ловит пустые селекторы-заглушки, оставшиеся после переделок.
 */
class BemUnusedStyleInspection : LocalInspectionTool() {

    override fun checkFile(
        file: PsiFile,
        manager: InspectionManager,
        isOnTheFly: Boolean
    ): Array<ProblemDescriptor>? {

        val virtualFile = file.virtualFile ?: return null
        val project = file.project
        val settings = project.service<BemSettingsService>()

        if (!settings.styleFileNames().contains(virtualFile.name)) {
            return null
        }

        val directory = virtualFile.parent ?: return null
        val templateNames = project.service<BemSettingsState>().getTemplateFileNames()

        val templateFile = templateNames
            .asSequence()
            .mapNotNull { directory.findChild(it) }
            .firstOrNull { it.isValid && !it.isDirectory }
            ?: return null

        val templatePsi = PsiManager.getInstance(project).findFile(templateFile) ?: return null
        val block = BemMarkupModel.scan(templatePsi) ?: return null

        val outline = BemScssOutline.parse(file.text, block.name)

        if (!outline.hasRoot()) {
            return null
        }

        val used = usedSuffixes(block)
        val document = file.viewProvider.document ?: return null
        val problems = ArrayList<ProblemDescriptor>()

        for (entry in outline.entries) {

            if (used.contains(entry.suffix)) {

                val nestedUsed = used
                    .filter { it.startsWith(entry.suffix) }
                    .map { it.removePrefix(entry.suffix) }
                    .toSet()

                for (child in entry.children) {
                    if (child.suffix.startsWith("__") && !nestedUsed.contains(child.suffix)) {
                        problems += describe(manager, file, document, child.openLine, child.suffix, isOnTheFly)
                    }
                }

                continue
            }

            problems += describe(manager, file, document, entry.openLine, entry.suffix, isOnTheFly)
        }

        return problems.toTypedArray()
    }

    private fun usedSuffixes(block: BemMarkupModel.Block): Set<String> {

        val result = HashSet<String>()

        block.elements.keys.forEach { result.add(it) }

        for ((name, satellite) in block.satellites) {
            result.add(name)
            satellite.elements.keys.forEach { result.add(name + it) }
        }

        return result
    }

    private fun describe(
        manager: InspectionManager,
        file: PsiFile,
        document: com.intellij.openapi.editor.Document,
        line: Int,
        suffix: String,
        isOnTheFly: Boolean
    ): ProblemDescriptor {

        val start = document.getLineStartOffset(line)
        val end = document.getLineEndOffset(line)

        return manager.createProblemDescriptor(
            file,
            TextRange(start, end),
            "Селектор «$suffix» не используется в разметке рядом.",
            ProblemHighlightType.WEAK_WARNING,
            isOnTheFly
        )
    }
}
