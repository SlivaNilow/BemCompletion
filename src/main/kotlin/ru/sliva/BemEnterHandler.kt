package ru.sliva

import com.intellij.codeInsight.AutoPopupController
import com.intellij.codeInsight.editorActions.enter.EnterHandlerDelegateAdapter
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.editor.Editor
import com.intellij.codeInsight.editorActions.enter.EnterHandlerDelegate
import com.intellij.psi.PsiFile

class BemEnterHandler : EnterHandlerDelegateAdapter() {

    override fun postProcessEnter(
        file: PsiFile,
        editor: Editor,
        dataContext: DataContext
    ): EnterHandlerDelegate.Result {

        if (file.virtualFile.extension != "html" &&
            file.virtualFile.extension != "php") {
            return EnterHandlerDelegate.Result.Continue
        }

        val document = editor.document
        val offset = editor.caretModel.offset

        val line = document.getLineNumber(offset)
        val lineStart = document.getLineStartOffset(line)

        val beforeCaret = document.charsSequence
            .subSequence(lineStart, offset)
            .toString()

        if (beforeCaret.trim().isEmpty()) {
            val element = file.findElementAt((offset - 1).coerceAtLeast(0))
            if (
                element == null
                || !BemCompletionContributor.isCompletionContext(element)
                || BemCompletionContributor.findParentBlock(element) == null
            ) {
                return EnterHandlerDelegate.Result.Continue
            }

            AutoPopupController
                .getInstance(file.project)
                .scheduleAutoPopup(editor)
        }

        return EnterHandlerDelegate.Result.Continue
    }
}
