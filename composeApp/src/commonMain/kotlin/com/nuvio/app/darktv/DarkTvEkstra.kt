package com.nuvio.app.darktv

import com.nuvio.app.darktv.drama.DarkTvDrama
import com.nuvio.app.darktv.muzik.DarkTvMuzik
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionFolder

/** Ana sayfadaki "Ekstra" satırı: panelden açık olan ek alanların kutuları. */
internal object DarkTvEkstra {
    const val KOLEKSIYON = "${DarkTvPanel.ON_EK}ekstra"
    const val DRAMA = "${DarkTvPanel.ON_EK}ekstra-drama"
    const val MUZIK = "${DarkTvPanel.ON_EK}ekstra-muzik"

    private val yuzler = mapOf(
        DRAMA to DarkTvPlatform(renk = 0xFFE0408FL, logo = null, yazi = "DRAMA"),
        MUZIK to DarkTvPlatform(renk = 0xFF9B4DFFL, logo = null, yazi = "MÜZİK"),
    )

    fun yuz(kutu: String): DarkTvPlatform? = yuzler[kutu]

    fun satir(dramaAcik: Boolean, muzikAcik: Boolean, sira: List<String> = emptyList()): Collection? {
        val kutular = buildList {
            if (muzikAcik && DarkTvMuzik.motor != null) add(kutu(MUZIK, "Müzik ve Radyo"))
            if (dramaAcik && DarkTvDrama.motor != null) add(kutu(DRAMA, "Drama Dizileri"))
        }
        if (kutular.isEmpty()) return null
        val sirali = kutular.sortedBy { k ->
            val ad = if (k.id == MUZIK) "muzik" else "drama"
            sira.indexOf(ad).let { if (it < 0) sira.size else it }
        }
        return Collection(id = KOLEKSIYON, title = "Ekstra", showAllTab = false, folders = sirali)
    }

    private fun kutu(id: String, ad: String) = CollectionFolder(id = id, title = ad, tileShape = "landscape", hideTitle = true)
}
