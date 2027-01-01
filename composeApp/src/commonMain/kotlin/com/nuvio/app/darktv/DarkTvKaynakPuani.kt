package com.nuvio.app.darktv

import com.nuvio.app.features.collection.CollectionStorage
import com.nuvio.app.features.plugins.PluginRuntimeResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Her plugin kaynağının geçmişini tutar: ne sıklıkla Türkçe dublaj/altyazı getirdi, ne kadar sürdü.
 * Yeni aramada sık dublaj getiren ve hızlı olanlar önce aranır; hiçbir kaynak atlanmaz.
 */
internal object DarkTvKaynakPuani {
    private const val ANAHTAR = "darktv_kaynak_puani"

    @Serializable
    internal data class Kayit(
        val dublaj: Double = 0.0,
        val altyazi: Double = 0.0,
        /** Üst üste boş ya da hatalı dönüş. */
        val bos: Int = 0,
        val ms: Long = 0,
        val sonMs: Long = 0,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val kayitlar by lazy {
        MutableStateFlow(
            CollectionStorage.loadDarkTv(ANAHTAR)
                ?.let { runCatching { json.decodeFromString<Map<String, Kayit>>(it) }.getOrNull() }
                .orEmpty(),
        )
    }

    private const val DIZI_ANAHTARI = "darktv_dizi_kaynagi"
    private val diziler by lazy {
        MutableStateFlow(
            CollectionStorage.loadDarkTv(DIZI_ANAHTARI)
                ?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }
                .orEmpty(),
        )
    }
    /** Bu oturumda gelen adreslerin hangi kaynaktan olduğu. */
    private val adresler = MutableStateFlow<Map<String, String>>(emptyMap())

    fun adres(url: String?, kaynak: String) {
        if (!url.isNullOrBlank()) adresler.update { (it + (url to kaynak)).entries.toList().takeLast(1500).associate { e -> e.key to e.value } }
    }

    /** Görüntü geldi: bu dizide bu kaynak çalıştı. */
    fun calisti(url: String?, dizi: String?) {
        val kaynak = url?.let { adresler.value[it] } ?: return
        if (dizi.isNullOrBlank() || diziler.value[dizi] == kaynak) return
        diziler.update { ((it - dizi) + (dizi to kaynak)).entries.toList().takeLast(200).associate { e -> e.key to e.value } }
        CollectionStorage.saveDarkTv(DIZI_ANAHTARI, json.encodeToString(diziler.value))
    }

    fun diziKaynagi(videoId: String, season: Int?, episode: Int?): String? =
        if (season == null || episode == null) null else diziler.value[videoId.removeSuffix(":$season:$episode")]

    fun ekle(kaynak: String, sonuclar: List<PluginRuntimeResult>, ms: Long) {
        val puanlar = sonuclar.map { sonuc ->
            val puan = DarkTvTurkce.metinPuani(listOfNotNull(sonuc.name, sonuc.title, sonuc.language).joinToString(" \n "))
            val turkceYazi = sonuc.subtitles.orEmpty().any { it.language.lowercase().startsWith("t") && it.language.lowercase().let { d -> d.startsWith("tr") || d.startsWith("tur") || d.startsWith("tür") } }
            if (puan == 0 && turkceYazi) 1 else puan
        }
        val dublajVar = if (DarkTvTurkce.DUBLAJ in puanlar) 1.0 else 0.0
        val altyaziVar = if (1 in puanlar) 1.0 else 0.0
        kayitlar.update { tumu ->
            val eski = tumu[kaynak]
            val yeni = Kayit(
                dublaj = eski?.let { it.dublaj * 0.7 + dublajVar * 0.3 } ?: dublajVar,
                altyazi = eski?.let { it.altyazi * 0.7 + altyaziVar * 0.3 } ?: altyaziVar,
                bos = if (sonuclar.isEmpty()) (eski?.bos ?: 0) + 1 else 0,
                ms = eski?.let { (it.ms * 7 + ms * 3) / 10 } ?: ms,
                sonMs = ms,
            )
            tumu + (kaynak to yeni)
        }
        CollectionStorage.saveDarkTv(ANAHTAR, json.encodeToString(kayitlar.value))
    }

    /** Küçük değer önce aranır: dublaj, altyazı, henüz bilinmeyen, diğerleri, sürekli boş dönenler. */
    fun sira(kaynak: String): Long {
        val k = kayitlar.value[kaynak]
        val kademe = when {
            k == null -> 2L
            k.bos >= 5 -> 4L
            k.dublaj >= 0.2 -> 0L
            k.altyazi >= 0.2 -> 1L
            else -> 3L
        }
        return kademe * 1_000_000L + (k?.ms ?: 0L).coerceAtMost(999_999L)
    }

    /** Son aramada kaç saniyede döndüğü, "3,2 sn" biçiminde. */
    fun sonSure(kaynak: String): String? = kayitlar.value[kaynak]?.let { "${it.sonMs / 1000},${it.sonMs % 1000 / 100} sn" }
}
