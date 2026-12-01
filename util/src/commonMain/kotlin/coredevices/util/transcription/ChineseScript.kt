package coredevices.util.transcription

/**
 * Fork: rewrites any Simplified Chinese characters in [text] as Traditional ones with the
 * platform's ICU "Hans-Hant" transform. It works one character at a time and keeps the words as
 * spoken, so it fixes the script without swapping vocabulary. Latin text passes through.
 *
 * Text that contains kana is returned unchanged: it is Japanese, and the transform would turn
 * its shinjitai kanji (国, 気) into Traditional forms.
 */
fun toTraditionalChinese(text: String): String {
    if (text.any { it in '぀'..'ヿ' || it in 'ㇰ'..'ㇿ' }) return text
    return platformHansToHant(text)
}

/** Platform ICU "Hans-Hant" transform; returns [text] unchanged when it is not available. */
internal expect fun platformHansToHant(text: String): String
