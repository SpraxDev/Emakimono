package dev.sprax.emakimono.data.settings

enum class HomeStart(val label: String) {
    LastUsed("Last used"),
    ForYou("For you"),
    Following("Following"),
    Rankings("Rankings"),
    Artists("Artists"),
}

enum class FileNaming(val label: String) {
    ArtistIdTitle("Artist / 123_p0_Title"),
    ArtistTitle("Artist / Title_123_p0"),
    ArtistId("Artist / 123_p0"),
    IdTitle("123_p0_Title"),
    Title("Title_123_p0"),
    Id("123_p0"),
}

enum class CacheSize(val label: String, val bytes: Long) {
    Small("250 MB", 250L shl 20),
    Medium("500 MB", 500L shl 20),
    Large("1 GB", 1L shl 30),
    Huge("2 GB", 2L shl 30),
}

enum class Preload(val label: String) {
    Always("Always"),
    WifiOnly("Wi-Fi only"),
    Never("Never"),
}

enum class AnimationFormat(val label: String) {
    Mp4("MP4"),
    Mp4OriginalSize("MP4, original size"),
}

enum class UpdateInterval(val label: String, val millis: Long?) {
    Daily("Daily", 24 * 60 * 60 * 1000L),
    Weekly("Weekly", 7 * 24 * 60 * 60 * 1000L),
    Never("Never", null),
}

data class StartSettings(
    val parallelDownloads: Int,
    val fileNaming: FileNaming,
    val cacheSize: CacheSize,
    val privateFollows: Set<Long>,
    val privateLikes: Set<Long>,
)
