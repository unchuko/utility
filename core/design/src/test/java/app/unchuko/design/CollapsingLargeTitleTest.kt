package app.unchuko.design

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import app.unchuko.design.components.CollapsingLargeTitleScaffold
import app.unchuko.design.components.CollapsingTitleTags
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CollapsingLargeTitleTest {
    @get:Rule
    val compose = createComposeRule()

    private fun setList(rows: Int, pinned: Boolean = true): LazyListState {
        lateinit var list: LazyListState
        compose.setContent {
            UnchukoTheme {
                list = rememberLazyListState()
                CollapsingLargeTitleScaffold(
                    title = "Library",
                    scrollState = list,
                    pinned = if (pinned) ({ Text("Pinned tabs") }) else null,
                ) {
                    LazyColumn(Modifier.fillMaxSize().testTag("list"), state = list) {
                        items(rows) { Text("Row $it", Modifier.height(60.dp)) }
                    }
                }
            }
        }
        return list
    }

    @Test
    fun smallTitleAbsentAtTopAndShownAfterScrollingPastBigTitle() {
        setList(rows = 100)
        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertDoesNotExist()
        compose.onNodeWithTag(CollapsingTitleTags.BigTitle).assertIsDisplayed()

        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.waitForIdle()

        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertIsDisplayed()
        compose.onNodeWithText("Pinned tabs").assertIsDisplayed()

        // Back at the top the big title returns and the small one goes.
        compose.onNodeWithTag("list").performTouchInput { swipeDown() }
        compose.onNodeWithTag("list").performTouchInput { swipeDown() }
        compose.waitForIdle()
        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertDoesNotExist()
        compose.onNodeWithTag(CollapsingTitleTags.BigTitle).assertIsDisplayed()
    }

    @Test
    fun shortListKeepsBigTitle() {
        val list = setList(rows = 2, pinned = false)
        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertDoesNotExist()
        compose.onNodeWithTag(CollapsingTitleTags.BigTitle).assertIsDisplayed()
        assertEquals(0, list.firstVisibleItemIndex)
    }
}
