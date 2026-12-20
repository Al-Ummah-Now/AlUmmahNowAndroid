package net.alummahnow.core.bridge.model

/**
 * The one length rule for a video title, per language, the same as the web and API
 * (`packages/shared-types/src/video-title.ts`, AlUmmahNow#2628). Every Android path that writes a title uses it: upload,
 * batch upload, Studio edit.
 *
 * It is a safety cap against runaway text, not a product limit: an ordinary title is never questioned. A longer title
 * is refused with [TOO_LONG], never cut.
 */
object VideoTitle {
    /** Longest video title per language, in characters (code points). */
    const val MAX = 1000

    /** The stable error code every API answers with for a title over the cap. */
    const val TOO_LONG = "title_too_long"

    /** Characters (code points), the way the server counts the cap: an emoji is one character. */
    fun length(text: String): Int = text.codePointCount(0, text.length)

    /** Whether one title is over the cap. Code points never outnumber UTF-16 units, so short titles are not counted. */
    fun tooLong(text: String?): Boolean = text != null && text.length > MAX && length(text) > MAX
}
