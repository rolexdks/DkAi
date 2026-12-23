package com.dk.videoeditor.engine.render

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.dk.videoeditor.R

data class DkFont(val id: String, val name: String, val categories: Set<String>, val resId: Int)

/** Bundled open-licence fonts (OFL / Apache 2.0), fully offline. */
object FontLibrary {
    val categories = listOf("All", "Seasonal", "Simple", "Bold", "Retro", "Playful", "Handwritten")

    val fonts = listOf(
        DkFont("poppins", "Poppins", setOf("Simple"), R.font.poppins),
        DkFont("hind", "Hind (हिंदी)", setOf("Simple"), R.font.hind),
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
        DkFont("kalam", "Kalam (हिंदी)", setOf("Handwritten"), R.font.kalam),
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
