package com.dk.videoeditor.engine.render

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.dk.videoeditor.R

data class DkFont(val id: String, val name: String, val categories: Set<String>, val resId: Int)

/** Bundled open-licence fonts (OFL / Apache 2.0), fully offline. */
object FontLibrary {
    val categories = listOf("All", "Cinematic", "Hindi", "Simple", "Bold", "Tech", "Elegant", "Retro", "Playful", "Handwritten", "Seasonal")

    val fonts = listOf(
        DkFont("poppins", "Poppins", setOf("Simple"), R.font.poppins),
        DkFont("hind", "Hind (हिंदी)", setOf("Simple", "Hindi"), R.font.hind),
        // cinematic / title fonts
        DkFont("cinzel", "Cinzel", setOf("Cinematic", "Elegant"), R.font.cinzel),
        DkFont("cinzeldeco", "Cinzel Decorative", setOf("Cinematic", "Elegant"), R.font.cinzel_decorative),
        DkFont("bodoni", "Bodoni Moda", setOf("Cinematic", "Elegant"), R.font.bodoni),
        DkFont("playfair", "Playfair Display", setOf("Cinematic", "Elegant"), R.font.playfair),
        DkFont("marcellus", "Marcellus", setOf("Cinematic", "Elegant"), R.font.marcellus),
        DkFont("oswald", "Oswald", setOf("Cinematic", "Bold"), R.font.oswald),
        DkFont("teko", "Teko (हिंदी)", setOf("Cinematic", "Bold", "Hindi"), R.font.teko),
        DkFont("staatliches", "Staatliches", setOf("Cinematic", "Bold"), R.font.staatliches),
        DkFont("blackops", "Black Ops One", setOf("Cinematic", "Bold"), R.font.black_ops),
        DkFont("russo", "Russo One", setOf("Cinematic", "Bold", "Tech"), R.font.russo_one),
        DkFont("unifraktur", "Unifraktur", setOf("Cinematic", "Seasonal"), R.font.unifraktur),
        DkFont("specialelite", "Special Elite", setOf("Cinematic", "Retro"), R.font.special_elite),
        DkFont("orbitron", "Orbitron", setOf("Cinematic", "Tech"), R.font.orbitron),
        DkFont("audiowide", "Audiowide", setOf("Tech", "Retro"), R.font.audiowide),
        DkFont("michroma", "Michroma", setOf("Cinematic", "Tech"), R.font.michroma),
        DkFont("rajdhani", "Rajdhani (हिंदी)", setOf("Tech", "Hindi"), R.font.rajdhani),
        DkFont("glitch", "Rubik Glitch", setOf("Tech", "Playful"), R.font.rubik_glitch),
        DkFont("montserrat", "Montserrat", setOf("Simple", "Bold"), R.font.montserrat),
        DkFont("bangers", "Bangers", setOf("Playful", "Bold"), R.font.bangers),
        DkFont("greatvibes", "Great Vibes", setOf("Elegant", "Handwritten"), R.font.great_vibes),
        DkFont("sacramento", "Sacramento", setOf("Elegant", "Handwritten"), R.font.sacramento),
        DkFont("dancing", "Dancing Script", setOf("Handwritten"), R.font.dancing_script),
        DkFont("yatra", "Yatra One (हिंदी)", setOf("Hindi", "Cinematic"), R.font.yatra_one),
        DkFont("rozha", "Rozha One (हिंदी)", setOf("Hindi", "Elegant"), R.font.rozha_one),
        DkFont("eczar", "Eczar (हिंदी)", setOf("Hindi", "Elegant"), R.font.eczar),
        DkFont("baloo", "Baloo 2 (हिंदी)", setOf("Hindi", "Playful"), R.font.baloo),
        DkFont("righteous", "Righteous", setOf("Simple", "Retro"), R.font.righteous),
        DkFont("anton", "Anton", setOf("Bold"), R.font.anton),
        DkFont("bebas", "Bebas Neue", setOf("Bold", "Simple"), R.font.bebas_neue),
        DkFont("abril", "Abril Fatface", setOf("Bold", "Retro"), R.font.abril_fatface),
        DkFont("monoton", "Monoton", setOf("Retro"), R.font.monoton),
        DkFont("pressstart", "Press Start", setOf("Retro", "Playful"), R.font.press_start),
        DkFont("bungee", "Bungee", setOf("Playful", "Bold"), R.font.bungee),
        DkFont("luckiest", "Luckiest Guy", setOf("Playful"), R.font.luckiest_guy),
        DkFont("lobster", "Lobster", setOf("Retro", "Handwritten"), R.font.lobster),
        DkFont("pacifico", "Pacifico", setOf("Handwritten"), R.font.pacifico),
        DkFont("caveat", "Caveat", setOf("Handwritten"), R.font.caveat),
        DkFont("kalam", "Kalam (हिंदी)", setOf("Handwritten", "Hindi"), R.font.kalam),
        DkFont("marker", "Permanent Marker", setOf("Handwritten", "Playful"), R.font.permanent_marker),
        DkFont("christmas", "Mountains of Christmas", setOf("Seasonal"), R.font.mountains_christmas),
        DkFont("creepster", "Creepster", setOf("Seasonal"), R.font.creepster),
        DkFont("berkshire", "Berkshire Swash", setOf("Seasonal", "Handwritten"), R.font.berkshire),
    )

    private val cache = HashMap<String, Typeface>()

    fun typeface(context: Context, id: String): Typeface {
        cache[id]?.let { return it }
        val f = fonts.firstOrNull { it.id == id } ?: fonts.first()
        val tf = try { ResourcesCompat.getFont(context, f.resId) } catch (_: Exception) { null } ?: Typeface.DEFAULT
        cache[id] = tf
        return tf
    }

    fun inCategory(cat: String) = if (cat == "All") fonts else fonts.filter { cat in it.categories }
}
