package com.example.typespec

import com.example.typespec.highlighting.TypeSpecLexer
import com.example.typespec.highlighting.TypeSpecTokenTypes
import com.intellij.lang.ASTNode
import com.intellij.lang.ParserDefinition
import com.intellij.lang.PsiParser
import com.intellij.lexer.Lexer
import com.intellij.openapi.project.Project
import com.intellij.psi.FileViewProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.extapi.psi.PsiFileBase
import com.intellij.psi.tree.TokenSet
import com.intellij.extapi.psi.ASTWrapperPsiElement
import com.intellij.psi.tree.IFileElementType

/**
 * Minimal parser definition for `.tsp` files. The TypeSpec grammar is handled by the language
 * server, so the PSI tree is flat: every lexer token becomes a leaf under the file node. This is
 * enough for offset-accurate navigation (Endpoints tool window), gutter line markers, and the
 * structure view fallback.
 */
class TypeSpecParserDefinition : ParserDefinition {
    override fun createLexer(project: Project?): Lexer = TypeSpecLexer()

    override fun createParser(project: Project?): PsiParser =
        PsiParser { root, builder ->
            val marker = builder.mark()
            while (!builder.eof()) {
                builder.advanceLexer()
            }
            marker.done(root)
            builder.treeBuilt
        }

    override fun getFileNodeType(): IFileElementType = FILE

    override fun getWhitespaceTokens(): TokenSet = TokenSet.create(TypeSpecTokenTypes.WHITESPACE)

    override fun getCommentTokens(): TokenSet =
        TokenSet.create(TypeSpecTokenTypes.LINE_COMMENT, TypeSpecTokenTypes.BLOCK_COMMENT)

    override fun getStringLiteralElements(): TokenSet = TokenSet.create(TypeSpecTokenTypes.STRING)

    override fun createElement(node: ASTNode): PsiElement = ASTWrapperPsiElement(node)

    override fun createFile(viewProvider: FileViewProvider): PsiFile = TypeSpecPsiFile(viewProvider)

    override fun spaceExistenceTypeBetweenTokens(
        left: ASTNode,
        right: ASTNode,
    ): ParserDefinition.SpaceRequirements = ParserDefinition.SpaceRequirements.MAY

    companion object {
        val FILE = IFileElementType(TypeSpecLanguage)
    }
}

private class TypeSpecPsiFile(viewProvider: FileViewProvider) : PsiFileBase(viewProvider, TypeSpecLanguage) {
    override fun getFileType() = TypeSpecFileType

    override fun toString(): String = "TypeSpec file: $name"
}
