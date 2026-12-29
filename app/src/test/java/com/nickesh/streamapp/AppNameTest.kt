package com.nickesh.streamapp

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNameTest {

    private fun stringsXml(): String {
        // Gradle runs unit tests with the module directory (app/) as user.dir.
        val candidates = listOf(
            File("src/main/res/values/strings.xml"),
            File("app/src/main/res/values/strings.xml"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("strings.xml not found from ${System.getProperty("user.dir")}")
        return file.readText()
    }

    @Test
    fun launcherDisplayNameIsXStream() {
        assertTrue(
            "app_name must be xStream",
            stringsXml().contains("<string name=\"app_name\">xStream</string>"),
        )
    }
}
