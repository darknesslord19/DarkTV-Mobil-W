package com.nuvio.app.darktv

import androidx.compose.ui.graphics.ImageBitmap
import coil3.request.SuccessResult
import com.nuvio.app.features.details.components.loadedBackdropImageBitmap

/** Yüklenen afişten renk okunabilecek bir kopya. */
internal fun darkTvResim(sonuc: SuccessResult): ImageBitmap? = runCatching { loadedBackdropImageBitmap(sonuc) }.getOrNull()
