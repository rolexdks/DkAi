package com.dk.videoeditor.thumb

import com.dk.videoeditor.model.TextBg
import com.dk.videoeditor.model.TextItem
import com.dk.videoeditor.model.TextStyle

/** Ready-made professional thumbnail layouts. The user's photo is kept and placed into the layout. */
data class ThumbTemplate(val name: String, val build: (photo: ThumbLayer?, ratio: Float) -> Pair<ThumbBackground, List<ThumbLayer>>)

object ThumbTemplates {

    fun text(
        s: String, x: Float, y: Float, font: String, size: Float, color: Int, scale: Float = 1f, rot: Float = 0f,
        stroke: Float = 0f, strokeColor: Int = 0xFF000000.toInt(), bg: TextBg = TextBg.NONE, bgColor: Int = 0xCC000000.toInt(),
        grad: Int = 0, caps: Boolean = false, spacing: Float = 0f,
    ) = ThumbLayer(
        type = LayerType.TEXT, name = s.take(18), x = x, y = y, w = scale, rotation = rot,
        text = TextItem(
            text = s, startMs = 0,
            style = TextStyle(fontId = font, sizeSp = size, color = color, strokeWidth = stroke, strokeColor = strokeColor, bg = bg, bgColor = bgColor, gradientColor = grad, caps = caps, letterSpacing = spacing),
        ),
    )

    fun shape(k: ShapeKind, x: Float, y: Float, w: Float, fill: Int, label: String = "", rot: Float = 0f, aspect: Float = ThumbShapes.defaultAspect(k), stroke: Float = 0f, strokeColor: Int = 0xFF000000.toInt(), fill2: Int = 0) =
        ThumbLayer(type = LayerType.SHAPE, name = k.label, shape = k, x = x, y = y, w = w, aspect = aspect, rotation = rot, fill = fill, fill2 = fill2, label = label, strokeW = stroke, stroke = strokeColor)

    private fun place(ratio: Float, p: ThumbLayer?, x: Float, y: Float, h: Float, cut: Boolean = true, art: ArtStyle? = null, outline: Outline = Outline(width = 0.025f, glow = 0.4f), maxW: Float = 0.52f): ThumbLayer? = p?.let {
        // keep the photo's aspect; size it by height (people fill the frame like pro thumbnails) but never cover the title side
        val w = (h / (it.aspect * ratio)).coerceAtMost(maxW)
        val nx = if (x > 0.5f) x.coerceAtLeast(1f - w / 2 - 0.02f) else if (x < 0.5f) x.coerceAtMost(w / 2 + 0.02f) else x
        it.copy(x = nx, y = y, w = w, removeBg = cut || it.removeBg, art = art ?: it.art, outline = if (cut) outline else it.outline)
    }

    val all: List<ThumbTemplate> = listOf(
        ThumbTemplate("Gaming") { ph, r ->
            ThumbBackground(0xFF2A0845.toInt(), 0xFF6441A5.toInt(), radial = true, pattern = "rays", patternColor = 0x22FFFFFF) to listOfNotNull(
                place(r, ph, 0.72f, 0.56f, 1.0f, outline = Outline(width = 0.03f, glow = 0.7f, glowColor = 0xFFB86BFF.toInt())),
                text("EPIC WIN!", 0.32f, 0.3f, "bangers", 62f, 0xFFFFD60A.toInt(), rot = -6f, stroke = 0.09f, bg = TextBg.EXTRUDE, bgColor = 0xFF000000.toInt()),
                text("1 vs 100", 0.3f, 0.58f, "russo", 30f, 0xFFFFFFFF.toInt(), bg = TextBg.BOX, bgColor = 0xFFE50914.toInt()),
                shape(ShapeKind.CURVED_ARROW, 0.5f, 0.78f, 0.16f, 0xFFFF3B30.toInt(), stroke = 0.03f, rot = 10f),
            )
        },
        ThumbTemplate("Vlog") { ph, r ->
            ThumbBackground(0xFFFF9A3C.toInt(), 0xFFFF3C78.toInt(), angle = 30f) to listOfNotNull(
                place(r, ph, 0.28f, 0.56f, 1.0f),
                text("MY DAY", 0.68f, 0.34f, "pacifico", 52f, 0xFFFFFFFF.toInt(), bg = TextBg.SHADOW),
                text("IN GOA", 0.68f, 0.6f, "bebas", 40f, 0xFF000000.toInt(), bg = TextBg.ROUNDED, bgColor = 0xFFFFD60A.toInt(), spacing = 0.1f),
                shape(ShapeKind.HEART, 0.88f, 0.15f, 0.08f, 0xFFFFFFFF.toInt(), rot = 12f),
            )
        },
        ThumbTemplate("Tech review") { ph, r ->
            ThumbBackground(0xFF050B1F.toInt(), 0xFF0B2A5B.toInt(), angle = 120f, pattern = "grid", patternColor = 0x1A64D2FF) to listOfNotNull(
                place(r, ph, 0.74f, 0.55f, 0.95f, outline = Outline(width = 0.02f, glow = 0.6f, glowColor = 0xFF00E5FF.toInt())),
                text("TOP 5", 0.3f, 0.3f, "russo", 70f, 0xFFFFD60A.toInt(), stroke = 0.05f),
                text("PHONES 2026", 0.3f, 0.56f, "oswald", 34f, 0xFFFFFFFF.toInt(), spacing = 0.08f),
                shape(ShapeKind.BADGE, 0.12f, 0.8f, 0.14f, 0xFFE50914.toInt(), label = "NEW"),
            )
        },
        ThumbTemplate("हिंदी न्यूज़") { ph, r ->
            ThumbBackground(0xFF8B0000.toInt(), 0xFF140000.toInt(), angle = 90f, pattern = "stripes", patternColor = 0x14FFFFFF) to listOfNotNull(
                place(r, ph, 0.75f, 0.52f, 0.9f, cut = false)?.copy(outline = Outline(width = 0.02f)),
                shape(ShapeKind.BANNER, 0.3f, 0.15f, 0.5f, 0xFFFFD60A.toInt(), label = "ब्रेकिंग न्यूज़"),
                text("बड़ी खबर!", 0.3f, 0.47f, "teko", 64f, 0xFFFFFFFF.toInt(), stroke = 0.06f, bg = TextBg.SHADOW),
                text("पूरी सच्चाई जानिए", 0.3f, 0.8f, "hind", 26f, 0xFF000000.toInt(), bg = TextBg.BOX, bgColor = 0xFFFFFFFF.toInt()),
            )
        },
        ThumbTemplate("Reaction") { ph, r ->
            ThumbBackground(0xFFFFD60A.toInt(), 0xFFFF9F0A.toInt(), radial = true, pattern = "halftone", patternColor = 0x22000000) to listOfNotNull(
                place(r, ph, 0.3f, 0.56f, 1.0f, outline = Outline(width = 0.035f, shadow = 0.6f)),
                text("OMG!?", 0.7f, 0.32f, "bangers", 74f, 0xFFFFFFFF.toInt(), rot = 6f, stroke = 0.1f, bg = TextBg.EXTRUDE, bgColor = 0xFFE50914.toInt()),
                shape(ShapeKind.RING, 0.72f, 0.7f, 0.2f, 0xFFFF3B30.toInt()),
                shape(ShapeKind.ARROW, 0.52f, 0.72f, 0.14f, 0xFFFF3B30.toInt(), rot = 160f),
            )
        },
        ThumbTemplate("Tutorial") { ph, r ->
            ThumbBackground(0xFFFFFFFF.toInt(), 0xFFDCEBFF.toInt(), angle = 90f, pattern = "dots", patternColor = 0x220A84FF) to listOfNotNull(
                place(r, ph, 0.76f, 0.56f, 0.95f, outline = Outline(width = 0.025f, color = 0xFF0A84FF.toInt())),
                text("HOW TO", 0.32f, 0.27f, "anton", 60f, 0xFF111111.toInt()),
                text("EDIT LIKE A PRO", 0.32f, 0.52f, "montserrat", 26f, 0xFFFFFFFF.toInt(), bg = TextBg.ROUNDED, bgColor = 0xFF0A84FF.toInt()),
                shape(ShapeKind.BADGE, 0.1f, 0.8f, 0.12f, 0xFFFFD60A.toInt(), label = "1"),
            )
        },
        ThumbTemplate("मोटिवेशन") { ph, r ->
            ThumbBackground(0xFF000000.toInt(), 0xFF1C1C1E.toInt(), radial = true, pattern = "vignette") to listOfNotNull(
                shape(ShapeKind.SPOTLIGHT, 0.7f, 0.5f, 0.7f, 0x66FFD60A, aspect = 1f),
                place(r, ph, 0.72f, 0.56f, 1.0f, art = ArtStyle.DRAMATIC, outline = Outline(glow = 0.5f, glowColor = 0xFFFFB300.toInt())),
                text("सफलता का राज़", 0.32f, 0.38f, "yatra", 46f, 0xFFFFE08A.toInt(), grad = 0xFFE8862A.toInt(), bg = TextBg.SHADOW),
                text("जो कोई नहीं बताता", 0.32f, 0.62f, "kalam", 26f, 0xFFFFFFFF.toInt()),
            )
        },
        ThumbTemplate("Cooking") { ph, r ->
            ThumbBackground(0xFF0F5132.toInt(), 0xFF2E8B57.toInt(), angle = 60f) to listOfNotNull(
                place(r, ph, 0.7f, 0.55f, 0.95f),
                text("5 MIN", 0.28f, 0.3f, "baloo", 64f, 0xFFFFD60A.toInt(), stroke = 0.06f),
                text("RECIPE", 0.28f, 0.56f, "bebas", 44f, 0xFFFFFFFF.toInt(), spacing = 0.15f),
                shape(ShapeKind.FIRE, 0.1f, 0.8f, 0.08f, 0xFFFF6A00.toInt(), fill2 = 0xFFFFD60A.toInt()),
            )
        },
        ThumbTemplate("Cartoon look") { ph, r ->
            ThumbBackground(0xFF64D2FF.toInt(), 0xFF0A84FF.toInt(), radial = true, pattern = "rays", patternColor = 0x33FFFFFF) to listOfNotNull(
                place(r, ph, 0.5f, 0.6f, 0.95f, maxW = 0.8f, art = ArtStyle.CARTOON_3D, outline = Outline(width = 0.035f, shadow = 0.5f)),
                text("CARTOON ME", 0.5f, 0.16f, "luckiest", 50f, 0xFFFFFFFF.toInt(), stroke = 0.08f, bg = TextBg.EXTRUDE, bgColor = 0xFF003A8C.toInt()),
            )
        },
        ThumbTemplate("Podcast") { ph, r ->
            ThumbBackground(0xFF141416.toInt(), 0xFF000000.toInt(), angle = 90f) to listOfNotNull(
                place(r, ph, 0.28f, 0.55f, 0.95f, outline = Outline(width = 0.015f, color = 0xFFFFD60A.toInt())),
                shape(ShapeKind.GRADIENT_BAR, 0.5f, 0.88f, 1f, 0xEE000000.toInt(), aspect = 0.25f),
                text("EP. 12", 0.72f, 0.26f, "bebas", 34f, 0xFF000000.toInt(), bg = TextBg.BOX, bgColor = 0xFFFFD60A.toInt(), spacing = 0.1f),
                text("The Real Story", 0.72f, 0.5f, "playfair", 40f, 0xFFFFFFFF.toInt()),
            )
        },
    )
}
