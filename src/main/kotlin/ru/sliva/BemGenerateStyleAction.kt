package ru.sliva

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile

/**
 * Действие «Generate SCSS structure»: строит структуру соседнего style.scss
 * по уже набранной разметке. Повторный запуск дописывает только недостающее.
 */
class BemGenerateStyleAction : AnAction() {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(event: AnActionEvent) {
        val file = event.getData(CommonDataKeys.PSI_FILE)
        event.presentation.isEnabledAndVisible = file != null && isTemplate(file)
    }

    override fun actionPerformed(event: AnActionEvent) {

        val project = event.project ?: return
        val file = event.getData(CommonDataKeys.PSI_FILE) ?: return

        if (!isTemplate(file)) {
            return
        }

        val block = BemMarkupModel.scan(file)

        if (block == null) {
            Messages.showInfoMessage(
                project,
                "Не удалось определить блок: у корневого тега нет статического класса блока.\n" +
                        "У универсального шаблона имя блока приходит переменной — такие файлы пропускаются.",
                TITLE
            )
            return
        }

        val templateFile = file.virtualFile

        if (templateFile == null) {
            Messages.showInfoMessage(project, "Файл не сохранён на диске.", TITLE)
            return
        }

        val styleFile = project.service<BemStyleIndexService>().findStyleFile(templateFile)

        if (styleFile == null) {
            createStyleFile(project, templateFile, block)
            return
        }

        updateStyleFile(project, styleFile, block)
    }

    private fun createStyleFile(
        project: Project,
        templateFile: VirtualFile,
        block: BemMarkupModel.Block
    ) {

        val directory = templateFile.parent ?: return
        val name = project.service<BemSettingsService>()
            .styleFileNames()
            .firstOrNull()
            ?: "style.scss"

        val confirmed = Messages.showYesNoDialog(
            project,
            "Файла $name рядом нет. Создать со структурой блока «${block.name}»?\n\n" +
                    describe(block),
            TITLE,
            Messages.getQuestionIcon()
        )

        if (confirmed != Messages.YES) {
            return
        }

        WriteCommandAction.runWriteCommandAction(project, TITLE, null, {
            val created = directory.createChildData(this, name)
            created.setBinaryContent(
                BemStyleGenerator.renderNewFile(block).toByteArray(created.charset)
            )
        })
    }

    private fun updateStyleFile(
        project: Project,
        styleFile: VirtualFile,
        block: BemMarkupModel.Block
    ) {

        val document = FileDocumentManager.getInstance().getDocument(styleFile)

        if (document == null) {
            Messages.showInfoMessage(project, "Не удалось открыть ${styleFile.name}.", TITLE)
            return
        }

        val text = document.text
        val outline = BemScssOutline.parse(text, block.name)

        if (!outline.hasRoot()) {

            val confirmed = Messages.showYesNoDialog(
                project,
                "В ${styleFile.name} нет корневого селектора .${block.name}. Добавить его в конец файла?",
                TITLE,
                Messages.getQuestionIcon()
            )

            if (confirmed != Messages.YES) {
                return
            }

            WriteCommandAction.runWriteCommandAction(project, TITLE, null, {
                val separator = if (text.isBlank() || text.endsWith("\n")) "" else "\n"
                document.insertString(
                    document.textLength,
                    separator + "\n" + BemStyleGenerator.renderNewFile(block)
                )
            })

            return
        }

        val additions = BemStyleGenerator.plan(block, outline)

        if (additions.isEmpty()) {
            Messages.showInfoMessage(
                project,
                "Структура ${styleFile.name} уже соответствует разметке — добавлять нечего.",
                TITLE
            )
            return
        }

        val confirmed = Messages.showYesNoDialog(
            project,
            "Будет добавлено в ${styleFile.name}:\n\n" +
                    additions.joinToString("\n") { "    " + it.label },
            TITLE,
            Messages.getQuestionIcon()
        )

        if (confirmed != Messages.YES) {
            return
        }

        WriteCommandAction.runWriteCommandAction(project, TITLE, null, {
            document.setText(BemStyleGenerator.apply(text, additions))
        })
    }

    private fun describe(block: BemMarkupModel.Block): String {

        val rows = ArrayList<String>()

        block.elements.keys.forEach { rows.add("    $it") }
        block.satellites.forEach { (name, satellite) ->
            rows.add("    $name")
            satellite.elements.keys.forEach { rows.add("        $it") }
        }

        return rows.joinToString("\n")
    }

    private fun isTemplate(file: PsiFile): Boolean {
        val extension = file.virtualFile?.extension?.lowercase() ?: return false
        return extension == "php" || extension == "html" || extension == "htm"
    }

    private companion object {
        const val TITLE = "Generate SCSS Structure"
    }
}
