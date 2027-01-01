package com.nuvio.app.darktv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.LocalNuvioThemeTokens
import com.nuvio.app.features.home.MetaPreview
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Afişlerden okunan baskın renkler ve o an ortada duran afiş. */
internal object DarkTvSahneRenk {
    var secili by mutableStateOf<String?>(null)
    private val renkler = mutableStateMapOf<String, Color>()

    fun seciliRenk(): Color? = secili?.let { renkler[it] }

    /** Canlı renkli pikseller daha ağır sayılır, sonuç yazının okunacağı koyuluğa çekilir. */
    fun oku(adres: String, resim: ImageBitmap?) {
        if (resim == null || adres in renkler) return
        runCatching {
            val p = resim.toPixelMap()
            var r = 0f; var g = 0f; var b = 0f; var toplam = 0f
            for (x in 0 until 24) for (y in 0 until 36) {
                val c = p[x * (p.width - 1) / 23, y * (p.height - 1) / 35]
                val w = 0.05f + maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue)
                r += c.red * w; g += c.green * w; b += c.blue * w; toplam += w
            }
            r /= toplam; g /= toplam; b /= toplam
            val k = min(1f, 0.34f / max(maxOf(r, g, b), 0.01f))
            renkler[adres] = Color(r * k, g * k, b * k)
        }
    }
}

/** Panelde açıksa ana sayfanın zeminini ortadaki afişin rengine boyar. */
@Composable
internal fun DarkTvArkaPlan(icerik: @Composable () -> Unit) {
    val gorunum by DarkTvPanel.gorunum.collectAsStateWithLifecycle()
    val sema = MaterialTheme.colorScheme
    val jetonlar = LocalNuvioThemeTokens.current
    val hedef = if (gorunum.afis.renk) DarkTvSahneRenk.seciliRenk() ?: sema.background else sema.background
    val zemin by animateColorAsState(hedef, tween(900), label = "afis_zemini")
    MaterialTheme(colorScheme = sema.copy(background = zemin), typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(
            LocalNuvioThemeTokens provides jetonlar.copy(colors = jetonlar.colors.copy(background = zemin)),
            content = icerik,
        )
    }
}

/** Bir kartın yeri: x, y, z dp; dönüşler derece. */
private data class Yer(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val don: Float = 0f,
    val donY: Float = 0f,
    val olcek: Float = 1f,
    val gorunme: Float = 1f,
)

private fun rad(derece: Float) = derece * PI.toFloat() / 180f

/** [d]: ortadaki karta uzaklık (kaydırırken ara değer alır), [w]/[h]: kart boyu. */
private fun yerlesim(mod: String, d: Float, w: Float, h: Float, sira: Int, adet: Int): Yer {
    val a = abs(d)
    val s = sign(d)
    val a1 = min(a, 1f)
    fun gor(v: Float) = (v + 1f - a).coerceIn(0f, 1f)
    fun k(sinir: Float) = d.coerceIn(-sinir, sinir)
    return when (mod) {
        "fan" -> min(a, 3f).let { m -> Yer(x = s * m * .32f * w, y = m * .04f * h, don = s * m * 6, olcek = 1 - m * .1f, gorunme = gor(2f)) }
        "carousel" -> (k(4f) * 30).let { g -> val r = w * 1.25f; Yer(x = sin(rad(g)) * r, z = (cos(rad(g)) - 1) * r, donY = g, gorunme = gor(3f)) }
        "stack" -> if (d < 0) Yer(x = -1.5f * w * a1, don = -24 * a1, gorunme = 1 - a1)
            else min(d, 4f).let { m -> Yer(y = -m * .09f * h, olcek = 1 - m * .08f, gorunme = gor(3f)) }
        "coverflow" -> min(a, 5f).let { m ->
            val x = if (m < 1) m * .48f else .48f + (m - 1) * .20f
            Yer(x = s * x * w, z = 60 * (1 - a1), donY = -s * 62 * a1, olcek = 1 - .1f * a1, gorunme = gor(4f))
        }
        "rainbow" -> k(3f).let { m -> Yer(don = m * 10, olcek = 1 - abs(m) * .05f, gorunme = gor(2f)) }
        "stairs" -> k(3f).let { m -> Yer(x = m * .36f * w, y = -m * .10f * h, olcek = 1 - abs(m) * .1f, gorunme = gor(3f)) }
        "wave" -> k(3f).let { m -> Yer(x = m * .60f * w, y = sin(m * 1.3f) * .14f * h, don = m * 3, olcek = 1 - abs(m) * .15f, gorunme = gor(3f)) }
        "hand" -> k(4f).let { m -> Yer(y = abs(m) * .03f * h, don = m * 11, gorunme = gor(3f)) }
        "spiral" -> k(4f).let { m -> val g = m * 42; val r = w * .95f; Yer(x = sin(rad(g)) * r, y = m * .09f * h, z = (cos(rad(g)) - 1) * r, donY = g, gorunme = gor(3f)) }
        "orbit" -> (rad(k(5f) * 36)).let { g -> val r = w * 1.3f; Yer(x = sin(g) * r, y = (cos(g) - 1) * r * .28f, z = (cos(g) - 1) * r, gorunme = gor(4f)) }
        "tunnel" -> if (d < 0) Yer(y = .2f * h * a1, z = 500 * a1, gorunme = 1 - a1)
            else min(d, 5f).let { m -> Yer(x = m * .14f * w, y = -m * .08f * h, z = -m * 260, gorunme = gor(4f)) }
        "cube" -> (k(2f) * 90).let { g -> Yer(x = sin(rad(g)) * w / 2, z = (cos(rad(g)) - 1) * w / 2, donY = g, gorunme = gor(1f)) }
        "strip" -> Yer(x = k(3f) * 1.08f * w, olcek = 1 - .14f * a1, gorunme = gor(2f))
        "zigzag" -> k(3f).let { m ->
            val tek = 1 - abs(abs(m) % 2 - 1)
            Yer(x = m * .40f * w, y = -.16f * h * tek, don = s * 4 * tek, olcek = 1 - abs(m) * .1f, gorunme = gor(3f))
        }
        "polaroid" -> k(3f).let { m ->
            val egik = (sira * 53 % 25) - 12f
            val oy = (sira * 29 % 15) - 7f
            Yer(x = m * .30f * w, y = oy / 100 * h * a1, don = egik * (.25f + .75f * a1), olcek = 1.02f - .1f * a1 - abs(m) * .04f * a1, gorunme = gor(3f))
        }
        "showcase" -> Yer(x = k(3f) * .98f * w, y = .10f * h * a1, olcek = 1 - .28f * a1, gorunme = gor(2f))
        "panorama" -> (k(3f) * 32).let { g -> val r = w * 1.4f; Yer(x = sin(rad(g)) * r, z = (1 - cos(rad(g))) * r * .5f, donY = -g, gorunme = gor(2f)) }
        "corridor" -> k(4f).let { m -> Yer(x = m * .58f * w, z = -abs(m) * 90, donY = -25f, gorunme = gor(3f)) }
        "focus" -> k(3f).let { m -> Yer(x = m * .72f * w, olcek = 1 - abs(m) * .2f, gorunme = gor(2f)) }
        "flower" -> {
            val g = d * 360f / adet
            val r = w * .95f
            Yer(x = sin(rad(g)) * r * a1, y = -cos(rad(g)) * r * .85f * a1, don = g * a1, olcek = .78f - .46f * a1)
        }
        "dance" -> k(3f).let { m -> Yer(x = m * .62f * w, olcek = 1 - abs(m) * .16f, gorunme = gor(3f)) }
        else -> Yer(gorunme = gor(0f))
    }
}

private fun ustBosluk(mod: String, w: Dp): Dp = when (mod) {
    "stack", "stairs", "spiral", "tunnel" -> w * .32f
    "orbit" -> w * .36f
    "wave", "zigzag" -> w * .24f
    "showcase" -> 34.dp
    "flower" -> w * .28f
    "dance" -> w * .12f
    else -> 0.dp
}

/** Panelde seçilen görünüme göre ana sayfa afişleri. */
@Composable
internal fun DarkTvSahne(items: List<MetaPreview>, ayar: DarkTvAfisAyari, onTikla: ((MetaPreview) -> Unit)?) {
    val liste = items.take(15)
    val adet = liste.size
    if (adet == 0) return
    val konum = remember(adet) { Animatable((adet / 2).toFloat()) }
    val kapsam = rememberCoroutineScope()
    // Yalnız ortadaki afiş değişince yeniden kurulur; kayma sırasında sadece çizim yenilenir
    val secili by remember(adet) { derivedStateOf { ((konum.value.roundToInt() % adet) + adet) % adet } }
    val film = liste[secili]
    val adres = film.poster ?: film.banner
    LaunchedEffect(adres) { DarkTvSahneRenk.secili = adres }
    var surukleniyor by remember { mutableStateOf(false) }
    // Beş saniyede bir sıradaki afiş. Anahtarda "secili" yok: geçiş kendi kendini yarıda kesmesin.
    LaunchedEffect(adet, surukleniyor) {
        if (surukleniyor || adet < 2) return@LaunchedEffect
        while (true) {
            delay(5_000)
            // Ayrı iş: parmak animasyonu keserse sayaç ölmesin
            launch { konum.animateTo(konum.value.roundToInt() + 1f, tween(600, easing = FastOutSlowInEasing)) }
        }
    }

    val sonsuz = rememberInfiniteTransition(label = "sahne")
    val zaman by sonsuz.animateFloat(0f, 1f, infiniteRepeatable(tween(8000, easing = LinearEasing)), label = "zaman")
    val yakin by sonsuz.animateFloat(0f, 1f, infiniteRepeatable(tween(8000), RepeatMode.Reverse), label = "yakin")
    var dokunma by remember { mutableStateOf<Offset?>(null) }

    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val w = minOf(maxWidth * .46f, 260.dp)
            val h = w * 1.5f
            val ust = ustBosluk(ayar.gorunum, w)
            val alt = (if (ayar.gorunum == "flower") w * .38f else 0.dp) + (if (ayar.yansima) w * .42f else 0.dp)
            val yogunluk = LocalDensity.current
            val adim = with(yogunluk) { w.toPx() } * .8f
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(h + 30.dp + ust + alt)
                    .pointerInput(adet) {
                        fun otur() {
                            surukleniyor = false
                            kapsam.launch {
                                konum.animateTo(konum.value.roundToInt().toFloat(), tween(320, easing = FastOutSlowInEasing))
                            }
                        }
                        detectHorizontalDragGestures(
                            onDragStart = { surukleniyor = true },
                            onDragEnd = { otur() },
                            onDragCancel = { otur() },
                        ) { degisim, fark ->
                            degisim.consume()
                            kapsam.launch { konum.snapTo(konum.value - fark / adim) }
                        }
                    }
                    .pointerInput(ayar.egilme) {
                        if (ayar.egilme) awaitEachGesture {
                            var olay = awaitFirstDown(requireUnconsumed = false).position
                            while (true) {
                                dokunma = Offset(olay.x / size.width, olay.y / size.height)
                                val sonraki = awaitPointerEvent().changes.firstOrNull() ?: break
                                if (!sonraki.pressed) break
                                olay = sonraki.position
                            }
                            dokunma = null
                        }
                    },
                contentAlignment = Alignment.TopCenter,
            ) {
                liste.forEachIndexed { i, oge ->
                    key(i) {
                    fun uzaklik(k: Float): Float {
                        var d = i - k
                        d -= floor(d / adet + .5f) * adet
                        return d
                    }
                    val sira by remember(adet) { derivedStateOf { uzaklik(konum.value.roundToInt().toFloat()).roundToInt() } }
                    val cizilsin = (-1..1).any {
                        val yer = yerlesim(ayar.gorunum, (sira + it).toFloat(), w.value, h.value, i, adet)
                        yer.gorunme > 0f && yer.z <= 900f
                    }
                    if (cizilsin) {
                    val a = abs(sira)
                    val ortada = i == secili

                    Box(
                        modifier = Modifier
                            .zIndex(if (ayar.gorunum == "stack" && sira < 0) 200f else 100f - a)
                            .padding(top = 10.dp + ust)
                            .size(w, h)
                            .graphicsLayer {
                                // Burada okunan değerler her karede yalnız çizimi yeniler
                                val d = uzaklik(konum.value)
                                val yer = yerlesim(ayar.gorunum, d, w.value, h.value, i, adet)
                                val perspektif = 1100f / (1100f - min(yer.z, 900f))
                                var ek = 0f
                                if (ayar.titreme && ortada) {
                                    val t = (zaman * 8000f % 2600f) / 2600f
                                    if (t < .18f) ek = 4f * (1 - t / .18f) * sin(t * PI.toFloat() / .02f)
                                }
                                val ziplama = if (ayar.gorunum == "dance") -.07f * h.value * abs(sin((zaman * 5 + i * .125f) * PI.toFloat())) else 0f
                                var takla = 0f
                                if (ayar.gorunum == "showcase") {
                                    val kesir = konum.value - floor(konum.value)
                                    takla = if (kesir < .5f) kesir * 164f else -(1 - kesir) * 164f
                                }
                                transformOrigin = when (ayar.gorunum) {
                                    "fan" -> TransformOrigin(.5f, 1f)
                                    "hand" -> TransformOrigin(.5f, 1.35f)
                                    "rainbow" -> TransformOrigin(.5f, 2.5f)
                                    else -> TransformOrigin.Center
                                }
                                translationX = (yer.x * perspektif + ek) * density
                                translationY = (yer.y * perspektif + ziplama) * density
                                rotationZ = yer.don
                                rotationY = yer.donY + takla
                                scaleX = yer.olcek * perspektif
                                scaleY = yer.olcek * perspektif
                                alpha = if (yer.z > 900f) 0f else yer.gorunme
                                cameraDistance = 14f * density
                            }
                            .clickable {
                                if (ortada) onTikla?.invoke(oge)
                                else kapsam.launch {
                                    konum.animateTo(konum.value + uzaklik(konum.value), tween(450, easing = FastOutSlowInEasing))
                                }
                            },
                    ) {
                        val resim = oge.poster ?: oge.banner
                        val kose = RoundedCornerShape(if (ayar.gorunum == "polaroid") 4.dp else 16.dp)
                        val odak = if (ayar.gorunum == "focus" && a > .5f) Modifier.blur((a * 3).dp) else Modifier
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    if (ayar.sallanma && ortada) {
                                        transformOrigin = TransformOrigin(.5f, -.08f)
                                        rotationZ = sin(zaman * 2 * PI.toFloat() * 3.33f) * 3.5f
                                    }
                                    val p = dokunma
                                    if (ayar.egilme && ortada && p != null) {
                                        rotationY = (p.x - .5f).coerceIn(-.5f, .5f) * 24
                                        rotationX = (.5f - p.y).coerceIn(-.5f, .5f) * 20
                                    }
                                }
                                .then(odak)
                                .clip(kose)
                                .drawWithContent {
                                    drawContent()
                                    val uzak = abs(uzaklik(konum.value))
                                    val karanlik = if (ayar.gorunum == "flower") .25f * min(uzak, 1f) else min(uzak * .18f, .8f)
                                    if (karanlik > 0f) drawRect(Color.Black.copy(alpha = karanlik))
                                }
                                .background(if (ayar.gorunum == "polaroid") Color(0xFFF4F1EA) else Color(0xFF1A1D27))
                                .then(if (ayar.gorunum == "polaroid") Modifier.padding(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 32.dp) else Modifier),
                        ) {
                            AsyncImage(
                                model = resim,
                                contentDescription = oge.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().graphicsLayer {
                                    if (ayar.yakinlasma) {
                                        val m = if (i % 2 == 0) yakin else 1 - yakin
                                        scaleX = 1 + .22f * m
                                        scaleY = 1 + .22f * m
                                        translationX = -.03f * m * size.width
                                        translationY = -.04f * m * size.height
                                    }
                                },
                                onSuccess = { durum ->
                                    resim?.let { DarkTvSahneRenk.oku(it, darkTvResim(durum.result)) }
                                },
                            )
                        }
                        if (ayar.yansima) {
                            AsyncImage(
                                model = resim,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .offset(y = h + 6.dp)
                                    .size(w, h * .38f)
                                    .graphicsLayer { scaleY = -1f; alpha = .3f; compositingStrategy = CompositingStrategy.Offscreen }
                                    .drawWithContent {
                                        drawContent()
                                        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)), blendMode = BlendMode.DstIn)
                                    }
                                    .clip(kose),
                                alignment = Alignment.BottomCenter,
                            )
                        }
                    }
                    }
                    }
                }
            }
        }
        Text(
            text = film.name,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Text(
            text = listOfNotNull(film.imdbRating?.let { "★ $it" }, film.releaseInfo, film.genres.take(2).joinToString(", ").ifBlank { null })
                .joinToString("  ·  "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(adet) { i ->
                Box(
                    Modifier
                        .height(8.dp)
                        .width(if (i == secili) 26.dp else 8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onBackground.copy(alpha = if (i == secili) .92f else .35f)),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
