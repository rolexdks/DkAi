package com.dk.videoeditor.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.engine.face.FaceLandmarker
import com.dk.videoeditor.ui.Chip
import com.dk.videoeditor.ui.ChipRow
import com.dk.videoeditor.ui.DkSlider
import com.dk.videoeditor.ui.PrimaryButton
import com.dk.videoeditor.ui.ToolPanel
import com.dk.videoeditor.ui.theme.DkColors

/** Hindi help box shown at the top of a tool. */
@Composable
fun HindiInfo(text: String) {
    Text(
        text, color = DkColors.TextDim, fontSize = 12.sp, lineHeight = 17.sp,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).background(DkColors.Panel2, RoundedCornerShape(10.dp)).padding(10.dp),
    )
}

/** Eye contact: the person looks into the camera even when reading a script. */
@Composable
fun EyeContactPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val clip = vm.selectedClip() ?: vm.project.clipAt(vm.playhead)?.let { vm.project.clips[it.first] }
    LaunchedEffect(Unit) { FaceLandmarker.init(ctx) }
    ToolPanel("आई कॉन्टैक्ट (Eye contact)", onDone) {
        HindiInfo(
            "यह क्या करता है: अगर वीडियो में आप स्क्रिप्ट पढ़ रहे हैं या कैमरे से थोड़ा हटकर देख रहे हैं, तो यह आपकी आँखों की पुतली को " +
                "धीरे से बीच में लाकर ऐसा दिखाता है जैसे आप सीधे कैमरे में देख रहे हों। पलकें और चेहरा वैसे ही रहते हैं। " +
                "पलक झपकने पर और चेहरा बहुत ज़्यादा साइड में मुड़ा हो तो यह अपने-आप हल्का हो जाता है।\n" +
                "कैसे: 1) क्लिप चुनें  2) \"आई कॉन्टैक्ट लगाएँ\" दबाएँ  3) नीचे स्लाइडर से ताकत कम-ज़्यादा करें।\n" +
                "पहली बार 5 MB का फेस मॉडल इंटरनेट से आएगा (ऐप का साइज़ नहीं बढ़ता), उसके बाद सब फ़ोन पर ही बिना इंटरनेट चलता है।"
        )
        if (clip == null) { Text("पहले एक वीडियो जोड़ें", color = DkColors.Text, fontSize = 13.sp); return@ToolPanel }
        when (val st = FaceLandmarker.state) {
            is FaceLandmarker.State.Downloading -> {
                Text("फेस मॉडल डाउनलोड हो रहा है… ${(st.progress * 100).toInt()}%", color = DkColors.Text, fontSize = 13.sp)
                LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), color = DkColors.Yellow)
            }
            is FaceLandmarker.State.Error -> Text(st.message, color = DkColors.Danger, fontSize = 12.sp)
            else -> Unit
        }
        val tracked = clip.faceTrackPath != null && java.io.File(clip.faceTrackPath).exists()
        if (!tracked || clip.eyeContact <= 0.001f) {
            PrimaryButton("आई कॉन्टैक्ट लगाएँ", Modifier.fillMaxWidth().padding(vertical = 4.dp)) { vm.startEyeContact(clip.id, if (clip.eyeContact > 0f) clip.eyeContact else 1f) }
        } else {
            Text("चालू है: आँखें कैमरे की तरफ़", color = DkColors.Yellow, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
            DkSlider(
                "ताकत (कितना कैमरे की तरफ़)", clip.eyeContact * 100f, 0f..150f, format = { "${it.toInt()}%" },
                onChange = { vm.setEyeContactStrength(clip.id, it / 100f, live = true) },
                onEnd = { vm.endLive() },
            )
            ChipRow {
                Chip("हल्का 50%", false) { vm.setEyeContactStrength(clip.id, 0.5f, live = false) }
                Chip("नेचुरल 100%", false) { vm.setEyeContactStrength(clip.id, 1f, live = false) }
                Chip("तेज़ 130%", false) { vm.setEyeContactStrength(clip.id, 1.3f, live = false) }
                Chip("फिर से ट्रैक करें", false) { vm.startEyeContact(clip.id, clip.eyeContact, retrack = true) }
                Chip("हटाएँ", false) { vm.removeEyeContact(clip.id) }
            }
            Text(
                "टिप: अगर क्लिप को ट्रिम/लंबा किया है तो \"फिर से ट्रैक करें\" दबाएँ। प्रीव्यू और एक्सपोर्ट दोनों में लगता है।",
                color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** Face tracking: text / sticker / photo follows the face, or the video keeps the face in frame. */
@Composable
fun FaceTrackPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { FaceLandmarker.init(ctx) }
    val text = vm.selectedText(); val ov = vm.selectedOverlay()
    val clip = vm.selectedClip() ?: vm.project.clipAt(vm.playhead)?.let { vm.project.clips[it.first] }
    var withSize by remember { mutableStateOf(true) }
    ToolPanel("फेस ट्रैकिंग (Face tracking)", onDone) {
        HindiInfo(
            "यह क्या करता है: वीडियो में चेहरा कहाँ है, यह हर फ्रेम में ढूँढता है।\n" +
                "1) टेक्स्ट / स्टिकर / फ़ोटो चुनकर \"चेहरे के साथ चलाएँ\" दबाएँ: वह चीज़ चेहरे के साथ-साथ चलेगी (नाम का टैग, चश्मा, इमोजी, ब्लर वगैरह)।\n" +
                "2) वीडियो क्लिप चुनकर \"चेहरा फ्रेम में रखें\" दबाएँ: वीडियो अपने-आप ज़ूम होकर चेहरे को बीच में रखता है, कैमरा-मैन की तरह धीरे-धीरे।\n" +
                "पहली बार 5 MB का फेस मॉडल डाउनलोड होगा, फिर सब फ़ोन पर बिना इंटरनेट।"
        )
        (FaceLandmarker.state as? FaceLandmarker.State.Downloading)?.let { st ->
            Text("फेस मॉडल डाउनलोड हो रहा है… ${(st.progress * 100).toInt()}%", color = DkColors.Text, fontSize = 13.sp)
            LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), color = DkColors.Yellow)
        }
        if (text != null || ov != null) {
            val name = if (text != null) "टेक्स्ट \"${text.text.take(18)}\"" else "स्टिकर / फ़ोटो"
            Text("चुना हुआ: $name", color = DkColors.Text, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
            ChipRow {
                Chip("साइज़ भी चेहरे जैसा बदले", withSize) { withSize = !withSize }
            }
            PrimaryButton("चेहरे के साथ चलाएँ", Modifier.padding(vertical = 4.dp)) { vm.followFace(withSize) }
            ChipRow { Chip("ट्रैकिंग हटाएँ", false) { vm.stopFollowFace() } }
        } else if (clip != null) {
            Text("वीडियो क्लिप: चेहरा हमेशा फ्रेम में", color = DkColors.Text, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
            ChipRow {
                listOf(1.0f to "बिना ज़ूम", 1.3f to "1.3x", 1.6f to "1.6x", 2.0f to "2x क्लोज़-अप").forEach { (z, l) ->
                    Chip(l, false) { vm.keepFaceInFrame(clip.id, z) }
                }
            }
            ChipRow { Chip("हटाएँ (वापस नॉर्मल)", false) { vm.stopKeepFace(clip.id) } }
            Text(
                "टिप: टेक्स्ट या स्टिकर को चेहरे के साथ चलाने के लिए पहले टाइमलाइन पर उसे चुनें, फिर यह टूल खोलें।",
                color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp),
            )
        } else Text("पहले एक वीडियो जोड़ें", color = DkColors.Text, fontSize = 13.sp)
    }
}
