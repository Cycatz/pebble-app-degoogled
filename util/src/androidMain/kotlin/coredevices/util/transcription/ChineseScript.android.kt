package coredevices.util.transcription

import android.icu.text.Transliterator
import android.os.Build

// android.icu.text.Transliterator is public from API 29; older phones keep the text as is.
private val hansToHant: Transliterator? by lazy {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Transliterator.getInstance("Hans-Hant") else null
}

internal actual fun platformHansToHant(text: String): String =
    hansToHant?.transliterate(text) ?: text
