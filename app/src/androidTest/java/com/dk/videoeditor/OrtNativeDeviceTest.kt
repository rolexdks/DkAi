package com.dk.videoeditor

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dk.videoeditor.engine.ml.OrtNative
import com.dk.videoeditor.engine.ml.SelfieSeg
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real-device check: the downloaded ONNX engine loads and the selfie model finds the person. */
@RunWith(AndroidJUnit4::class)
class OrtNativeDeviceTest {
    @Test fun downloadedEngineRunsSelfieModel() = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        // CI passes the branch commit so the files are tested before they reach main
        InstrumentationRegistry.getArguments().getString("dkBase")?.let { base ->
            OrtNative.bases.add(0, "${base}models/ort-${OrtNative.VERSION}/")
            SelfieSeg.bases.add(0, "${base}models/")
        }
        val vendor = System.getProperty("java.vendor")
        val engineOk = OrtNative.ensure(ctx)
        android.util.Log.i("DKTEST", "engine=$engineOk err=${OrtNative.lastError}")
        assertTrue("engine: ${OrtNative.lastError}", engineOk)
        assertEquals("properties restored", vendor, System.getProperty("java.vendor"))
        val modelOk = SelfieSeg.ensure(ctx)
        assertTrue("model: ${SelfieSeg.lastError}", modelOk)
        val bmp = inst.context.assets.open("person.jpg").use { BitmapFactory.decodeStream(it) }
        val m = SelfieSeg.predict(bmp)
        assertEquals(SelfieSeg.S * SelfieSeg.S, m.size)
        val mean = m.average()
        // person in the middle, background at the corners
        val centre = m[(SelfieSeg.S * 2 / 3) * SelfieSeg.S + SelfieSeg.S / 2]
        val corner = m[5 * SelfieSeg.S + 5]
        android.util.Log.i("DKTEST", "mean=$mean centre=$centre corner=$corner abi=${OrtNative.abi}")
        assertTrue("mean $mean", mean in 0.1..0.4)
        assertTrue("centre $centre", centre > 0.8f)
        assertTrue("corner $corner", corner < 0.2f)
        // second load is a no-op
        assertTrue(OrtNative.loadIfInstalled(ctx))
    }
}
