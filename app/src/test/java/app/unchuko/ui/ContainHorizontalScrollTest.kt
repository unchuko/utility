package app.unchuko.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ContainHorizontalScrollTest {
    @Test
    fun postScrollConsumesHorizontalLeftoverAndPassesVertical() {
        val left = ConsumeHorizontalLeftover.onPostScroll(
            consumed = Offset(10f, 0f),
            available = Offset(-42f, 17f),
            source = NestedScrollSource.UserInput,
        )
        assertEquals(Offset(-42f, 0f), left)
    }

    @Test
    fun postScrollWithNothingLeftConsumesNothing() {
        assertEquals(
            Offset.Zero,
            ConsumeHorizontalLeftover.onPostScroll(Offset(5f, 5f), Offset.Zero, NestedScrollSource.UserInput),
        )
    }

    @Test
    fun postFlingConsumesHorizontalVelocityAndPassesVertical() = runTest {
        val left = ConsumeHorizontalLeftover.onPostFling(consumed = Velocity(100f, 0f), available = Velocity(900f, -300f))
        assertEquals(Velocity(900f, 0f), left)
    }

    @Test
    fun preScrollAndPreFlingTakeNothing() = runTest {
        assertEquals(Offset.Zero, ConsumeHorizontalLeftover.onPreScroll(Offset(30f, 30f), NestedScrollSource.UserInput))
        assertEquals(Velocity.Zero, ConsumeHorizontalLeftover.onPreFling(Velocity(30f, 30f)))
    }
}
