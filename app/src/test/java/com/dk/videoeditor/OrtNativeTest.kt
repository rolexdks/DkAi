package com.dk.videoeditor

import com.dk.videoeditor.engine.ml.OrtNative
import com.dk.videoeditor.engine.ml.SelfieSeg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrtNativeTest {
    @Test fun picksBestAbiTheAppHasFilesFor() {
        assertEquals("arm64-v8a", OrtNative.pickAbi(listOf("arm64-v8a", "armeabi-v7a", "armeabi")))
        assertEquals("armeabi-v7a", OrtNative.pickAbi(listOf("armeabi-v7a", "armeabi")))
        assertEquals("x86_64", OrtNative.pickAbi(listOf("x86_64", "x86")))
        assertNull(OrtNative.pickAbi(listOf("x86", "mips")))
    }

    @Test fun everyAbiHasEngineAndJniFiles() {
        for ((abi, libs) in OrtNative.LIBS) {
            assertEquals(abi, listOf("libonnxruntime.so", "libonnxruntime4j_jni.so"), libs.map { it.name })
            libs.forEach { assertEquals(64, it.sha.length) }
        }
    }

    @Test fun selfieInputIsRgbNhwc() {
        val a = SelfieSeg.toInput(intArrayOf(0xFFFF8000.toInt(), 0xFF0000FF.toInt()))
        assertEquals(6, a.size)
        assertEquals(1f, a[0], 1e-6f); assertEquals(128 / 255f, a[1], 1e-6f); assertEquals(0f, a[2], 1e-6f)
        assertEquals(1f, a[5], 1e-6f)
    }

    @Test fun modelFilesInRepoMatchTheApp() {
        val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "models").isDirectory }
        val f = java.io.File(root, "models/${SelfieSeg.FILE}")
        assertEquals(SelfieSeg.SIZE, f.length())
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
        assertEquals(SelfieSeg.SHA, sha)
        for (abi in OrtNative.LIBS.keys) for (l in OrtNative.LIBS.getValue(abi))
            assert(java.io.File(root, "models/ort-${OrtNative.VERSION}/$abi/${l.name}.gz").exists()) { "$abi ${l.name}" }
    }
}
