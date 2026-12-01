package coredevices.util.transcription

import kotlinx.cinterop.BetaInteropApi
import platform.Foundation.NSString
import platform.Foundation.create
import platform.Foundation.stringByApplyingTransform

@OptIn(BetaInteropApi::class)
internal actual fun platformHansToHant(text: String): String =
    NSString.create(string = text).stringByApplyingTransform("Hans-Hant", reverse = false) ?: text
