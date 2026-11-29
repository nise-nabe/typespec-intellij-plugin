import org.gradle.api.plugins.jvm.JvmTestSuite
import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    id("typespec.intellij-module-conventions")
}

dependencies {
    implementation(project(":core"))
    intellijPlatform {
        bundledPlugin("JavaScript")
        bundledPlugin("NodeJS")
        bundledModule("intellij.platform.execution.impl")
        testFramework(TestFrameworkType.Platform)
    }
}

testing {
    suites {
        @Suppress("UnstableApiUsage")
        named<JvmTestSuite>("test") {
            useJUnitJupiter(libs.versions.junit.get())

            dependencies {
                implementation(testFixtures(project(":core")))
                implementation(libs.junit.junit4)
                runtimeOnly(libs.junit.vintage.engine)
            }
        }
    }
}
