package com.example.muify

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

/** Explicit device-network integration check; run separately from deterministic tests. */
class YouTubeMusicLiveTest {
    @Test fun deviceCanSearchSongsThenArtistsAndAlbums() = runBlocking {
        val client = YouTubeMusicClient.shared
        val songs = client.search("Coldplay", MusicSearchKind.SONG)
        assertTrue("Expected live song results", songs.isNotEmpty())
        assertTrue("Expected live artist results", client.search("Coldplay", MusicSearchKind.ARTIST).isNotEmpty())
        assertTrue("Expected live album results", client.search("Coldplay", MusicSearchKind.ALBUM).isNotEmpty())
    }
}
