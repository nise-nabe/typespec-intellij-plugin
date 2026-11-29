package com.example.typespec

data class TypeSpecRouteEndpoint(
    val method: String,
    val path: String,
    val operationName: String,
    val line: Int,
)

/**
 * Heuristic scanner for TypeSpec HTTP routes (`@typespec/http` verb decorators plus `@route`
 * prefixes). `.tsp` files have no PSI tree in this plugin, so endpoints are derived from a
 * line-based scan with brace-depth scoping. Limitations: routes composed through template
 * instantiations, `@@` augment decorators, or multi-line decorator arguments are not resolved,
 * and braces inside multiline triple-quoted strings can disturb scoping.
 */
object TypeSpecRouteParser {
    private val HTTP_METHODS = mapOf(
        "get" to "GET",
        "post" to "POST",
        "put" to "PUT",
        "delete" to "DELETE",
        "patch" to "PATCH",
        "head" to "HEAD",
        "options" to "OPTIONS",
    )

    private val routeDecorator = Regex("""@route\(\s*"([^"]*)"\s*\)""")
    private val verbDecorator = Regex("""@(get|post|put|delete|patch|head|options)\b""")
    private val declarationStart = Regex("""(?:namespace|interface)\s+[A-Za-z_][\w.]*[^{};]*\{""")
    private val operationStart = Regex("""\bop\s+([A-Za-z_][\w]*)""")
    // Interface members may omit the `op` keyword (`@get list(): Item[]`), inline or on the next line.
    private val shorthandInlineOperation = Regex("""@(?:get|post|put|delete|patch|head|options)\s+([A-Za-z_][\w]*)\s*\(""")
    private val shorthandLineOperation = Regex("""^([A-Za-z_][\w]*)\s*\(""")
    private val atPath = Regex("""@path\b""")

    fun parse(text: String): List<TypeSpecRouteEndpoint> {
        val endpoints = mutableListOf<TypeSpecRouteEndpoint>()
        val scopes = ArrayDeque<Pair<Int, String>>()
        var depth = 0
        var pendingRoute: String? = null
        var pendingVerb: String? = null

        val scannedLines = scanLines(text.lines())
        for ((index, scanned) in scannedLines.withIndex()) {
            val clean = scanned.masked.trim()
            if (clean.isEmpty()) {
                depth += scanned.braceDelta
                continue
            }

            // Close scopes for blocks that end at the start of this line before reading it.
            var leading = 0
            while (leading < clean.length && clean[leading] == '}') {
                leading++
            }
            if (leading > 0) {
                val depthAfterLeading = depth - leading
                while (scopes.isNotEmpty() && depthAfterLeading < scopes.last().first) {
                    scopes.removeLast()
                }
            }

            routeDecorator.find(scanned.text)?.let { match ->
                pendingRoute = match.groupValues[1]
            }
            verbDecorator.find(clean)?.let { match ->
                pendingVerb = HTTP_METHODS[match.groupValues[1]]
            }

            val isDeclaration = declarationStart.containsMatchIn(clean)
            if (isDeclaration) {
                val parent = scopes.lastOrNull()?.second ?: ""
                scopes.addLast(depth + 1 to joinPaths(parent, pendingRoute))
                pendingRoute = null
            }

            // Operations may share the line with a declaration head (inline formatting) or
            // stand on their own line, with or without the `op` keyword inside interfaces.
            val verb = pendingVerb
            var operationName = operationStart.find(clean)?.groupValues?.get(1)
            if (operationName == null && verb != null) {
                operationName = shorthandInlineOperation.find(clean)?.groupValues?.get(1)
                    ?: shorthandLineOperation.find(clean.trimStart())?.groupValues?.get(1)
            }
            if (operationName != null) {
                if (verb != null) {
                    val parent = scopes.lastOrNull()?.second ?: ""
                    var path = joinPaths(parent, pendingRoute).ifEmpty { "/" }
                    // `@typespec/http` appends `@path` parameters missing from the route template
                    // to the URL, so mirror that here for the displayed path.
                    for (param in collectPathParameters(scannedLines, index)) {
                        if (!path.contains("{$param}") && !path.contains("{+$param}")) {
                            path = path.trimEnd('/') + "/{$param}"
                        }
                    }
                    endpoints += TypeSpecRouteEndpoint(
                        method = verb,
                        path = path,
                        operationName = operationName,
                        line = index,
                    )
                }
                pendingVerb = null
                pendingRoute = null
            } else if (!isDeclaration && !clean.startsWith("@")) {
                // A statement that is neither a declaration head nor an operation consumes
                // any pending decorators; decorator lines keep them for the next line.
                pendingVerb = null
                pendingRoute = null
            }

            depth += scanned.braceDelta
            if (scanned.braceDelta < 0) {
                while (scopes.isNotEmpty() && depth < scopes.last().first) {
                    scopes.removeLast()
                }
            }
            if (depth < 0) {
                depth = 0
            }
        }
        return endpoints
    }

    // Scan the operation signature from its first line until the terminating `;` (bounded),
    // collecting `@path` parameter template names in order. Positions in `masked` and `text`
    // are aligned, so `@path` occurrences are located in the comment- and string-blanked
    // `masked` variant while names are extracted from the string-preserving `text` variant.
    private fun collectPathParameters(lines: List<ScannedLine>, opLineIndex: Int): List<String> {
        val params = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        var lookahead = opLineIndex
        val end = minOf(lines.size, opLineIndex + MAX_SIGNATURE_LOOKAHEAD)
        while (lookahead < end) {
            val scanned = lines[lookahead]
            for (match in atPath.findAll(scanned.masked)) {
                val name = extractPathParamName(scanned.text, match.range.first) ?: continue
                if (seen.add(name)) {
                    params += name
                }
            }
            if (scanned.masked.contains(';')) {
                break
            }
            lookahead++
        }
        return params
    }

    // Read the template name of a `@path`-decorated parameter starting at `atIndex` in
    // string-preserving text. `@path id` uses the parameter name; `@path("itemId") id` and
    // `@path(#{name: "itemId"}) id` use the explicit template name instead.
    private fun extractPathParamName(text: String, atIndex: Int): String? {
        var i = atIndex + "@path".length
        fun skipWs() {
            while (i < text.length && text[i].isWhitespace()) i++
        }
        skipWs()
        if (i < text.length && text[i] == '(') {
            var closeParen = -1
            var parenDepth = 0
            for (j in i until text.length) {
                when (text[j]) {
                    '(' -> parenDepth++
                    ')' -> {
                        parenDepth--
                        if (parenDepth == 0) {
                            closeParen = j
                            break
                        }
                    }
                }
            }
            if (closeParen == -1) return null
            var args = text.substring(i + 1, closeParen).trim()
            while (args.startsWith("(") && args.endsWith(")")) {
                args = args.substring(1, args.length - 1).trim()
            }
            val explicit = when {
                // Object form: only the `name` key is the template name; other keys
                // (`style`, `explode`) may carry unrelated string values.
                args.startsWith("#{") ->
                    Regex("\\bname`?\\s*:\\s*\"([^\"]+)\"").find(args)?.groupValues?.get(1)
                args.startsWith("\"") ->
                    Regex("^\"([^\"]+)\"").find(args)?.groupValues?.get(1)
                else -> null
            }
            if (!explicit.isNullOrEmpty()) return explicit
            i = closeParen + 1
        }
        skipWs()
        if (i >= text.length || !(text[i].isLetter() || text[i] == '_')) return null
        var j = i
        while (j < text.length && (text[j].isLetterOrDigit() || text[j] == '_')) j++
        return text.substring(i, j)
    }

    private const val MAX_SIGNATURE_LOOKAHEAD = 10

    private fun joinPaths(parent: String, route: String?): String {
        if (route.isNullOrEmpty()) {
            return parent
        }
        val cleanRoute = if (route.startsWith("/")) route else "/$route"
        if (parent.isEmpty()) {
            return cleanRoute
        }
        return parent.trimEnd('/') + cleanRoute
    }

    private data class ScannedLine(
        val text: String,
        val masked: String,
        val braceDelta: Int,
        val inBlockComment: Boolean,
        val inTripleString: Boolean,
    )

    private fun scanLines(lines: List<String>): List<ScannedLine> {
        val result = ArrayList<ScannedLine>(lines.size)
        var inBlockComment = false
        var inTripleString = false
        for (line in lines) {
            val scanned = scanLine(line, inBlockComment, inTripleString)
            result += scanned
            inBlockComment = scanned.inBlockComment
            inTripleString = scanned.inTripleString
        }
        return result
    }

    // Comments are blanked with spaces in both outputs so positions stay aligned with the
    // original line. `text` keeps string contents so `@route("...")` arguments survive;
    // `masked` blanks them so decorator names inside strings (for example
    // `@doc("use @post here")`) are not mistaken for real decorators. Braces inside strings
    // do not count toward the depth delta.
    private fun scanLine(line: String, inBlockComment: Boolean, inTripleString: Boolean): ScannedLine {
        val result = StringBuilder(line.length)
        val masked = StringBuilder(line.length)
        var comment = inBlockComment
        var triple = inTripleString
        var inString = false
        var braceDelta = 0
        var i = 0
        while (i < line.length) {
            when {
                comment -> {
                    result.append(' ')
                    masked.append(' ')
                    if (line.startsWith("*/", i)) {
                        comment = false
                        result.append(' ')
                        masked.append(' ')
                        i += 2
                    } else {
                        i++
                    }
                }
                triple -> {
                    if (line.startsWith("\"\"\"", i)) {
                        triple = false
                        result.append("\"\"\"")
                        masked.append("\"\"\"")
                        i += 3
                    } else {
                        result.append(line[i])
                        masked.append(' ')
                        i++
                    }
                }
                !inString && line.startsWith("\"\"\"", i) -> {
                    triple = true
                    result.append("\"\"\"")
                    masked.append("\"\"\"")
                    i += 3
                }
                !inString && line.startsWith("//", i) -> {
                    val remaining = line.length - i
                    result.append(" ".repeat(remaining))
                    masked.append(" ".repeat(remaining))
                    i = line.length
                }
                !inString && line.startsWith("/*", i) -> {
                    comment = true
                    i += 2
                    result.append("  ")
                    masked.append("  ")
                }
                line[i] == '\\' && inString -> {
                    result.append(line[i])
                    masked.append(' ')
                    if (i + 1 < line.length) {
                        result.append(line[i + 1])
                        masked.append(' ')
                    }
                    i += 2
                }
                line[i] == '"' -> {
                    inString = !inString
                    result.append(line[i])
                    masked.append(line[i])
                    i++
                }
                else -> {
                    if (!inString) {
                        when (line[i]) {
                            '{' -> braceDelta++
                            '}' -> braceDelta--
                        }
                        masked.append(line[i])
                    } else {
                        masked.append(' ')
                    }
                    result.append(line[i])
                    i++
                }
            }
        }
        return ScannedLine(result.toString(), masked.toString(), braceDelta, comment, triple)
    }
}
