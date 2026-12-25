package com.dk.videoeditor

import com.dk.videoeditor.editor.EDIT_TEMPLATES
import com.dk.videoeditor.engine.lut.Lut
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LutTest {
    private fun cube(n: Int, f: (Float, Float, Float) -> Triple<Float, Float, Float>) = buildString {
        appendLine("TITLE \"t\""); appendLine("# comment"); appendLine("LUT_3D_SIZE $n")
        val m = (n - 1).toFloat()
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            val (x, y, z) = f(r / m, g / m, b / m); appendLine("$x $y $z")
        }
    }

    @Test fun identityCubeIsIdentity() {
        val l = Lut.parseCube(cube(5) { r, g, b -> Triple(r, g, b) })!!
        val o = FloatArray(3)
        for (v in listOf(0f, 0.13f, 0.5f, 0.77f, 1f)) {
            l.lookup(v, 1f - v, v * 0.5f, o)
            assertEquals(v, o[0], 0.01f); assertEquals(1f - v, o[1], 0.01f); assertEquals(v * 0.5f, o[2], 0.01f)
        }
    }

    @Test fun cubeOrderRedFastest() {
        // output = (b, r, g): checks the .cube r-fastest order is mapped to the right axes
        val l = Lut.parseCube(cube(9) { r, g, b -> Triple(b, r, g) })!!.resample(Lut.SIZE)
        val o = FloatArray(3)
        l.lookup(0.9f, 0.2f, 0.4f, o)
        assertEquals(0.4f, o[0], 0.01f); assertEquals(0.9f, o[1], 0.01f); assertEquals(0.2f, o[2], 0.01f)
    }

    @Test fun badFilesAreRejected() {
        assertNull(Lut.parseCube("LUT_1D_SIZE 4\n0 0 0\n"))
        assertNull(Lut.parseCube("LUT_3D_SIZE 2\n0 0 0\n1 1 1\n"))
        assertNull(Lut.parseCube("hello"))
    }

    @Test fun catalogMatchesFilesAndTemplates() {
        val asset = File("src/main/assets/luts_catalog.json").readText()
        assertEquals(File("../luts/catalog.json").readText(), asset)
        val luts = Json.parseToJsonElement(asset).jsonObject["luts"]!!.jsonArray.map { it.jsonObject }
        assertTrue(luts.size >= 50)
        val ids = luts.map { it["id"]!!.jsonPrimitive.content }
        assertEquals(ids.size, ids.toSet().size)
        ids.forEach { id ->
            assertTrue(id, File("../luts/files/$id.png").length() > 1000)
            assertTrue(id, File("../luts/preview/$id.png").length() > 200)
        }
        val withLut = EDIT_TEMPLATES.mapNotNull { it.lut }
        assertTrue(withLut.size >= 20)
        withLut.forEach { assertTrue(it, it in ids) }
        assertNotNull(EDIT_TEMPLATES.firstOrNull { it.lut == "cine_blockbuster" })
    }
}
