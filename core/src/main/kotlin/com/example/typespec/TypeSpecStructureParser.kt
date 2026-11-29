package com.example.typespec

internal data class TypeSpecStructureNode(
    val name: String,
    val kind: String,
    val line: Int,
    val children: List<TypeSpecStructureNode> = emptyList(),
)

internal object TypeSpecStructureParser {
    private val declarationPattern = Regex(
        """^(namespace|model|interface|enum|union|alias|op|using|scalar)\s+([A-Za-z_][\w.]*)""",
    )

    // A line ending with one of these continues an expression on the next line, so a
    // declaration-expression keyword (1.17+) at the next line start is not a new declaration.
    private const val CONTINUATION_CHARS = "=,(|&"

    // Optional leading decorators before a member signature (`@doc("...") @path id: string`).
    private val decoratorPrefix = Regex("""^(?:@[A-Za-z_][\w]*(?:\([^)]*\))?\s+)*""")

    private val modelProperty = Regex("""^([A-Za-z_][\w]*)\??\s*:""")
    private val enumMember = Regex("""^([A-Za-z_][\w]*)\s*[:,]?""")
    private val interfaceOperation = Regex("""^(?:op\s+)?([A-Za-z_][\w]*)\s*\(""")

    private class MutableNode(
        val name: String,
        val kind: String,
        val line: Int,
        val children: MutableList<MutableNode> = mutableListOf(),
    )

    private class Scope(
        val node: MutableNode,
        val contentDepth: Int,
    )

    fun parse(text: String): List<TypeSpecStructureNode> {
        val roots = mutableListOf<MutableNode>()
        val scopes = ArrayDeque<Scope>()
        var depth = 0
        var inBlockComment = false
        var continuation = false
        for ((index, rawLine) in text.lines().withIndex()) {
            val stripped = stripCommentsAndStrings(rawLine, inBlockComment)
            inBlockComment = stripped.inBlockComment
            val clean = stripped.text

            var i = 0
            while (i < clean.length && (clean[i].isWhitespace() || clean[i] == '}')) {
                if (clean[i] == '}') {
                    depth--
                }
                i++
            }
            while (scopes.isNotEmpty() && depth < scopes.last().contentDepth) {
                scopes.removeLast()
            }

            val body = clean.substring(i)
            if (body.isNotBlank()) {
                // Continuation lines (expression split across lines) can still be complete
                // enum members, so only declaration detection is suppressed there.
                val declMatch = if (!continuation) declarationPattern.find(body) else null
                if (declMatch != null) {
                    val node = MutableNode(
                        name = declMatch.groupValues[2],
                        kind = declMatch.groupValues[1],
                        line = index,
                    )
                    val parent = scopes.lastOrNull()?.node
                    if (parent != null) {
                        parent.children += node
                    } else {
                        roots += node
                    }
                    if (body.substring(declMatch.range.last + 1).contains('{')) {
                        scopes.addLast(Scope(node, depth + 1))
                    }
                } else {
                    val scope = scopes.lastOrNull()
                    if (scope != null && depth == scope.contentDepth) {
                        extractMember(scope.node, body, index)?.let { member ->
                            scope.node.children += member
                        }
                    }
                }
            }

            if (body.isNotBlank()) {
                val last = body.trimEnd().lastOrNull()
                continuation = last != null && last in CONTINUATION_CHARS
            }
            for (j in i until clean.length) {
                when (clean[j]) {
                    '{' -> depth++
                    '}' -> depth--
                }
            }
            while (scopes.isNotEmpty() && depth < scopes.last().contentDepth) {
                scopes.removeLast()
            }
            if (depth < 0) {
                depth = 0
            }
        }
        return roots.map { freeze(it) }
    }

    private fun extractMember(parent: MutableNode, body: String, line: Int): MutableNode? {
        val trimmed = body.trimStart()
        if (trimmed.startsWith("//") || trimmed.isEmpty()) {
            return null
        }
        val afterDecorators = decoratorPrefix.find(trimmed)?.let { trimmed.substring(it.range.last + 1) } ?: trimmed
        return when (parent.kind) {
            "model" -> modelProperty.find(afterDecorators)?.let { match ->
                MutableNode(match.groupValues[1], "property", line)
            }
            "enum" -> enumMember.find(afterDecorators)?.let { match ->
                MutableNode(match.groupValues[1], "member", line)
            }
            "interface" -> interfaceOperation.find(afterDecorators)?.let { match ->
                MutableNode(match.groupValues[1], "operation", line)
            }
            else -> null
        }
    }

    private fun freeze(node: MutableNode): TypeSpecStructureNode =
        TypeSpecStructureNode(
            name = node.name,
            kind = node.kind,
            line = node.line,
            children = node.children.map { freeze(it) },
        )

    private data class StrippedLine(val text: String, val inBlockComment: Boolean)

    private fun stripCommentsAndStrings(line: String, inBlockComment: Boolean): StrippedLine {
        val result = StringBuilder(line.length)
        var comment = inBlockComment
        var i = 0
        while (i < line.length) {
            when {
                comment -> {
                    if (line.startsWith("*/", i)) {
                        comment = false
                        i += 2
                    } else {
                        i++
                    }
                }
                line.startsWith("//", i) -> i = line.length
                line.startsWith("/*", i) -> {
                    comment = true
                    i += 2
                    result.append(' ')
                }
                line[i] == '"' -> {
                    val end = findStringEnd(line, i + 1)
                    i = if (end < 0) line.length else end
                    result.append(' ')
                }
                else -> {
                    result.append(line[i])
                    i++
                }
            }
        }
        return StrippedLine(result.toString(), comment)
    }

    private fun findStringEnd(line: String, start: Int): Int {
        var i = start
        while (i < line.length) {
            if (line[i] == '\\') {
                i += 2
                continue
            }
            if (line[i] == '"') {
                return i + 1
            }
            i++
        }
        return -1
    }
}
