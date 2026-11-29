package com.example.typespec

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TypeSpecRouteParserTest {
    private fun endpoints(text: String): List<String> =
        TypeSpecRouteParser.parse(text).map { "${it.method} ${it.path} (${it.operationName})" }

    @Test
    fun parsesInterfaceRoutesWithVerbDecorators() {
        val text = """
            import "@typespec/http";
            using TypeSpec.Http;

            @route("/items")
            interface Items {
              @get list(): Item[];
              @get read(@path id: string): Item;
              @post create(@body item: Item): Item;
            }
        """.trimIndent()

        assertEquals(
            listOf("GET /items (list)", "GET /items/{id} (read)", "POST /items (create)"),
            endpoints(text),
        )
    }

    @Test
    fun combinesNamespaceAndInterfaceRoutes() {
        val text = """
            @route("/api")
            namespace Api {
              @route("/pets")
              interface Pets {
                @get
                op list(): Pet[];
              }
            }
        """.trimIndent()

        assertEquals(listOf("GET /api/pets (list)"), endpoints(text))
    }

    @Test
    fun appliesOperationLevelRoute() {
        val text = """
            interface Items {
              @route("/special/{id}")
              @get
              op readSpecial(@path id: string): Item;
            }
        """.trimIndent()

        assertEquals(listOf("GET /special/{id} (readSpecial)"), endpoints(text))
    }

    @Test
    fun inlineFormIsParsed() {
        val text = """@route("/items") interface Items { @get op list(): Item[]; }"""

        assertEquals(listOf("GET /items (list)"), endpoints(text))
    }

    @Test
    fun ignoresOperationsWithoutVerb() {
        val text = """
            interface Items {
              op helper(): void;
            }
        """.trimIndent()

        assertEquals(emptyList<String>(), endpoints(text))
    }

    @Test
    fun ignoresRoutesInComments() {
        val text = """
            // @route("/commented")
            // @get op nope(): void;
            /* @route("/block") */
            @route("/real")
            interface Items {
              @get op list(): Item[];
            }
        """.trimIndent()

        assertEquals(listOf("GET /real (list)"), endpoints(text))
    }

    @Test
    fun pathTemplateBracesDoNotBreakScoping() {
        val text = """
            @route("/items/{id}")
            interface Items {
              @get op read(@path id: string): Item;
            }
            @route("/other")
            interface Other {
              @post op create(): void;
            }
        """.trimIndent()

        assertEquals(
            listOf("GET /items/{id} (read)", "POST /other (create)"),
            endpoints(text),
        )
    }

    @Test
    fun decoratorNamesInsideStringsAreNotDetected() {
        val text = """
            interface Items {
              @doc("use @post for creation instead")
              @get
              op list(): Item[];
            }
        """.trimIndent()

        assertEquals(listOf("GET / (list)"), endpoints(text))
    }

    @Test
    fun pathParametersNotInRouteTemplateAreAppended() {
        val text = """
            @route("/items")
            interface Items {
              @get
              op read(
                @path id: string,
              ): Item;
            }
        """.trimIndent()

        assertEquals(listOf("GET /items/{id} (read)"), endpoints(text))
    }

    @Test
    fun pathParametersAlreadyInRouteTemplateAreNotDuplicated() {
        val text = """
            interface Items {
              @route("/items/{id}")
              @get op read(@path id: string): Item;
            }
        """.trimIndent()

        assertEquals(listOf("GET /items/{id} (read)"), endpoints(text))
    }

    @Test
    fun scopesDoNotLeakAcrossSiblingInterfaces() {
        val text = """
            @route("/a")
            interface A {
              @get op listA(): void;
            }
            interface B {
              @get op listB(): void;
            }
        """.trimIndent()

        assertEquals(
            listOf("GET /a (listA)", "GET / (listB)"),
            endpoints(text),
        )
    }
}

class TypeSpecRouteParserEdgeCasesTest {
    @Test
    fun explicitPathTemplateNamePositionalIsUsed() {
        val endpoints = TypeSpecRouteParser.parse(
            """
            @route("/items")
            interface Items {
                @get read(@path("itemId") id: string): Item;
            }
            """.trimIndent(),
        )
        assertEquals("/items/{itemId}", endpoints.single().path)
    }

    @Test
    fun explicitPathTemplateNameObjectIsUsed() {
        val endpoints = TypeSpecRouteParser.parse(
            """
            @route("/items")
            interface Items {
                @get read(@path(#{name: "itemId"}) id: string): Item;
            }
            """.trimIndent(),
        )
        assertEquals("/items/{itemId}", endpoints.single().path)
    }

    @Test
    fun pathMentionsInsideCommentsAndStringsAreIgnored() {
        val endpoints = TypeSpecRouteParser.parse(
            """
            @route("/items")
            interface Items {
                // example: read(@path fake: string)
                @get read(@path id: string): Item;
            }
            """.trimIndent(),
        )
        assertEquals("/items/{id}", endpoints.single().path)
    }

    @Test
    fun semicolonInsideStringDoesNotEndSignature() {
        val endpoints = TypeSpecRouteParser.parse(
            """
            @route("/items")
            interface Items {
                @get read(
                    @doc("use ; carefully")
                    @path id: string,
                    @path sub: string,
                ): Item;
            }
            """.trimIndent(),
        )
        assertEquals("/items/{id}/{sub}", endpoints.single().path)
    }

    @Test
    fun explodedPathVariableIsNotDuplicated() {
        val endpoints = TypeSpecRouteParser.parse(
            """
            @route("/files/{+path}")
            interface Files {
                @get read(@path path: string): string;
            }
            """.trimIndent(),
        )
        assertEquals("/files/{+path}", endpoints.single().path)
    }
}

class TypeSpecRouteParserPathOptionsTest {
    @Test
    fun styleKeyBeforeNameIsNotUsedAsTemplateName() {
        val endpoints = TypeSpecRouteParser.parse(
            """
            @route("/items")
            interface Items {
                @get read(@path(#{style: "simple", name: "itemId"}) id: string): Item;
            }
            """.trimIndent(),
        )
        assertEquals("/items/{itemId}", endpoints.single().path)
    }

    @Test
    fun objectWithoutNameUsesParameterName() {
        val endpoints = TypeSpecRouteParser.parse(
            """
            @route("/items")
            interface Items {
                @get read(@path(#{style: "matrix"}) id: string): Item;
            }
            """.trimIndent(),
        )
        assertEquals("/items/{id}", endpoints.single().path)
    }
}

class TypeSpecRouteParserPathSyntaxTest {
    @Test
    fun backtickQuotedNameKeyIsUsed() {
        val endpoints = TypeSpecRouteParser.parse(
            "interface I {\n@get read(@path(#{`name`: \"itemId\"}) id: string): string;\n}",
        )
        assertEquals("/{itemId}", endpoints.single().path)
    }

    @Test
    fun parenthesizedExplicitNameIsUsed() {
        val endpoints = TypeSpecRouteParser.parse(
            "interface I {\n@get read(@path((\"itemId\")) id: string): string;\n}",
        )
        assertEquals("/{itemId}", endpoints.single().path)
    }
}
