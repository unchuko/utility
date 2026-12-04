package app.unchuko.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerMessageTest {
    @Test
    fun parsesPosition() {
        assertEquals(PlayerMessage.Position(42_000), parsePlayerMessage("""{"type":"position","ms":42000}"""))
    }

    @Test
    fun unknownTypeIsNull() {
        assertNull(parsePlayerMessage("""{"type":"launchMissiles"}"""))
    }

    @Test
    fun malformedIsNull() {
        assertNull(parsePlayerMessage("""{"type":"position","ms":"""))
    }

    @Test
    fun playerRefusesHiddenWithoutFlag() {
        org.junit.Assert.assertTrue(playerRefuses(isHidden = true, fromHidden = false))
        org.junit.Assert.assertFalse(playerRefuses(isHidden = true, fromHidden = true))
        org.junit.Assert.assertFalse(playerRefuses(isHidden = false, fromHidden = false))
    }
}
