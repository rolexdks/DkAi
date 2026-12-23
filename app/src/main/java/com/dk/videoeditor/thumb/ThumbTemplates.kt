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
        shadow: Float = 0f, depth: Float = 0f, depthColor: Int = 0, depthAngle: Float = 45f, outline2: Float = 0f, outline2Color: Int = 0xFFFFFFFF.toInt(),
    ) = ThumbLayer(
        type = LayerType.TEXT, name = s.take(18), x = x, y = y, w = scale, rotation = rot,
        text = TextItem(
            text = s, startMs = 0,
            style = TextStyle(fontId = font, sizeSp = size, color = color, strokeWidth = stroke, strokeColor = strokeColor, bg = bg, bgColor = bgColor, gradientColor = grad, caps = caps, letterSpacing = spacing,
                shadowAlpha = shadow, shadowBlur = 0.3f, shadowDistance = 0.1f, depth3d = depth, depthColor = depthColor, depthAngle = depthAngle,
                outline2Width = outline2, outline2Color = outline2Color),
        ),
    )

    fun shape(k: ShapeKind, x: Float, y: Float, w: Float, fill: Int, label: String = "", rot: Float = 0f, aspect: Float = ThumbShapes.defaultAspect(k), stroke: Float = 0f, strokeColor: Int = 0xFF000000.toInt(), fill2: Int = 0) =
        ThumbLayer(type = LayerType.SHAPE, name = k.label, shape = k, x = x, y = y, w = w, aspect = aspect, rotation = rot, fill = fill, fill2 = fill2, label = label, strokeW = stroke, stroke = strokeColor)

    private fun place(ratio: Float, p: ThumbLayer?, x: Float, y: Float, h: Float, cut: Boolean = true, art: ArtStyle? = null, outline: Outline = Outline(width = 0.025f, glow = 0.4f), maxW: Float = 0.52f, look: String? = null): ThumbLayer? = p?.let {
        // keep the photo's aspect; size it by height (people fill the frame like pro thumbnails) but never cover the title side
        val w = (h / (it.aspect * ratio)).coerceAtMost(maxW)
        val nx = if (x > 0.5f) x.coerceAtLeast(1f - w / 2 - 0.02f) else if (x < 0.5f) x.coerceAtMost(w / 2 + 0.02f) else x
        it.copy(x = nx, y = y, w = w, removeBg = cut || it.removeBg, art = art ?: it.art, outline = if (cut) outline else it.outline,
            grade = look?.let { id -> com.dk.videoeditor.engine.opengl.FilterPresets.byId(id).grade } ?: it.grade)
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
        ThumbTemplate("Challenge") { ph, r ->
            ThumbBackground(0xFFE50914.toInt(), 0xFF5A0000.toInt(), radial = true, pattern = "rays", patternColor = 0x22FFFFFF) to listOfNotNull(
                place(r, ph, 0.7f, 0.56f, 1.0f, outline = Outline(width = 0.035f, color = 0xFFFFFFFF.toInt(), shadow = 0.6f), look = "crisp"),
                text("24 HOURS", 0.3f, 0.3f, "titanone", 38f, 0xFFFFD60A.toInt(), rot = -4f, stroke = 0.04f, depth = 0.45f, depthColor = 0xFF7A3B00.toInt(), shadow = 0.7f),
                text("CHALLENGE", 0.3f, 0.56f, "archivoblack", 26f, 0xFFFFFFFF.toInt(), stroke = 0.06f, shadow = 0.8f),
                shape(ShapeKind.BURST, 0.12f, 0.82f, 0.16f, 0xFFFFD60A.toInt(), label = "WOW"),
            )
        },
        ThumbTemplate("Versus") { ph, r ->
            ThumbBackground(0xFF0A84FF.toInt(), 0xFFE50914.toInt(), angle = 0f, pattern = "stripes", patternColor = 0x14FFFFFF) to listOfNotNull(
                place(r, ph, 0.25f, 0.56f, 1.0f, outline = Outline(width = 0.03f, glow = 0.5f, glowColor = 0xFF64D2FF.toInt())),
                shape(ShapeKind.BOLT, 0.5f, 0.5f, 0.16f, 0xFFFFD60A.toInt(), stroke = 0.03f),
                text("VS", 0.5f, 0.5f, "bungee", 78f, 0xFFFFFFFF.toInt(), stroke = 0.06f, depth = 0.5f, depthColor = 0xFF000000.toInt(), shadow = 0.9f),
                text("WHO WINS?", 0.75f, 0.84f, "kanit", 30f, 0xFFFFFFFF.toInt(), bg = TextBg.PILL, bgColor = 0xFF000000.toInt()),
            )
        },
        ThumbTemplate("Mystery") { ph, r ->
            ThumbBackground(0xFF000000.toInt(), 0xFF1B2A1B.toInt(), radial = true, pattern = "vignette") to listOfNotNull(
                place(r, ph, 0.7f, 0.56f, 1.0f, outline = Outline(glow = 0.4f, glowColor = 0xFF39FF14.toInt()), look = "moody"),
                text("THE TRUTH", 0.3f, 0.32f, "oswald", 40f, 0xFFFFFFFF.toInt(), shadow = 1f, spacing = 0.06f),
                text("NOBODY TELLS", 0.3f, 0.56f, "bebas", 32f, 0xFF000000.toInt(), bg = TextBg.HIGHLIGHT, bgColor = 0xFF39FF14.toInt()),
                shape(ShapeKind.QUESTION, 0.12f, 0.82f, 0.12f, 0xFF39FF14.toInt()),
            )
        },
        ThumbTemplate("Before / After") { ph, r ->
            ThumbBackground(0xFF1C1C1E.toInt(), 0xFF000000.toInt(), angle = 90f) to listOfNotNull(
                place(r, ph, 0.72f, 0.56f, 1.0f, cut = false, look = "vivid")?.copy(outline = Outline(width = 0.02f, color = 0xFFFFFFFF.toInt())),
                text("BEFORE", 0.24f, 0.25f, "anton", 38f, 0xFFFFFFFF.toInt(), bg = TextBg.BOX, bgColor = 0xFF3A3A3C.toInt()),
                shape(ShapeKind.ARROW, 0.24f, 0.5f, 0.18f, 0xFFFFD60A.toInt(), rot = 90f),
                text("AFTER", 0.24f, 0.75f, "anton", 44f, 0xFF000000.toInt(), bg = TextBg.BOX, bgColor = 0xFFFFD60A.toInt()),
            )
        },
        ThumbTemplate("Travel") { ph, r ->
            ThumbBackground(0xFF00C6FF.toInt(), 0xFF0072FF.toInt(), angle = 70f) to listOfNotNull(
                place(r, ph, 0.3f, 0.56f, 1.0f, look = "fresh"),
                text("MANALI", 0.7f, 0.34f, "shrikhand", 42f, 0xFFFFFFFF.toInt(), depth = 0.3f, depthColor = 0xFF003A8C.toInt(), shadow = 0.6f),
                text("₹5000 TRIP", 0.7f, 0.62f, "barlowcond", 34f, 0xFF000000.toInt(), bg = TextBg.PILL, bgColor = 0xFFFFD60A.toInt()),
                shape(ShapeKind.STAR, 0.9f, 0.14f, 0.08f, 0xFFFFD60A.toInt(), rot = 15f),
            )
        },
        ThumbTemplate("Fitness") { ph, r ->
            ThumbBackground(0xFF111111.toInt(), 0xFF2B2B2B.toInt(), angle = 135f, pattern = "grid", patternColor = 0x14FFFFFF) to listOfNotNull(
                place(r, ph, 0.7f, 0.56f, 1.0f, art = ArtStyle.HDR, outline = Outline(width = 0.02f, glow = 0.5f, glowColor = 0xFFFF6A00.toInt())),
                text("30 DAYS", 0.3f, 0.3f, "kanit", 42f, 0xFFFF6A00.toInt(), stroke = 0.04f, strokeColor = 0xFFFFFFFF.toInt(), shadow = 0.7f),
                text("TRANSFORMATION", 0.3f, 0.54f, "fjalla", 21f, 0xFFFFFFFF.toInt(), spacing = 0.08f),
                shape(ShapeKind.FIRE, 0.12f, 0.8f, 0.09f, 0xFFFF6A00.toInt(), fill2 = 0xFFFFD60A.toInt()),
            )
        },
        ThumbTemplate("Movie review") { ph, r ->
            ThumbBackground(0xFF000000.toInt(), 0xFF2A1A00.toInt(), radial = true) to listOfNotNull(
                place(r, ph, 0.72f, 0.56f, 1.0f, look = "teal_orange", outline = Outline(glow = 0.3f, glowColor = 0xFFFFB300.toInt())),
                text("HIT", 0.28f, 0.3f, "cinzel", 60f, 0xFFFFFFFF.toInt(), bg = TextBg.GOLD, caps = true, spacing = 0.1f),
                text("OR FLOP?", 0.28f, 0.56f, "bebas", 40f, 0xFFFFFFFF.toInt(), shadow = 1f, spacing = 0.1f),
                shape(ShapeKind.STAR, 0.18f, 0.8f, 0.07f, 0xFFFFD60A.toInt()), shape(ShapeKind.STAR, 0.28f, 0.8f, 0.07f, 0xFFFFD60A.toInt()), shape(ShapeKind.STAR, 0.38f, 0.8f, 0.07f, 0x55FFD60A),
            )
        },
        ThumbTemplate("Unboxing") { ph, r ->
            ThumbBackground(0xFFFFFFFF.toInt(), 0xFFFFE0F0.toInt(), radial = true, pattern = "dots", patternColor = 0x22FF2D95) to listOfNotNull(
                place(r, ph, 0.7f, 0.56f, 1.0f, outline = Outline(width = 0.03f, shadow = 0.4f)),
                text("UNBOXING", 0.3f, 0.3f, "lilita", 38f, 0xFFFF2D95.toInt(), stroke = 0.04f, strokeColor = 0xFFFFFFFF.toInt(), outline2 = 0.04f, outline2Color = 0xFF5E0B3A.toInt()),
                text("iPhone 18", 0.3f, 0.56f, "montserrat", 30f, 0xFFFFFFFF.toInt(), bg = TextBg.PILL, bgColor = 0xFF111111.toInt()),
                shape(ShapeKind.BADGE, 0.12f, 0.82f, 0.13f, 0xFFE50914.toInt(), label = "NEW"),
            )
        },
        ThumbTemplate("Study / Exam") { ph, r ->
            ThumbBackground(0xFF0B3D2E.toInt(), 0xFF145A32.toInt(), angle = 90f, pattern = "grid", patternColor = 0x10FFFFFF) to listOfNotNull(
                place(r, ph, 0.74f, 0.56f, 0.95f, outline = Outline(width = 0.025f, color = 0xFFFFFFFF.toInt())),
                text("100% पास", 0.3f, 0.3f, "khand", 50f, 0xFFFFD60A.toInt(), stroke = 0.04f, depth = 0.35f, depthColor = 0xFF5A3A00.toInt()),
                text("बोर्ड परीक्षा 2026", 0.3f, 0.56f, "mukta", 28f, 0xFF000000.toInt(), bg = TextBg.HIGHLIGHT, bgColor = 0xFFFFFFFF.toInt()),
                shape(ShapeKind.CHECK, 0.12f, 0.82f, 0.1f, 0xFF34C759.toInt()),
            )
        },
        ThumbTemplate("भक्ति") { ph, r ->
            ThumbBackground(0xFFFF9933.toInt(), 0xFF8B2500.toInt(), radial = true, pattern = "rays", patternColor = 0x33FFF2B0) to listOfNotNull(
                shape(ShapeKind.SPOTLIGHT, 0.5f, 0.45f, 0.8f, 0x88FFF2B0.toInt(), aspect = 1f),
                place(r, ph, 0.5f, 0.6f, 0.95f, maxW = 0.6f, look = "golden", outline = Outline(glow = 0.7f, glowColor = 0xFFFFD700.toInt())),
                text("जय श्री राम", 0.5f, 0.14f, "rozha", 50f, 0xFFFFF2B0.toInt(), grad = 0xFFE8862A.toInt(), depth = 0.3f, depthColor = 0xFF5A1A00.toInt(), shadow = 0.7f),
            )
        },
        ThumbTemplate("शायरी") { ph, r ->
            ThumbBackground(0xFF2B0A3D.toInt(), 0xFF000000.toInt(), radial = true, pattern = "vignette") to listOfNotNull(
                place(r, ph, 0.72f, 0.56f, 1.0f, look = "pastel", outline = Outline(glow = 0.5f, glowColor = 0xFFFF4F9A.toInt())),
                text("दिल की बात", 0.32f, 0.36f, "amita", 38f, 0xFFFFE6F0.toInt(), bg = TextBg.GLOW, bgColor = 0xFFFF4F9A.toInt()),
                text("सुनो ज़रा…", 0.32f, 0.6f, "laila", 28f, 0xFFFFFFFF.toInt(), shadow = 0.8f),
                shape(ShapeKind.HEART, 0.12f, 0.82f, 0.08f, 0xFFFF4F9A.toInt()),
            )
        },
        ThumbTemplate("Comedy") { ph, r ->
            ThumbBackground(0xFF34C759.toInt(), 0xFF0A7A2F.toInt(), radial = true, pattern = "halftone", patternColor = 0x22000000) to listOfNotNull(
                place(r, ph, 0.3f, 0.56f, 1.0f, outline = Outline(width = 0.04f, color = 0xFFFFFFFF.toInt(), shadow = 0.5f)),
                shape(ShapeKind.BUBBLE, 0.7f, 0.36f, 0.5f, 0xFFFFFFFF.toInt(), stroke = 0.02f),
                text("हँसी नहीं रुकेगी!", 0.7f, 0.34f, "modak", 24f, 0xFF000000.toInt()),
                text("PART 3", 0.72f, 0.78f, "bangers", 40f, 0xFFFFD60A.toInt(), bg = TextBg.COMIC, bgColor = 0xFFFFFFFF.toInt()),
            )
        },
        ThumbTemplate("Finance") { ph, r ->
            ThumbBackground(0xFF00110A.toInt(), 0xFF003D1F.toInt(), angle = 120f, pattern = "grid", patternColor = 0x1434C759) to listOfNotNull(
                place(r, ph, 0.74f, 0.56f, 0.95f, outline = Outline(width = 0.02f, glow = 0.5f, glowColor = 0xFF34C759.toInt())),
                text("₹1 CRORE", 0.3f, 0.3f, "archivoblack", 32f, 0xFF34C759.toInt(), stroke = 0.03f, strokeColor = 0xFF000000.toInt(), depth = 0.3f, depthColor = 0xFF003D1F.toInt(), shadow = 0.6f),
                text("कैसे बनाएं?", 0.3f, 0.56f, "sarpanch", 32f, 0xFFFFFFFF.toInt(), shadow = 0.8f),
                shape(ShapeKind.ARROW, 0.14f, 0.82f, 0.14f, 0xFF34C759.toInt(), rot = -40f),
            )
        },
        ThumbTemplate("Music") { ph, r ->
            ThumbBackground(0xFF12002B.toInt(), 0xFFFF2D95.toInt(), angle = 45f) to listOfNotNull(
                place(r, ph, 0.7f, 0.56f, 1.0f, art = ArtStyle.NEON, outline = Outline(glow = 0.7f, glowColor = 0xFF00E5FF.toInt())),
                text("NEW SONG", 0.3f, 0.32f, "monoton", 28f, 0xFFFFFFFF.toInt(), bg = TextBg.NEON, bgColor = 0xFFFF2D95.toInt()),
                text("OUT NOW", 0.3f, 0.58f, "racing", 32f, 0xFFFFFFFF.toInt(), bg = TextBg.RETRO),
                shape(ShapeKind.PLAY, 0.12f, 0.82f, 0.1f, 0xFFFFFFFF.toInt()),
            )
        },
        ThumbTemplate("Minimal") { ph, r ->
            ThumbBackground(0xFFF2F2F7.toInt(), 0, angle = 90f) to listOfNotNull(
                place(r, ph, 0.72f, 0.56f, 1.0f, outline = Outline(shadow = 0.35f)),
                text("Less is", 0.3f, 0.36f, "playfair", 34f, 0xFF111111.toInt()),
                text("MORE", 0.3f, 0.58f, "bebas", 56f, 0xFF111111.toInt(), spacing = 0.3f),
            )
        },
        ThumbTemplate("Shorts cover") { ph, r ->
            ThumbBackground(0xFF000000.toInt(), 0xFF3A0CA3.toInt(), angle = 90f) to listOfNotNull(
                place(r, ph, 0.5f, 0.6f, 0.8f, maxW = 0.9f, look = "lively"),
                text("WAIT FOR IT", 0.5f, 0.16f, "kanit", 40f, 0xFFFFFFFF.toInt(), stroke = 0.05f, shadow = 0.9f),
            )
        },
        ThumbTemplate("Sale / Offer") { ph, r ->
            ThumbBackground(0xFFFFD60A.toInt(), 0xFFFF9500.toInt(), radial = true, pattern = "rays", patternColor = 0x33FFFFFF) to listOfNotNull(
                place(r, ph, 0.72f, 0.56f, 0.95f, outline = Outline(width = 0.03f, color = 0xFFFFFFFF.toInt(), shadow = 0.5f)),
                text("50% OFF", 0.3f, 0.32f, "bowlby", 36f, 0xFFE50914.toInt(), stroke = 0.03f, strokeColor = 0xFFFFFFFF.toInt(), depth = 0.5f, depthColor = 0xFF5A0000.toInt(), shadow = 0.5f),
                text("आज ही", 0.3f, 0.6f, "palanquindark", 34f, 0xFFFFFFFF.toInt(), bg = TextBg.PILL, bgColor = 0xFF000000.toInt()),
                shape(ShapeKind.TAG, 0.12f, 0.84f, 0.14f, 0xFFE50914.toInt(), label = "SALE"),
            )
        },
    )
}
