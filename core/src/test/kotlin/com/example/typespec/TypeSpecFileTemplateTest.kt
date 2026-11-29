package com.example.typespec

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TypeSpecFileTemplateTest {
    private fun templateText(name: String): String {
        val stream = javaClass.classLoader.getResourceAsStream("fileTemplates/$name.tsp.ft")
        assertNotNull(stream, "fileTemplates/$name.tsp.ft should be on the classpath")
        return stream!!.bufferedReader().use { it.readText() }
    }

    @Test
    fun bundledTemplatesExistOnClasspath() {
        templateText("TypeSpec File")
        templateText("TypeSpec Service")
    }

    @Test
    fun serviceTemplateContainsRestSkeleton() {
        val text = templateText("TypeSpec Service")
        assertTrue(text.contains("using TypeSpec.Http;"))
        assertTrue(text.contains("@route(\"/items\")"))
        assertTrue(text.contains("\${NAME}"), "template should use the NAME variable")
    }

    @Test
    fun fileTemplateContainsNamespace() {
        val text = templateText("TypeSpec File")
        assertTrue(text.contains("namespace \${NAME};"))
    }
}
