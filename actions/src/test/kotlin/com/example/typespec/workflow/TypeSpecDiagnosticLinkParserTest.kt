package com.example.typespec.workflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Paths

class TypeSpecDiagnosticLinkParserTest {
    private val projectRoot = Paths.get("/home/user/project")

    @Test
    fun parsesRelativePathDiagnostic() {
        val line = "main.tsp:12:5 - error invalid-type: Type 'abc' is not defined"

        val link = TypeSpecDiagnosticLinkParser.parse(line, projectRoot)

        assertEquals(Paths.get("/home/user/project/main.tsp"), link?.path)
        assertEquals(12, link?.line)
        assertEquals(5, link?.column)
        assertEquals(0, link?.startOffset)
    }

    @Test
    fun parsesAbsolutePathDiagnostic() {
        val line = "/abs/path/spec/main.tsp:3:1 - warning unused-import: unused"

        val link = TypeSpecDiagnosticLinkParser.parse(line, projectRoot)

        assertEquals(Paths.get("/abs/path/spec/main.tsp"), link?.path)
    }

    @Test
    fun parsesDiagnosticInsideTimestampedOutputLine() {
        val line = "[16:00:00] main.tsp:7:2 - error no-entrypoint: missing"

        val link = TypeSpecDiagnosticLinkParser.parse(line, projectRoot)

        assertEquals(Paths.get("/home/user/project/main.tsp"), link?.path)
        assertEquals(11, link?.startOffset)
    }

    @Test
    fun parsesPathsContainingSpaces() {
        val line = "specs/my service/main.tsp:4:2 - error invalid-type: bad"

        val link = TypeSpecDiagnosticLinkParser.parse(line, projectRoot)

        assertEquals(Paths.get("/home/user/project/specs/my service/main.tsp"), link?.path)
        assertEquals("specs/my service/main.tsp", link?.rawPath)
    }

    @Test
    fun parsesIndentedRelatedLocations() {
        val line = "  main.tsp:9:1 - error duplicate: also here"

        val link = TypeSpecDiagnosticLinkParser.parse(line, projectRoot)

        assertEquals(Paths.get("/home/user/project/main.tsp"), link?.path)
        assertEquals(2, link?.startOffset)
    }

    @Test
    fun ignoresNonDiagnosticLines() {
        assertNull(TypeSpecDiagnosticLinkParser.parse("Compiling...", projectRoot))
        assertNull(TypeSpecDiagnosticLinkParser.parse("Process finished with exit code 1", projectRoot))
        assertNull(TypeSpecDiagnosticLinkParser.parse("main.tsp:12:5 - info: not a diagnostic level", projectRoot))
    }
}
