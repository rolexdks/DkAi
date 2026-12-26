package com.dk.videoeditor

import com.dk.videoeditor.engine.opengl.TransitionShader
import com.dk.videoeditor.model.TransitionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitionShaderTest {
    @Test fun everyTypeGetsAFlatShaderWithItsOwnBranch() {
        val full = TransitionShader.FRAGMENT
        TransitionType.values().filter { it.id > 0 }.forEach { tt ->
            val s = TransitionShader.forType(tt.id)
            assertFalse("${tt.name} still has the else-if chain", s.contains("else if (t =="))
            assertEquals("${tt.name} braces", s.count { it == '{' }, s.count { it == '}' })
            assertTrue("${tt.name} writes col", s.contains("col ="))
            assertTrue("${tt.name} much smaller", s.length < full.length / 3)
            assertTrue(s.contains("gl_FragColor"))
        }
        // a type with its own branch keeps that branch's code
        assertTrue(TransitionShader.forType(1).contains("mix(fromC(uv), toC(uv), q)"))
    }
}
