package com.nuvio.app.darktv.drama

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.nuvio.app.darktv.DarkTvPanel
import com.nuvio.app.darktv.kucukTr
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.plugins.PluginScraper
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Drama alanının Nuvio tarzı kaynağı: dizileri bir katalog eklentisinden (Stremio/Nuvio),
 * videoyu bir Nuvio JavaScript eklentisinden alır. İki adres de panelden girilir.
 */
internal class DramaNuvio {
    private class Liste(val tur: String, val id: String, val ad: String, val aranir: Boolean)
    private class Katalog(val adres: String, val ad: String, val listeler: List<Liste>)

    private val ayar get() = DarkTvPanel.gorunum.value.drama
    private val katalogAdresi get() = ayar.nuvioKatalog.trim()
    private val eklentiAdresi get() = ayar.nuvioEklenti.trim()

    /** İki adres de girilmeden kaynak açılmaz. */
    val ayarli: Boolean get() = katalogAdresi.startsWith("http") && eklentiAdresi.startsWith("http")

    private var katalog: Katalog? = null
    private var eklentiler: Pair<String, List<PluginScraper>>? = null
    private val sayfaBoyu = ConcurrentHashMap<String, Int>()
    private val gorulen = ConcurrentHashMap<String, DramaDizi>()

    private suspend fun json(adres: String) = JSONObject(httpGetText(adres))

    private fun parca(metin: String) = URLEncoder.encode(metin, "UTF-8").replace("+", "%20").replace("%3A", ":")

    private val taban get() = katalogAdresi.substringBefore('?').removeSuffix("/manifest.json")

    private suspend fun katalogAl(): Katalog {
        katalog?.takeIf { it.adres == katalogAdresi }?.let { return it }
        val bildirim = json(katalogAdresi)
        val dizi = bildirim.optJSONArray("catalogs")
        val listeler = (0 until (dizi?.length() ?: 0)).mapNotNull { i ->
            val oge = dizi!!.getJSONObject(i)
            val ekler = oge.optJSONArray("extra")
            val adlar = (0 until (ekler?.length() ?: 0)).map { ekler!!.getJSONObject(it) }
            // Zorunlu seçim isteyen listeler kendiliğinden açılamaz
            if (adlar.any { it.optBoolean("isRequired") }) {
                null
            } else {
                Liste(oge.getString("type"), oge.getString("id"), oge.optString("name"), adlar.any { it.optString("name") == "search" })
            }
        }
        require(listeler.isNotEmpty()) { "Katalogda liste yok" }
        return Katalog(katalogAdresi, bildirim.optString("name", "Nuvio"), listeler).also { katalog = it }
    }

    suspend fun kaynak(): DramaKaynak = DramaKaynak(NUVIO_KAYNAK, katalogAl().ad, false)

    private fun diziler(yanit: JSONObject, tur: String, dublajListesi: Boolean): List<DramaDizi> {
        val dizi = yanit.optJSONArray("metas") ?: return emptyList()
        return (0 until dizi.length()).mapNotNull { i ->
            val oge = dizi.getJSONObject(i)
            val id = oge.optString("id")
            val ad = oge.optString("name")
            if (id.isEmpty() || ad.isEmpty()) return@mapNotNull null
            val bulunan = DramaDizi(
                kaynakId = NUVIO_KAYNAK,
                url = "${oge.optString("type", tur)}/$id",
                ad = ad.replace(DUBLAJ_EKI, " ").trim().ifBlank { ad },
                afis = oge.optString("poster").ifEmpty { null },
                dublaj = dublajListesi || ad.contains("dublaj", ignoreCase = true),
            )
            gorulen[bulunan.url] = bulunan
            bulunan
        }
    }

    suspend fun kesfet(sayfa: Int): DramaSayfa {
        val bilgi = katalogAl()
        // Genel listenin yanında, varsa dublajlı liste de okunur
        val dublajli = bilgi.listeler.firstOrNull { it.ad.contains("dublaj", ignoreCase = true) }
        val genel = bilgi.listeler.firstOrNull { it !== dublajli }
        var devam = false
        val sonuc = listOfNotNull(dublajli, genel).flatMap { liste ->
            val anahtar = "${liste.tur}/${liste.id}"
            val atla = (sayfa - 1) * (sayfaBoyu[anahtar] ?: 0)
            if (sayfa > 1 && atla == 0) return@flatMap emptyList()
            val ek = if (atla > 0) "/skip=$atla" else ""
            val bulunan = try {
                diziler(json("$taban/catalog/${liste.tur}/${parca(liste.id)}$ek.json"), liste.tur, liste === dublajli)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (sayfa == 1) throw e
                emptyList()
            }
            if (sayfa == 1) sayfaBoyu[anahtar] = bulunan.size
            if (bulunan.isNotEmpty()) devam = true
            bulunan
        }
        return DramaSayfa(sonuc.distinctBy { it.url }, devam)
    }

    /** Katalog aramayı desteklemiyorsa yalnızca ekrana gelmiş diziler içinde aranır. */
    suspend fun ara(sorgu: String): List<DramaDizi> {
        val aranan = katalogAl().listeler.firstOrNull { it.aranir }
            ?: return gorulen.values.filter { sorgu.kucukTr() in it.ad.kucukTr() }
        return diziler(json("$taban/catalog/${aranan.tur}/${parca(aranan.id)}/search=${parca(sorgu)}.json"), aranan.tur, false)
    }

    suspend fun detay(dizi: DramaDizi): DramaDetay {
        val tur = dizi.url.substringBefore('/')
        val id = dizi.url.substringAfter('/')
        val meta = json("$taban/meta/$tur/${parca(id)}.json").getJSONObject("meta")
        val videolar = meta.optJSONArray("videos")
        val bolumler = (0 until (videolar?.length() ?: 0))
            .map { videolar!!.getJSONObject(it) }
            .sortedWith(compareBy({ it.optInt("season", 1) }, { it.optInt("episode", it.optInt("number")) }))
            .mapIndexed { sira, video ->
                val veri = JSONObject()
                    .put("id", video.optString("id", id))
                    .put("tur", "tv")
                    .put("sezon", video.optInt("season", 1))
                    .put("bolum", video.optInt("episode", video.optInt("number", sira + 1)))
                DramaBolum(sira + 1, veri.toString())
            }
        if (bolumler.isEmpty() && tur == "movie") {
            return DramaDetay(dizi, listOf(DramaBolum(1, JSONObject().put("id", id).put("tur", "movie").toString())))
        }
        return DramaDetay(dizi, bolumler)
    }

    private suspend fun eklentileriAl(): List<PluginScraper> {
        val adres = eklentiAdresi
        eklentiler?.takeIf { it.first == adres }?.let { return it.second }
        val dizi = json(adres).getJSONArray("scrapers")
        val liste = (0 until dizi.length()).map { dizi.getJSONObject(it) }
            .filter { it.optBoolean("enabled", true) }
            .map { oge ->
                val dosya = URI(adres).resolve(oge.getString("filename")).toString()
                val turler = oge.optJSONArray("supportedTypes")
                PluginScraper(
                    id = "drama-${oge.getString("id")}",
                    repositoryUrl = adres,
                    name = oge.optString("name", "Nuvio"),
                    description = "",
                    version = oge.optString("version"),
                    filename = dosya,
                    supportedTypes = (0 until (turler?.length() ?: 0)).map { turler!!.getString(it) },
                    enabled = true,
                    manifestEnabled = true,
                    code = httpGetText(dosya),
                )
            }
        require(liste.isNotEmpty()) { "Eklentide sağlayıcı yok" }
        eklentiler = adres to liste
        return liste
    }

    suspend fun baglantilar(bolum: DramaBolum): DramaBaglantilari {
        val veri = JSONObject(bolum.veri)
        val tur = veri.getString("tur")
        val linkler = mutableListOf<ExtractorLink>()
        val altyazilar = mutableListOf<SubtitleFile>()
        withTimeoutOrNull(45_000) {
            for (eklenti in eklentileriAl()) {
                val sonuclar = PluginRepository.executeScraper(
                    scraper = eklenti,
                    tmdbId = veri.getString("id"),
                    mediaType = tur,
                    season = if (tur == "tv") veri.optInt("sezon", 1) else null,
                    episode = if (tur == "tv") veri.optInt("bolum", 1) else null,
                ).getOrNull().orEmpty()
                for (sonuc in sonuclar) {
                    if (!sonuc.url.startsWith("http")) continue
                    val basliklar = sonuc.headers.orEmpty()
                    val hls = sonuc.type.equals("hls", ignoreCase = true) || ".m3u8" in sonuc.url
                    linkler += newExtractorLink(
                        eklenti.name,
                        sonuc.title,
                        sonuc.url,
                        if (hls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO,
                    ) {
                        headers = basliklar
                        referer = basliklar["Referer"].orEmpty()
                    }
                    sonuc.subtitles.orEmpty().forEach { alt ->
                        altyazilar += newSubtitleFile(alt.language, alt.url) {
                            headers = alt.headers ?: basliklar
                        }
                    }
                }
                if (linkler.isNotEmpty()) break
            }
        }
        check(linkler.isNotEmpty()) { "Bu bölüm kaynakta açılmadı." }
        return DramaBaglantilari(linkler, altyazilar) { null }
    }

    companion object {
        const val NUVIO_KAYNAK = "darktv-nuvio"
        private val DUBLAJ_EKI = Regex("[(\\[]\\s*(?:türkçe |tr )?dublaj(?:lı)?\\s*[)\\]]", RegexOption.IGNORE_CASE)
    }
}
