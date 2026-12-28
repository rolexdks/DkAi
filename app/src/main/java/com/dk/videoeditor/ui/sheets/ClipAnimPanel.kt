package com.dk.videoeditor.ui.sheets

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.model.ClipAnimation
import com.dk.videoeditor.model.ClipCombo
import com.dk.videoeditor.model.ClipMotion
import com.dk.videoeditor.ui.*
import com.dk.videoeditor.ui.theme.DkColors

/** "Animation" for a clip or overlay: In (start), Out (end) and Combo (loops the whole clip). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClipAnimPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val c = vm.selectedClip(); val o = vm.selectedOverlay()
    val a = c?.anim ?: o?.anim ?: run { onDone(); return }
    val dur = c?.durationMs ?: o!!.durationMs
    var tab by remember { mutableIntStateOf(0) }
    fun set(live: Boolean = false, f: (ClipAnimation) -> ClipAnimation) {
        c?.let { vm.updateClip(it.id, live) { x -> x.copy(anim = f(x.anim)) } }
        o?.let { vm.updateOverlay(it.id, live) { x -> x.copy(anim = f(x.anim)) } }
    }
    ToolPanel("एनीमेशन", onDone) {
        ChipRow {
            Chip("इन (In)", tab == 0) { tab = 0 }
            Chip("आउट (Out)", tab == 1) { tab = 1 }
            Chip("कॉम्बो", tab == 2) { tab = 2 }
        }
        Spacer(Modifier.height(4.dp))
        when (tab) {
            0, 1 -> {
                val cur = if (tab == 0) a.inMotion else a.outMotion
                FlowRow {
                    ClipMotion.entries.forEach { m ->
                        Chip(m.hi, cur == m) {
                            set { if (tab == 0) it.copy(inMotion = m) else it.copy(outMotion = m) }
                            if (m != ClipMotion.NONE) vm.previewAnimation(tab)
                        }
                    }
                }
                if (cur != ClipMotion.NONE) {
                    val ms = if (tab == 0) a.inMs else a.outMs
                    val max = (dur * 0.9f).coerceIn(300f, 5000f)
                    DkSlider("अवधि", ms.toFloat(), 100f..max, format = { "%.1f s".format(it / 1000f) },
                        onChange = { v -> set(true) { if (tab == 0) it.copy(inMs = v.toLong()) else it.copy(outMs = v.toLong()) } },
                        onEnd = { vm.endLive(); vm.previewAnimation(tab) })
                }
            }
            else -> {
                FlowRow {
                    ClipCombo.entries.forEach { m ->
                        Chip(m.hi, a.combo == m) { set { it.copy(combo = m) }; if (m != ClipCombo.NONE) vm.previewAnimation(2) }
                    }
                }
                if (a.combo != ClipCombo.NONE) {
                    if (a.combo != ClipCombo.KEN_BURNS)
                        DkSlider("स्पीड (एक चक्कर)", a.comboMs.toFloat(), 300f..4000f, format = { "%.1f s".format(it / 1000f) },
                            onChange = { v -> set(true) { it.copy(comboMs = v.toLong()) } }, onEnd = { vm.endLive() })
                    DkSlider("तीव्रता", a.comboK * 100f, 0f..100f, format = { "${it.toInt()}%" },
                        onChange = { v -> set(true) { it.copy(comboK = v / 100f) } }, onEnd = { vm.endLive() })
                }
            }
        }
        if (!a.isNone) {
            Spacer(Modifier.height(6.dp))
            Chip("सब हटाएँ", false) { set { ClipAnimation() } }
        }
        Text("टिप: इन क्लिप की शुरुआत में, आउट आखिर में चलता है; कॉम्बो पूरे क्लिप पर लूप होता है।", color = DkColors.TextDim, fontSize = 11.sp)
    }
}
