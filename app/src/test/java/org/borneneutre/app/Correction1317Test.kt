package org.borneneutre.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class Correction1317Test {
    // La variante par défaut de MapLibre 13 exige Vulkan : les téléphones sans Vulkan seraient exclus.
    @Test fun carte_en_opengl() {
        val g = listOf(File("build.gradle.kts"), File("app/build.gradle.kts")).first { it.isFile }.readText()
        assertTrue(g.contains("org.maplibre.gl:android-sdk-opengl:"))
    }
}
