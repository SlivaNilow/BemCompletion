package ru.sliva

import com.intellij.codeInsight.completion.CodeCompletionHandlerBase
import com.intellij.codeInsight.completion.CompletionType
import com.intellij.codeInsight.editorActions.TypedHandlerDelegate
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile

class BemTypedHandler : TypedHandlerDelegate() {

    override fun charTyped(
        c: Char,
        project: Project,
        editor: Editor,
        file: PsiFile
    ): Result {
        if (c != '.' || (file.virtualFile.extension != "html" && file.virtualFile.extension != "php")) {
            return Result.CONTINUE
        }

        val offset = editor.caretModel.offset

        if (!isBemDotPosition(editor, offset)) {
            return Result.CONTINUE
        }

        val element = file.findElementAt((offset - 1).coerceAtLeast(0))
            ?: return Result.CONTINUE

        if (
            !BemCompletionContributor.isCompletionContext(element)
            || BemCompletionContributor.findParentBlock(element) == null
        ) {
            return Result.CONTINUE
        }

        ApplicationManager.getApplication().invokeLater {
            CodeCompletionHandlerBase(CompletionType.BASIC)
                .invokeCompletion(project, editor, 1)
        }

        return Result.CONTINUE
    }

    /**
     * Точка начинает BEM-ввод, только если она стоит в начале строки
     * или сразу после закрывающей скобки тега. Точка в обычном тексте
     * ("Консультация бесплатно.") подсказки не открывает.
     */
    private fun isBemDotPosition(editor: Editor, offset: Int): Boolean {
        val document = editor.document
        val dotOffset = offset - 1

        if (dotOffset < 0 || document.charsSequence[dotOffset] != '.') {
            return false
        }

        val lineStart = document.getLineStartOffset(document.getLineNumber(dotOffset))
        val before = document.charsSequence
            .subSequence(lineStart, dotOffset)
            .toString()

        if (before.isBlank()) {
            return true
        }

        return before.trimEnd().endsWith(">")
    }
}
