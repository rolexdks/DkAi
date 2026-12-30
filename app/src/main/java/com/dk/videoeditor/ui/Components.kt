package com.dk.videoeditor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.ui.theme.DkColors

@Composable
fun ToolButton(icon: ImageVector, label: String, enabled: Boolean = true, active: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier
            .width(64.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val tint = when { !enabled -> DkColors.TextDim.copy(alpha = 0.4f); active -> DkColors.Yellow; else -> DkColors.Text }
        Icon(icon, label, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = tint, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
fun ToolRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** Phone / compact width (tablets and landscape keep the roomy sizes). */
@Composable
fun isCompactWidth(): Boolean = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600

/** Panel that replaces the timeline area while a tool is open (preview stays visible). */
/** (expanded, toggle) for the editor's bottom tool panel: big lists can open over the whole lower screen. */
val LocalPanelExpand = androidx.compose.runtime.staticCompositionLocalOf<Pair<Boolean, () -> Unit>?> { null }

@Composable
fun ToolPanel(
    title: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    scroll: Boolean = true,
    /** Small extra buttons in the title bar (before expand / done). */
    actions: (@Composable RowScope.() -> Unit)? = null,
    /**
     * Phones only: the panel's first control row replaces the title (no big heading). It scrolls sideways
     * when it does not fit; close / back, expand and the check stay fixed.
     */
    phoneBar: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    // phones: a tight title bar so the panel content (grids of effects / transitions) gets the room
    val compact = isCompactWidth()
    val btn = if (compact) Modifier.size(36.dp) else Modifier
    // fills the whole area below the video (no half-empty black part)
    Column(modifier.fillMaxWidth().fillMaxHeight().background(DkColors.Panel, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))) {
        if (compact && phoneBar != null) FixedFont {
            Row(Modifier.fillMaxWidth().height(MINI_TOUCH).padding(start = 2.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onClose != null) MiniIconButton(Icons.Default.Close, "Close", onClick = onClose)
                leading?.invoke()
                Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(MINI_GAP), verticalAlignment = Alignment.CenterVertically,
                    content = phoneBar,
                )
                LocalPanelExpand.current?.let { (expanded, toggle) ->
                    MiniIconButton(if (expanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp, if (expanded) "छोटा करें" else "पूरा खोलें", onClick = toggle)
                }
                MiniIconButton(Icons.Default.Check, "Done", tint = DkColors.Yellow, onClick = onDone)
            }
        } else Row(Modifier.fillMaxWidth().padding(horizontal = if (compact) 4.dp else 8.dp, vertical = if (compact) 0.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onClose != null) IconButton(onClick = onClose, modifier = btn) { Icon(Icons.Default.Close, "Close", tint = DkColors.Text) }
            leading?.invoke()
            Text(
                title, color = DkColors.Text, fontWeight = FontWeight.SemiBold, fontSize = if (compact) 14.sp else 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 6.dp),
            )
            actions?.invoke(this)
            LocalPanelExpand.current?.let { (expanded, toggle) ->
                IconButton(onClick = toggle, modifier = btn) {
                    Icon(if (expanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp, if (expanded) "छोटा करें" else "पूरा खोलें", tint = DkColors.Text)
                }
            }
            IconButton(onClick = onDone, modifier = btn) { Icon(Icons.Default.Check, "Done", tint = DkColors.Yellow) }
        }
        // The panel area has a bounded height (it replaces the timeline), extra content scrolls.
        Column(
            Modifier.weight(1f).fillMaxWidth()
                .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = if (compact) 8.dp else 14.dp).padding(bottom = if (compact) 4.dp else 10.dp),
            content = content,
        )
    }
}

// ---------------------------------------------------------------- compact phone panel controls
/** Visible height of a compact phone control. */
val MINI_H = 32.dp
/** Touch height of a compact control (the visible pill is centred inside). */
val MINI_TOUCH = 40.dp
val MINI_GAP = 5.dp

/** Text inside never grows with the phone's font size setting (controls keep their size, no 2-line labels). */
@Composable
fun FixedFont(content: @Composable () -> Unit) {
    val d = androidx.compose.ui.platform.LocalDensity.current
    if (d.fontScale == 1f) { content(); return }
    CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, 1f), content = content)
}

@Composable
fun MiniIconButton(icon: ImageVector, desc: String, tint: Color = DkColors.Text, onClick: () -> Unit) {
    Box(Modifier.size(MINI_TOUCH).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = tint, modifier = Modifier.size(20.dp))
    }
}

/** Second phone row: small category pills, scrolls sideways. */
@Composable
fun MiniChipRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    FixedFont {
        Row(
            modifier.fillMaxWidth().height(MINI_TOUCH).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(MINI_GAP), verticalAlignment = Alignment.CenterVertically, content = content,
        )
    }
}

/** Compact pill: 32 dp visible, 40 dp touch, 11.5 sp one-line label. */
@Composable
fun MiniChip(
    label: String, selected: Boolean, icon: ImageVector? = null, primary: Boolean = false,
    enabled: Boolean = true, onClick: () -> Unit,
) {
    val bg = when { primary -> DkColors.Yellow; selected -> DkColors.Text; else -> DkColors.Panel2 }
    val fg = when { !enabled -> DkColors.TextDim; primary || selected -> Color.Black; else -> DkColors.Text }
    Box(Modifier.height(MINI_TOUCH).clip(RoundedCornerShape(16.dp)).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Row(
            Modifier.height(MINI_H).clip(RoundedCornerShape(16.dp)).background(bg).padding(horizontal = if (icon != null) 9.dp else 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, null, tint = if (primary || selected) Color.Black else DkColors.Yellow, modifier = Modifier.size(15.dp).padding(end = 2.dp))
            Text(label, color = fg, fontSize = 11.5.sp, fontWeight = if (selected || primary) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, softWrap = false)
        }
    }
}

/** Compact tab: label + yellow underline when selected. */
@Composable
fun MiniTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.height(MINI_TOUCH).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (selected) DkColors.Text else DkColors.TextDim, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1, softWrap = false)
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).width(18.dp).height(2.dp).background(if (selected) DkColors.Yellow else Color.Transparent))
    }
}

/** Compact on / off: small switch + label in one pill. */
@Composable
fun MiniSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Box(
        Modifier.height(MINI_TOUCH).clip(RoundedCornerShape(16.dp))
            .toggleable(value = checked, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.height(MINI_H).clip(RoundedCornerShape(16.dp)).background(DkColors.Panel2).padding(start = 7.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // the switch itself: 26 x 15 dp
            Box(Modifier.size(width = 26.dp, height = 15.dp).clip(RoundedCornerShape(8.dp)).background(if (checked) DkColors.Yellow else DkColors.Panel3)) {
                Box(Modifier.align(if (checked) Alignment.CenterEnd else Alignment.CenterStart).padding(2.dp).size(11.dp).clip(CircleShape).background(if (checked) Color.Black else DkColors.TextDim))
            }
            Text(label, color = DkColors.Text, fontSize = 11.5.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** Thin bottom action buttons on phones (34 dp visible, 40 dp touch). */
@Composable
fun MiniActionRow(secondary: String, secondaryEnabled: Boolean = true, onSecondary: () -> Unit, primary: String, onPrimary: () -> Unit) {
    FixedFont {
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).height(MINI_TOUCH).clickable(enabled = secondaryEnabled, onClick = onSecondary), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(10.dp)).background(DkColors.Panel2), contentAlignment = Alignment.Center) {
                    Text(secondary, color = if (secondaryEnabled) DkColors.Text else DkColors.TextDim, fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }
            Box(Modifier.weight(1f).height(MINI_TOUCH).clickable(onClick = onPrimary), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(10.dp)).background(DkColors.Yellow), contentAlignment = Alignment.Center) {
                    Text(primary, color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** Thin strength slider for a phone control row. */
@Composable
fun MiniSlider(value: Float, enabled: Boolean = true, width: androidx.compose.ui.unit.Dp = 110.dp, onChange: (Float) -> Unit, onEnd: () -> Unit) {
    Row(Modifier.height(MINI_TOUCH), verticalAlignment = Alignment.CenterVertically) {
        Slider(
            value = value.coerceIn(0f, 1f), onValueChange = onChange, onValueChangeFinished = onEnd, enabled = enabled,
            modifier = Modifier.width(width).height(MINI_TOUCH),
            colors = SliderDefaults.colors(thumbColor = DkColors.Text, activeTrackColor = DkColors.Yellow, inactiveTrackColor = DkColors.Panel3,
                disabledThumbColor = DkColors.Panel3, disabledActiveTrackColor = DkColors.Panel3, disabledInactiveTrackColor = DkColors.Panel2),
        )
        Text("${(value * 100).toInt()}", color = if (enabled) DkColors.TextDim else DkColors.Panel3, fontSize = 11.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 3.dp))
    }
}

/** Labelled slider. [onChange] is live, [onEnd] commits one undo step. */
@Composable
fun DkSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float> = -100f..100f,
    format: (Float) -> String = { it.toInt().toString() },
    track: Brush? = null,
    onChange: (Float) -> Unit,
    onEnd: () -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = DkColors.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(format(value), color = DkColors.TextDim, fontSize = 12.sp)
        }
        Box(contentAlignment = Alignment.Center) {
            if (track != null) Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(track))
            Slider(
                value = value.coerceIn(range.start, range.endInclusive),
                onValueChange = onChange,
                onValueChangeFinished = onEnd,
                valueRange = range,
                modifier = Modifier.height(32.dp),
                colors = SliderDefaults.colors(
                    thumbColor = DkColors.Text,
                    activeTrackColor = if (track != null) Color.Transparent else DkColors.Yellow,
                    inactiveTrackColor = if (track != null) Color.Transparent else DkColors.Panel3,
                ),
            )
        }
    }
}

@Composable
fun Chip(label: String, selected: Boolean, compact: Boolean = false, onClick: () -> Unit) {
    // compact = category pills on phones (tight, so more of the grid below stays visible)
    Box(
        Modifier
            .padding(end = if (compact) 6.dp else 8.dp, bottom = if (compact) 4.dp else 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) DkColors.Text else DkColors.Panel2)
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 10.dp else 14.dp, vertical = if (compact) 4.dp else 7.dp),
    ) { Text(label, color = if (selected) Color.Black else DkColors.Text, fontSize = if (compact) 12.sp else 13.sp, maxLines = 1) }
}

@Composable
fun ChipRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), content = content)
}

@Composable
fun ColorDot(color: Color, selected: Boolean, size: Int = 30, onClick: () -> Unit) {
    Box(
        Modifier.padding(4.dp).size(size.dp).clip(CircleShape).background(color)
            .border(if (selected) 2.5.dp else 1.dp, if (selected) DkColors.Yellow else Color(0x55FFFFFF), CircleShape)
            .clickable(onClick = onClick),
    )
}

@Composable
fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = DkColors.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedTrackColor = DkColors.Yellow, checkedThumbColor = Color.Black))
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().height(46.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = DkColors.Text, contentColor = Color.Black),
    ) { Text(text, fontWeight = FontWeight.SemiBold) }
}

val PALETTE = listOf(
    0xFFFFFFFF, 0xFF000000, 0xFFFFD60A, 0xFFFF453A, 0xFFFF9F0A, 0xFF30D158, 0xFF64D2FF, 0xFF0A84FF,
    0xFFBF5AF2, 0xFFFF375F, 0xFFAC8E68, 0xFF8E8E93, 0xFF00C7BE, 0xFFFFC0CB, 0xFF5E5CE6, 0xFF2C2C2E,
).map { it.toInt() }

fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(s / 60, s % 60)
}

fun formatSec(ms: Long): String = "%.1fs".format(ms / 1000f)
