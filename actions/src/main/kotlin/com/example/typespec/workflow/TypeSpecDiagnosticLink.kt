package com.example.typespec.workflow

import java.nio.file.Path
import java.nio.file.Paths

internal data class TypeSpecDiagnosticLink(
    val path: Path,
    val line: Int,
    val column: Int,
    val startOffset: Int,
    val endOffset: Int,
)

internal object TypeSpecDiagnosticLinkParser {
    // tsp CLI diagnostics are printed as `<path>:<line>:<column> - <level> <code>: <message>`,
    // matching TypeScript-style problem output. Paths may be absolute or relative to the
    // compilation working directory.
    private val diagnosticLocation = Regex(
        """(?:^|\s)((?:[A-Za-z]:)?[^\s:]+\.tsp):(\d+):(\d+)\s+-\s+(?:error|warning)""",
    )

    fun parse(line: String, workingDirectory: Path?): TypeSpecDiagnosticLink? {
        val match = diagnosticLocation.find(line) ?: return null
        val pathGroup = match.groups[1] ?: return null
        val lineGroup = match.groups[2] ?: return null
        val columnGroup = match.groups[3] ?: return null
        val path = Paths.get(pathGroup.value)
        val resolved = if (path.isAbsolute || workingDirectory == null) {
            path
        } else {
            workingDirectory.resolve(path).normalize()
        }
        return TypeSpecDiagnosticLink(
            path = resolved,
            line = lineGroup.value.toIntOrNull() ?: return null,
            column = columnGroup.value.toIntOrNull() ?: return null,
            startOffset = pathGroup.range.first,
            endOffset = columnGroup.range.last + 1,
        )
    }
}
