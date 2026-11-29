package com.example.typespec

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TypeSpecStructureParserTest {
    @Test
    fun parseFindsTopLevelDeclarations() {
        val text = """
            namespace Demo;
            model Pet { name: string; }
            interface HasName { name: string; }
            op listPets(): Pet[];
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        // `namespace Demo;` is file-scoped, so the remaining declarations nest under it.
        assertEquals(listOf("namespace Demo"), nodes.map { "${it.kind} ${it.name}" })
        assertEquals(
            listOf("model Pet", "interface HasName", "op listPets"),
            nodes.single().children.map { "${it.kind} ${it.name}" },
        )
    }

    @Test
    fun parseNestsDeclarationsInsideNamespace() {
        val text = """
            namespace Demo {
              model Pet {
                name: string;
              }
            }
            model Other {}
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(listOf("namespace Demo", "model Other"), nodes.map { "${it.kind} ${it.name}" })
        assertEquals(
            listOf("model Pet"),
            nodes[0].children.map { "${it.kind} ${it.name}" },
        )
        assertEquals(listOf("property name"), nodes[0].children[0].children.map { "${it.kind} ${it.name}" })
    }

    @Test
    fun parseCollectsEnumMembers() {
        val text = """
            enum Status {
              active,
              inactive,
            }
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(
            listOf("member active", "member inactive"),
            nodes.single().children.map { "${it.kind} ${it.name}" },
        )
    }

    @Test
    fun parseCollectsInterfaceOperations() {
        val text = """
            interface Items {
              @get list(): Item[];
              op read(@path id: string): Item;
            }
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(
            listOf("operation list", "op read"),
            nodes.single().children.map { "${it.kind} ${it.name}" },
        )
    }

    @Test
    fun parseCollectsModelPropertiesAcrossNestedScopes() {
        val text = """
            model Pet {
              name: string;
              tags: string[];
            }
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(
            listOf("property name", "property tags"),
            nodes.single().children.map { "${it.kind} ${it.name}" },
        )
    }

    @Test
    fun parseIgnoresCommentsAndStrings() {
        val text = """
            // model NotThis {}
            /* op alsoNotThis(): void; */
            model Pet { name: "model NotThisEither"; }
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(listOf("model Pet"), nodes.map { "${it.kind} ${it.name}" })
    }

    @Test
    fun blockCommentDoesNotMergeTokens() {
        val nodes = TypeSpecStructureParser.parse("model/*c*/Pet {}")
        assertEquals(listOf("model Pet"), nodes.map { "${it.kind} ${it.name}" })
    }

    @Test
    fun escapedQuoteDoesNotEndString() {
        val text = """model Pet { name: "a\"}"; }""" + "\nmodel Next {}"

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(listOf("model Pet", "model Next"), nodes.map { "${it.kind} ${it.name}" })
    }

    @Test
    fun parseUnionExtendsClause() {
        val text = """
            union Pet extends PetBase {
              cat: Cat,
            }
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(listOf("union Pet"), nodes.map { "${it.kind} ${it.name}" })
    }

    @Test
    fun parseIgnoresNestedDeclarationExpressions() {
        val text = """
            model Foo {
              status: enum { active, inactive };
              unit: scalar extends string;
            }
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(listOf("model Foo"), nodes.map { "${it.kind} ${it.name}" })
    }

    @Test
    fun parseIgnoresDeclarationExpressionsOnContinuationLines() {
        val text = """
            alias Status =
              enum { active, inactive };
            alias Boxed =
              model Inner { x: string };
            alias Choice = string |
              int32;
            model Real {}
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(
            listOf("alias Status", "alias Boxed", "alias Choice", "model Real"),
            nodes.map { "${it.kind} ${it.name}" },
        )
    }

    @Test
    fun parseTracksLineNumbers() {
        val text = "namespace Demo;\n\nop listPets(): void;"

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(0, nodes[0].line)
        assertEquals(2, nodes[0].children.single().line)
    }
}

class TypeSpecStructureParserHierarchyTest {
    private fun describe(nodes: List<TypeSpecStructureNode>, indent: String = ""): List<String> =
        nodes.flatMap { node ->
            listOf("$indent${node.kind} ${node.name}") + describe(node.children, "$indent  ")
        }

    @Test
    fun fileScopedNamespaceGroupsFollowingDeclarations() {
        val text = """
            namespace Demo;
            model Pet {
              name: string;
            }
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(
            listOf("namespace Demo", "  model Pet", "    property name"),
            describe(nodes),
        )
    }

    @Test
    fun inlineMembersOnDeclarationLineAreCollected() {
        val nodes = TypeSpecStructureParser.parse("model Pet { name: string; age: int32; }")
        assertEquals(
            listOf("property name", "property age"),
            nodes.single().children.map { "${it.kind} ${it.name}" },
        )
    }

    @Test
    fun inlineEnumMembersAreCollected() {
        val nodes = TypeSpecStructureParser.parse("enum Status { active, inactive }")
        assertEquals(
            listOf("member active", "member inactive"),
            nodes.single().children.map { "${it.kind} ${it.name}" },
        )
    }

    @Test
    fun multipleMembersOnOneLineInsideBlockAreCollected() {
        val text = """
            model Pet {
              name: string; age: int32;
            }
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(
            listOf("property name", "property age"),
            nodes.single().children.map { "${it.kind} ${it.name}" },
        )
    }

    @Test
    fun declarationAfterTrailingCommaEnumIsNotSwallowed() {
        val text = """
            enum Status {
              active,
              inactive,
            }
            model Pet {}
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(listOf("enum Status", "model Pet"), nodes.map { "${it.kind} ${it.name}" })
    }
}

class TypeSpecStructureParserSeparatorsTest {
    @Test
    fun commaSeparatedModelPropertiesAreCollected() {
        val nodes = TypeSpecStructureParser.parse("model Pet { name: string, age: int32 }")
        assertEquals(
            listOf("property name", "property age"),
            nodes.single().children.map { "${it.kind} ${it.name}" },
        )
    }

    @Test
    fun semicolonSeparatedEnumMembersAreCollected() {
        val nodes = TypeSpecStructureParser.parse("enum Status { active; inactive; }")
        assertEquals(
            listOf("member active", "member inactive"),
            nodes.single().children.map { "${it.kind} ${it.name}" },
        )
    }

    @Test
    fun braceOnNextLineNamespaceDoesNotSwallowFollowingTopLevel() {
        val text = """
            namespace Demo
            {
              model Pet {}
            }
            model Other {}
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(listOf("namespace Demo", "model Other"), nodes.map { "${it.kind} ${it.name}" })
        assertEquals(listOf("model Pet"), nodes[0].children.map { "${it.kind} ${it.name}" })
    }

    @Test
    fun templateConstraintBraceDoesNotOpenModelBody() {
        val text = "model Pet<T extends { x: string }> { name: string; }"
        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(
            listOf("property name"),
            nodes.single().children.map { "${it.kind} ${it.name}" },
        )
    }
}

class TypeSpecStructureParserAllmanTest {
    @Test
    fun allmanStyleModelNestsProperties() {
        val text = """
            model Pet
            {
              name: string;
            }
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(
            listOf("property name"),
            nodes.single().children.map { "${it.kind} ${it.name}" },
        )
    }
}

class TypeSpecStructureParserLineSplittingTest {
    @Test
    fun semicolonOnNextLineNamespaceIsFileScoped() {
        val text = """
            namespace Demo
            ;
            model Pet {}
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(listOf("namespace Demo"), nodes.map { "${it.kind} ${it.name}" })
        assertEquals(listOf("model Pet"), nodes.single().children.map { "${it.kind} ${it.name}" })
    }

    @Test
    fun membersOnAllmanBraceLineAreCollected() {
        val text = """
            model Pet
            { name: string; }
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        assertEquals(
            listOf("property name"),
            nodes.single().children.map { "${it.kind} ${it.name}" },
        )
    }

    @Test
    fun propertyAfterMultilineArrayCloseIsCollected() {
        val text = """
            model Pet {
              values: [
                string,
              ]; name: string;
            }
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        val names = nodes.single().children.map { "${it.kind} ${it.name}" }
        assertEquals(true, names.contains("property name"), names.toString())
    }
}

class TypeSpecStructureParserScopeEndTest {
    @Test
    fun declarationAfterClosingBraceIsNotAnEnumMember() {
        val text = """
            enum Status
            { active, inactive } model Pet {}
        """.trimIndent()

        val nodes = TypeSpecStructureParser.parse(text)
        val enumNode = nodes.first { it.kind == "enum" }
        assertEquals(
            listOf("member active", "member inactive"),
            enumNode.children.map { "${it.kind} ${it.name}" },
        )
    }
}
