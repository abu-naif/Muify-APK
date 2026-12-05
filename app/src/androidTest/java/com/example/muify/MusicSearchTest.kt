package com.example.muify

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class MusicSearchTest {
    @get:Rule val compose = createComposeRule()

    @Test fun searchingLabelHidesOnceASongAppears() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val loader = HomeRepository().imageLoader(context)
        val localGate = CompletableDeferred<List<HomeTrack>>()
        val songGate = CompletableDeferred<List<MusicSearchHit>>()
        val detailGate = CompletableDeferred<List<MusicSearchHit>>()
        val local = HomeTrack("saved", "Cached song", "Artist", null, false)
        val source = object : MusicSearchSource {
            override suspend fun stored(query: String) = localGate.await()
            override suspend fun catalogue(query: String, kind: MusicSearchKind) =
                if (kind == MusicSearchKind.SONG) songGate.await() else detailGate.await()
            override suspend fun prepare(hit: MusicSearchHit): HomeTrack = error("not used")
            override suspend fun track(id: String): HomeTrack = error("not used")
        }
        val model = SearchViewModel(source)
        model.setLocalSeed(listOf(local))
        try {
            compose.setContent {
                MaterialTheme { SearchScreen(model, loader, { _, _ -> }, {}) }
            }
            compose.onNode(hasSetTextAction()).performTextInput("Cached")
            compose.onNodeWithText("Searching…").assertIsDisplayed()
            compose.onNodeWithText("Cached song").assertDoesNotExist()
            compose.runOnIdle { localGate.complete(listOf(local)) }
            compose.waitUntil(5000) { !model.state.value.localLoading }
            compose.onNodeWithText("Cached song").assertIsDisplayed()
            compose.onNodeWithText("Searching…").assertDoesNotExist()
            compose.runOnIdle { songGate.complete(emptyList()) }
            compose.waitUntil(5000) { !model.state.value.songsLoading }
            compose.onNodeWithText("Searching…").assertDoesNotExist()
            compose.runOnIdle { detailGate.complete(emptyList()) }
            compose.waitUntil(5000) { !model.state.value.artistsLoading && !model.state.value.albumsLoading }
            compose.onNodeWithText("Searching…").assertDoesNotExist()
            compose.runOnIdle { model.queryChanged("") }
        } finally {
            localGate.cancel(); songGate.cancel(); detailGate.cancel()
            loader.shutdown()
        }
    }

    @Test fun screenOrdersSavedSongsBeforeYouTubeAndRemovesDuplicates() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val loader = HomeRepository().imageLoader(context)
        val local = HomeTrack("saved", "Ghost", "Justin Bieber", null, false, videoId = "abcdefghijk")
        val source = object : MusicSearchSource {
            override suspend fun stored(query: String) = listOf(local)
            override suspend fun catalogue(query: String, kind: MusicSearchKind) = when (kind) {
                MusicSearchKind.SONG -> listOf(
                    MusicSearchHit("abcdefghijk", kind, "Duplicate Ghost", "Justin Bieber", null),
                    MusicSearchHit("lmnopqrstuv", kind, "Ghost live", "Justin Bieber", null))
                MusicSearchKind.ARTIST -> listOf(MusicSearchHit("UCartist", kind, "Test artist", "Test artist", null))
                MusicSearchKind.ALBUM -> listOf(MusicSearchHit("MPREalbum", kind, "Test album", "Test artist", null))
            }
            override suspend fun prepare(hit: MusicSearchHit): HomeTrack = error("not used")
            override suspend fun track(id: String): HomeTrack = error("not used")
        }
        val model = SearchViewModel(source)
        var played: HomeTrack? = null
        try {
            compose.setContent {
                MaterialTheme {
                    SearchScreen(model, loader, { tracks, _ -> played = tracks.first() }, {})
                }
            }
            "Coldplay".forEach { character ->
                compose.onNode(hasSetTextAction()).performTextInput(character.toString())
            }
            compose.onNode(hasSetTextAction()).assertTextEquals("Coldplay")
            compose.onNode(hasSetTextAction()).performTextClearance()
            compose.onNode(hasSetTextAction()).performTextInput("Ghost")
            compose.waitUntil(5000) { model.state.value.albums.isNotEmpty() }
            compose.onNodeWithText("Duplicate Ghost").assertDoesNotExist()
            val saved = compose.onAllNodesWithText("Ghost").onLast()
            val remote = compose.onNodeWithText("Ghost live")
            assertTrue(saved.fetchSemanticsNode().boundsInRoot.top < remote.fetchSemanticsNode().boundsInRoot.top)
            saved.performClick()
            compose.waitUntil(5000) { played != null }
            assertEquals(local, played)
            compose.onNodeWithText("Test album").performScrollTo().assertIsDisplayed()
            compose.runOnIdle { model.queryChanged("") }
        } finally {
            loader.shutdown()
        }
    }

    @Test fun typingIsDebouncedAndDetailsWaitForSongs() {
        compose.setContent {}
        val songs = CompletableDeferred<List<MusicSearchHit>>()
        val calls = mutableListOf<String>()
        val local = HomeTrack("saved", "Ghost", "Justin Bieber", null, false)
        val source = object : MusicSearchSource {
            override suspend fun stored(query: String): List<HomeTrack> {
                calls += "local:$query"
                return listOf(local)
            }
            override suspend fun catalogue(query: String, kind: MusicSearchKind): List<MusicSearchHit> {
                calls += "${kind.name}:$query"
                return if (kind == MusicSearchKind.SONG) songs.await() else emptyList()
            }
            override suspend fun prepare(hit: MusicSearchHit): HomeTrack = error("not used")
            override suspend fun track(id: String): HomeTrack = error("not used")
        }
        lateinit var model: SearchViewModel
        compose.runOnIdle {
            model = SearchViewModel(source)
            model.queryChanged("G")
            model.queryChanged("Gh")
            model.queryChanged("Ghost")
        }
        compose.waitUntil(5000) { model.state.value.local.isNotEmpty() }
        compose.runOnIdle {
            assertEquals(listOf(local), model.state.value.local)
            assertTrue(model.state.value.songsLoading)
            assertTrue(calls.all { it.endsWith(":Ghost") })
            assertFalse(calls.any { it.startsWith("ARTIST") || it.startsWith("ALBUM") })
            songs.complete(listOf(MusicSearchHit("abcdefghijk", MusicSearchKind.SONG, "Ghost", "Justin Bieber", null)))
        }
        compose.waitUntil(5000) {
            !model.state.value.songsLoading && !model.state.value.artistsLoading &&
                !model.state.value.albumsLoading && calls.any { it.startsWith("ALBUM") }
        }
        compose.runOnIdle {
            assertEquals("Ghost", model.state.value.songs.single().title)
            assertTrue(calls.indexOf("SONG:Ghost") < calls.indexOf("ARTIST:Ghost"))
            model.queryChanged("")
        }
    }

    @Test fun staleResponsesCannotOverwriteANewerQuery() {
        compose.setContent {}
        val oldStarted = CompletableDeferred<Unit>()
        val oldReleased = CompletableDeferred<Unit>()
        val source = object : MusicSearchSource {
            override suspend fun stored(query: String) = emptyList<HomeTrack>()
            override suspend fun catalogue(query: String, kind: MusicSearchKind): List<MusicSearchHit> {
                if (query == "old" && kind == MusicSearchKind.SONG) {
                    oldStarted.complete(Unit)
                    withContext(NonCancellable) { oldReleased.await() }
                }
                return listOf(MusicSearchHit(query, kind, query, "Artist", null))
            }
            override suspend fun prepare(hit: MusicSearchHit): HomeTrack = error("not used")
            override suspend fun track(id: String): HomeTrack = error("not used")
        }
        lateinit var model: SearchViewModel
        compose.runOnIdle { model = SearchViewModel(source); model.queryChanged("old") }
        compose.waitUntil(5000) { oldStarted.isCompleted }
        compose.runOnIdle { model.queryChanged("new") }
        compose.waitUntil(5000) { model.state.value.songs.firstOrNull()?.title == "new" }
        compose.runOnIdle { oldReleased.complete(Unit) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals("new", model.state.value.query)
            assertEquals("new", model.state.value.songs.single().title)
            model.queryChanged("")
        }
    }

    @Test fun rendererParsingAndClientCacheKeepMetadataAndReuseRequests() = runBlocking {
        val response = """{"contents":{"musicShelfRenderer":{"contents":[
          {"musicResponsiveListItemRenderer":{
            "playlistItemData":{"videoId":"abcdefghijk"},
            "flexColumns":[
              {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Ghost"}]}}},
              {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[
                {"text":"Justin Bieber","navigationEndpoint":{"browseEndpoint":{"browseId":"UCartist"}}},
                {"text":" • "},
                {"text":"Justice","navigationEndpoint":{"browseEndpoint":{"browseId":"MPREalbum"}}},
                {"text":" • "},{"text":"2:33"}
              ]}}}
            ],
            "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://example.com/art.jpg"}]}}}
          }}
        ]}}}"""
        val count = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            count.incrementAndGet()
            assertEquals("music.youtube.com", chain.request().url.host)
            assertNull(chain.request().header("Cookie"))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(response.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val client = YouTubeMusicClient(http)
        val first = client.search("Ghost", MusicSearchKind.SONG)
        assertEquals(first, client.search("ghost", MusicSearchKind.SONG))
        assertEquals(1, count.get())
        assertEquals("abcdefghijk", first.single().id)
        assertEquals("Justin Bieber", first.single().artist)
        assertEquals("Justice", first.single().album)
        assertEquals(153000L, first.single().duration)
        val artistJson = Json.parseToJsonElement("""{"contents":{"musicResponsiveListItemRenderer":{
            "navigationEndpoint":{"browseEndpoint":{"browseId":"UCartist"}},
            "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Justin Bieber"}]}}}]
        }}}""").jsonObject
        assertEquals("UCartist", parseMusicSearch(artistJson, MusicSearchKind.ARTIST).single().id)
    }
}
