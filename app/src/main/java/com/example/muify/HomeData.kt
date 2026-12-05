package com.example.muify

data class Song(val id: String, val title: String, val artist: String, val album: String? = null)
enum class DownloadStatus { QUEUED, DOWNLOADING, FAILED, ON_DEVICE }
data class DownloadItem(
    val song: Song,
    val status: DownloadStatus,
    val progress: Float = 0f
)
data class ShelfItem(val title: String, val subtitle: String)
data class ListeningStats(val plays: Int, val likes: Int, val songs: Int, val minutes: Int)
data class ServerQueue(val saving: Int, val waiting: Int, val failed: Int, val stored: String, val free: String)
data class HomeData(
    val shelf: List<ShelfItem>,
    val dailyMix: List<Song>,
    val listening: ListeningStats,
    val queue: ServerQueue,
    val downloads: List<DownloadItem> = emptyList()
)

val sampleHomeData = HomeData(
    shelf = listOf(
        ShelfItem("Eagle Music Video Station", "1 songs"),
        ShelfItem("Ellie Goulding", "1 songs"),
        ShelfItem("Jhoom", "Ali Zafar"),
        ShelfItem("Jolie Lyrics", "1 songs")
    ),
    dailyMix = listOf(
        Song("satranga", "ANIMAL: SATRANGA (Lyrical Video)", "T-Series"),
        Song("love-me", "Ellie Goulding - Love Me Like You Do", "Ellie Goulding"),
        Song("ghost", "Ghost - Justin Bieber (Lyrics)", "Jolie Lyrics"),
        Song("eye", "I've got my eye on you.", "hirai"),
        Song("jhoom", "Jhoom (R&B Mix)", "Ali Zafar · Jhoom"),
        Song("joy", "Joy Porajoy", "Pritom Hasan · Shorgohara"),
        Song("karone", "Karone Okarone | Minar Rahman", "Eagle Music Video Station"),
        Song("khat", "Navjot Ahuja - Khat (Official Video)", "Navjot Ahuja")
    ),
    listening = ListeningStats(0, 0, 8, 1),
    queue = ServerQueue(0, 0, 0, "671 MB", "849 GB")
)
