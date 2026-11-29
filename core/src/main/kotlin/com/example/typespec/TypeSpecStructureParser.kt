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
        var pendingNode: MutableNode? = null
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
            var leadingOpeners = 0
            var k = i
            while (k < clean.length && clean[k].isWhitespace()) {
                k++
            }
            while (k + leadingOpeners < clean.length && clean[k + leadingOpeners] == '{') {
                leadingOpeners++
            }
            // Braces opening at the start of this line (Allman style) raise the depth before
            // any content, so scopes declared on the previous line must not be popped yet.
            while (scopes.isNotEmpty() && depth + leadingOpeners < scopes.last().contentDepth) {
                scopes.removeLast()
            }

            val body = clean.substring(i)
            if (body.isNotBlank()) {
                val pending = pendingNode
                if (pending != null) {
                    pendingNode = null
                    if (leadingOpeners > 0) {
                        scopes.addLast(Scope(pending, depth + leadingOpeners))
                        // Members can follow the brace on the same line: `{ name: string; }`.
                        val openerIndex = body.indexOf('{')
                        pending.children += extractMembers(pending, body.substring(openerIndex + 1), index)
                    } else if (pending.kind == "namespace" && body.trimStart().startsWith(";")) {
                        // `namespace Name` with the terminating `;` on the next line is
                        // still a file-scoped namespace.
                        scopes.addLast(Scope(pending, depth))
                    }
                }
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
                    val rest = body.substring(declMatch.range.last + 1)
                    val braceIndex = indexOfBodyBrace(rest)
                    if (braceIndex != -1) {
                        scopes.addLast(Scope(node, depth + 1))
                        node.children += extractMembers(node, rest.substring(braceIndex + 1), index)
                    } else if (declMatch.groupValues[1] == "namespace" && rest.contains(';')) {
                        // `namespace Name;` applies to the rest of the file without braces.
                        scopes.addLast(Scope(node, depth))
                    } else if (!rest.contains(";")) {
                        // Opening brace may sit on a following line (Allman style); the
                        // scope is pushed when that line arrives.
                        pendingNode = node
                    }
                } else {
                    val scope = scopes.lastOrNull()
                    if (scope != null && depth == scope.contentDepth) {
                        scope.node.children += extractMembers(scope.node, body, index)
                    }
                }
            }

            if (body.isNotBlank()) {
                val last = body.trimEnd().lastOrNull()
                continuation = last != null && last in CONTINUATION_CHARS
            } else if (clean.substring(0, i).contains('}')) {
                // A line of only closing braces cannot be part of a continued expression;
                // without this reset a trailing-comma enum would swallow the next declaration.
                continuation = false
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

    // First `{` outside template parameter lists and parentheses; braces inside a template
    // constraint such as `model Pet<T extends { x: string }>` do not open the model body.
    private fun indexOfBodyBrace(text: String): Int {
        var depthAngle = 0
        var depthRound = 0
        for (i in text.indices) {
            when (text[i]) {
                '<' -> depthAngle++
                '>' -> if (depthAngle > 0) depthAngle--
                '(' -> depthRound++
                ')' -> depthRound--
                '{' -> if (depthAngle == 0 && depthRound == 0) return i
            }
        }
        return -1
    }

    // Split a line into member segments and extract each. Models and interfaces separate
    // members with `;`, enums with `,` or newlines. Separators inside parentheses or nested
    // braces do not split, and strings are already blanked by the comment/string stripper.
    private fun extractMembers(parent: MutableNode, body: String, line: Int): List<MutableNode> {
        val members = mutableListOf<MutableNode>()
        var depthRound = 0
        var depthCurly = 0
        var depthSquare = 0
        var start = 0
        fun flush(endExclusive: Int) {
            val segment = body.substring(start, endExclusive)
            if (segment.isNotBlank()) {
                extractMember(parent, segment, line)?.let { members += it }
            }
        }
        for (i in body.indices) {
            when (body[i]) {
                '(' -> depthRound++
                ')' -> if (depthRound > 0) depthRound--
                '[' -> depthSquare++
                ']' -> if (depthSquare > 0) depthSquare--
                '{' -> depthCurly++
                '}' -> {
                    if (depthCurly == 0) {
                        // The declaration body ends here; anything after it on the same
                        // line is outside the scope and must not be scanned as members.
                        flush(i)
                        return members
                    } else {
                        depthCurly--
                    }
                }
                ',', ';' -> {
                    if (depthRound == 0 && depthCurly == 0 && depthSquare == 0) {
                        flush(i)
                        start = i + 1
                    }
                }
            }
        }
        flush(body.length)
        return members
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
