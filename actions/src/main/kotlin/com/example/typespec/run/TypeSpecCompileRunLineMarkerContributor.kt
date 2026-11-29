package com.example.typespec.run

import com.example.typespec.TypeSpecFileType
import com.intellij.execution.lineMarker.RunLineMarkerContributor
import com.intellij.icons.AllIcons
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile

/**
 * Shows a run gutter icon at the top of `.tsp` files, wired to the context run configuration
 * produced by [TypeSpecCompileRunConfigurationProducer]. `.tsp` files are highlighted with a
 * lexer only and carry no meaningful PSI structure, so the icon is attached to the first leaf
 * element of the file.
 */
class TypeSpecCompileRunLineMarkerContributor : RunLineMarkerContributor() {
    override fun getInfo(element: PsiElement): Info? {
        val file = element.containingFile ?: return null
        if (file.virtualFile?.fileType != TypeSpecFileType) {
            return null
        }
        if (!isFirstLeafInFile(element, file)) {
            return null
        }
        return RunLineMarkerContributor.withExecutorActions(AllIcons.RunConfigurations.TestState.Run)
    }

    private fun isFirstLeafInFile(element: PsiElement, file: PsiFile): Boolean {
        if (element.parent != file) {
            return false
        }
        val firstLeaf = file.firstChild ?: return false
        return element === firstLeaf
    }
}
