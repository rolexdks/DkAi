package com.dk.videoeditor.engine.bokeh

import com.dk.videoeditor.model.AdjustmentLayer

/**
 * Subject separation for the bokeh engine. The person masks come from the app's existing body tracker
 * (MediaPipe selfie segmenter on-device, ML Kit subject segmentation as fallback): every frame of the layer
 * is segmented once in the background at full quality and cached as PNG masks, so live preview does no ML
 * work per frame (no lag) and export uses exactly the same accurate masks. The shader then feathers the mask
 * edge with a smoothstep over ~3 px.
 */
object BokehSegmentationHelper {
    const val MODE_PORTRAIT = 0
    const val MODE_FULL_FRAME = 1
    const val MODE_OVERLAY = 2

    val modeNames = listOf("Portrait DSLR", "Full-Frame", "Floating Overlay")
    val modeHindi = listOf("पोर्ट्रेट DSLR बोके", "पूरे फ्रेम पर बोके", "उड़ती रोशनी (ओवरले)")

    /** Only portrait mode needs the person mask ("body" = tracked automatically). */
    fun categoryFor(mode: Int): String = if (mode == MODE_PORTRAIT) "body" else "video"

    fun needsMask(mode: Int) = mode == MODE_PORTRAIT

    /** Hindi status line for the panel. */
    fun status(layer: AdjustmentLayer, tracking: Float?): String = when {
        !needsMask(layer.bokeh.mode) -> "इस मोड में व्यक्ति ढूँढने की ज़रूरत नहीं"
        tracking != null -> "व्यक्ति ढूँढा जा रहा है… ${(tracking * 100).toInt()}% (तब तक पूरा फ्रेम ब्लर दिखेगा)"
        layer.masksValid -> "व्यक्ति मिल गया: वह शार्प रहेगा, सिर्फ़ पीछे बोके"
        layer.maskDir != null -> "Effect बड़ा/खिसका है: बाकी हिस्से के लिए फिर से ढूँढ रहे हैं"
        else -> "व्यक्ति अभी नहीं मिला: Re-track दबाएँ"
    }
}
