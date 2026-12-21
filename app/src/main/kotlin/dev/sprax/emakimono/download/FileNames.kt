package dev.sprax.emakimono.download

import dev.sprax.emakimono.data.model.isAnimationUrl
import dev.sprax.emakimono.data.settings.FileNaming

private const val MAX_NAME_BYTES = 180
private val pageMarkLookalike = Regex("(?<=\\d)_p(?=\\d)")
private val forbidden = Regex("[\\\\/:*?\"<>|\\p{Cntrl}\u0080-\u009F\u2028\u2029\u202A-\u202E\u2066-\u2069]")

fun fileName(naming: FileNaming, title: String, workId: Long, page: Int, pageCount: Int, url: String): String {
    val idAndPage = "${workId}_p${paddedPage(page, pageCount)}"
    return when (naming) {
        FileNaming.ArtistTitle, FileNaming.Title -> "${cleanTitle(title)}_$idAndPage.${extension(url)}"
        FileNaming.ArtistId, FileNaming.Id -> "$idAndPage.${extension(url)}"
        FileNaming.IdTitle, FileNaming.ArtistIdTitle -> "${idAndPage}_${cleanTitle(title)}.${extension(url)}"
    }
}

private fun paddedPage(page: Int, pageCount: Int): String =
    page.toString().padStart((pageCount - 1).coerceAtLeast(0).toString().length, '0')

fun saveFolder(naming: FileNaming, artistName: String, url: String): String {
    val top = if (isVideo(url)) "Movies/Emakimono/" else "Pictures/Emakimono/"
    return when (naming) {
        FileNaming.ArtistTitle, FileNaming.ArtistId, FileNaming.ArtistIdTitle -> "$top${clean(artistName)}/"
        FileNaming.Title, FileNaming.Id, FileNaming.IdTitle -> top
    }
}

fun savedFolder(video: Boolean): String = if (video) "Movies/Emakimono/%" else "Pictures/Emakimono/%"

fun isVideo(url: String) = mimeType(url) == "video/mp4"

fun savedPageMatcher(workId: Long): (String) -> Int? {
    val idLast = Regex("(?:^|_)${workId}_p(\\d+)(?: \\(\\d+\\))?\\.\\w+$")
    val idFirst = Regex("^${workId}_p(\\d+)_.*\\.\\w+$")
    return { displayName ->
        (idLast.find(displayName) ?: idFirst.find(displayName))?.groupValues?.get(1)?.toIntOrNull()
    }
}

fun mimeType(url: String): String = when (extension(url)) {
    "mp4" -> "video/mp4"
    "jpg", "jpeg" -> "image/jpeg"
    "gif" -> "image/gif"
    else -> "image/png"
}

private fun extension(url: String): String {
    if (isAnimationUrl(url)) return "mp4"
    val lastSegment = url.substringBefore('?').substringAfterLast('/')
    return if ('.' in lastSegment) lastSegment.substringAfterLast('.').lowercase() else "jpg"
}

// A title must not hold "<digits>_p<digits>": the saved check reads that as a work ID and page.
private fun cleanTitle(title: String): String = clean(title).replace(pageMarkLookalike, "-p")

private fun clean(name: String): String =
    name.replace(forbidden, "_").trimEnds().cutToBytes(MAX_NAME_BYTES).trimEnds().ifEmpty { "untitled" }

private fun String.trimEnds() = trim { it == ' ' || it == '.' }

private fun String.cutToBytes(limit: Int): String {
    var bytes = 0
    var end = 0
    while (end < length) {
        val point = codePointAt(end)
        bytes += utf8Size(point)
        if (bytes > limit) break
        end += Character.charCount(point)
    }
    return substring(0, end)
}

private fun utf8Size(codePoint: Int) = when {
    codePoint < 0x80 -> 1
    codePoint < 0x800 -> 2
    codePoint < 0x10000 -> 3
    else -> 4
}
