package ru.sliva

import com.intellij.codeInsight.AutoPopupController
import com.intellij.codeInsight.completion.InsertionContext
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.playback.commands.ActionCommand
import com.intellij.psi.codeStyle.CodeStyleManager

/**
 * Общие действия после вставки варианта из completion.
 */
object BemInsertSupport {

    private const val EXPAND_ACTION_ID = "ExpandLiveTemplateByTab"

    /**
     * Разворачивает вставленную Emmet-аббревиатуру, чтобы не дожимать Tab руками.
     * Если разворот недоступен, в документе остаётся обычный текст — как раньше.
     */
    fun expandAndContinue(context: InsertionContext) {

        val project = context.project
        val editor = context.editor

        context.commitDocument()

        ApplicationManager.getApplication().invokeLater({

            if (editor.isDisposed || project.isDisposed) {
                return@invokeLater
            }

            expandTemplate(editor)
            scheduleNextSuggestion(project, editor)

        }, project.disposed)
    }

    /**
     * Каркас вставляется готовой разметкой, разворачивать нечего —
     * его нужно только выровнять по текущей вложенности и настройкам стиля.
     */
    fun reformatAndContinue(context: InsertionContext) {

        val project = context.project
        val editor = context.editor
        val startOffset = context.startOffset
        val endOffset = context.tailOffset

        context.commitDocument()

        val file = context.file

        if (endOffset > startOffset) {
            CodeStyleManager.getInstance(project).reformatText(file, startOffset, endOffset)
        }

        ApplicationManager.getApplication().invokeLater({

            if (editor.isDisposed || project.isDisposed) {
                return@invokeLater
            }

            scheduleNextSuggestion(project, editor)

        }, project.disposed)
    }

    private fun expandTemplate(editor: Editor) {

        val manager = ActionManager.getInstance()
        val action = manager.getAction(EXPAND_ACTION_ID) ?: return

        manager.tryToExecute(
            action,
            ActionCommand.getInputEvent(EXPAND_ACTION_ID),
            editor.component,
            null,
            true
        )
    }

    /**
     * Подсказка следующего элемента сразу после вставки.
     * По умолчанию выключено: у листовых элементов после вставки набирают текст,
     * и всплывающий список там только мешает. Обычный сценарий — Enter внутри тега,
     * его обрабатывает BemEnterHandler.
     */
    private fun scheduleNextSuggestion(project: Project, editor: Editor) {

        if (!project.service<BemSettingsState>().isAutoPopupAfterInsert()) {
            return
        }

        AutoPopupController.getInstance(project).scheduleAutoPopup(editor)
    }
}
