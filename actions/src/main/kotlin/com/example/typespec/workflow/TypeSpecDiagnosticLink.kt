package com.example.typespec.workflow

import java.nio.file.Path
import java.nio.file.Paths

internal data class TypeSpecDiagnosticLink(
    val rawPath: String,
    val path: Path,
    val line: Int,
    val column: Int,
    val startOffset: Int,
    val endOffset: Int,
)

internal object TypeSpecDiagnosticLinkParser {
    // tsp CLI diagnostics are printed as `<path>:<line>:<column> - <level> <code>: <message>`,
    // matching TypeScript-style problem output. Paths may be absolute or relative to the
    // compilation working directory and may contain spaces. Output lines are timestamped as
    // `[HH:mm:ss] ` by TypeSpecOutputService before reaching the console.
    private val timestampPrefix = Regex("""^\[\d{2}:\d{2}:\d{2}\]\s+""")
    private val diagnosticLocation = Regex(
        """^(.+\.tsp):(\d+):(\d+)\s+-\s+(?:error|warning)""",
    )

    fun parse(line: String, workingDirectory: Path?): TypeSpecDiagnosticLink? {
        val prefixMatch = timestampPrefix.find(line)
        val contentStart = prefixMatch?.let { it.range.last + 1 }
            // Untimestamped lines may still indent related locations.
            ?: (line.length - line.trimStart().length)
        val content = line.substring(contentStart)
        val match = diagnosticLocation.find(content) ?: return null
        val pathGroup = match.groups[1] ?: return null
        val lineGroup = match.groups[2] ?: return null
        val columnGroup = match.groups[3] ?: return null
        val rawPath = pathGroup.value.trim()
        val path = Paths.get(rawPath)
        val resolved = if (path.isAbsolute || workingDirectory == null) {
            path
        } else {
            workingDirectory.resolve(path).normalize()
        }
        return TypeSpecDiagnosticLink(
            rawPath = rawPath,
            path = resolved,
            line = lineGroup.value.toIntOrNull() ?: return null,
            column = columnGroup.value.toIntOrNull() ?: return null,
            startOffset = contentStart + pathGroup.range.first,
            endOffset = contentStart + pathGroup.range.first + rawPath.length,
        )
    }
}
