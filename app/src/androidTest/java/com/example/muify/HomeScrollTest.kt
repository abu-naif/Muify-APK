package com.example.muify

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HomeScrollTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun largeFeedRetainsPositionAcrossDataUpdatesTabSwitchesAndRestoration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val loader = HomeRepository().imageLoader(context)
        val tracks = List(1000) { index ->
            HomeTrack("test-$index", "Song $index", "Artist $index", null, false)
        }
        var home by mutableStateOf(HomeState(
            data = ServerHome(
                "Good evening", "Muify",
                HomeHero("Featured song", "Artist", "On your shelf", tracks.take(1)),
                emptyList(), tracks, ListeningStats(0, 0, 1000, 0)
            ),
            recommended = tracks
        ))
        var visible by mutableStateOf(true)
        lateinit var scroll: LazyListState
        val restoration = StateRestorationTester(compose)
        try {
            restoration.setContent {
                MaterialTheme {
                    val rememberedScroll = rememberLazyListState()
                    SideEffect { scroll = rememberedScroll }
                    if (visible) {
                        HomeContent(home, loader, { _, _ -> }, { _, _, _ -> }, {}, {},
                            Modifier.fillMaxSize().testTag("home-feed"), rememberedScroll)
                    }
                }
            }
            compose.onNodeWithTag("home-feed").performScrollToKey("track:test-350")
            compose.onNodeWithText("Song 350").assertIsDisplayed()
            val index = compose.runOnIdle { scroll.firstVisibleItemIndex }
            val offset = compose.runOnIdle { scroll.firstVisibleItemScrollOffset }

            compose.runOnIdle {
                home = home.copy(recommended = home.recommended.map {
                    if (it.id == "test-350") it.copy(favourite = true) else it
                })
            }
            compose.runOnIdle {
                assertEquals(index, scroll.firstVisibleItemIndex)
                assertEquals(offset, scroll.firstVisibleItemScrollOffset)
                visible = false
            }
            compose.waitForIdle()
            compose.runOnIdle { visible = true }
            compose.onNodeWithText("Song 350").assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(index, scroll.firstVisibleItemIndex)
                assertEquals(offset, scroll.firstVisibleItemScrollOffset)
            }
            restoration.emulateSavedInstanceStateRestore()
            compose.onNodeWithText("Song 350").assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(index, scroll.firstVisibleItemIndex)
                assertEquals(offset, scroll.firstVisibleItemScrollOffset)
            }
        } finally {
            loader.shutdown()
        }
    }
}
