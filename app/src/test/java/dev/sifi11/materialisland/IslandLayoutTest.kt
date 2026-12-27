package dev.sifi11.materialisland

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.sifi11.materialisland.island.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the island sits and how big it is, for cameras anywhere along the top of the screen. */
class IslandLayoutTest {
    private val screen = 400.dp
    private val state = IslandUiState()
    private val island = IslandBehavior(CoroutineScope(StandardTestDispatcher()), RecordingEffects())

    private fun box(content: IslandContent, cameraAt: Float): IslandBox {
        state.geometry = IslandGeometry.around(CameraSpot(cameraAt, 20.dp, 24.dp), screen)
        return boxFor(content, state, island)
    }

    private val IslandBox.left: Dp get() = centerX - width / 2
    private val IslandBox.right: Dp get() = centerX + width / 2

    @Test fun compactIslandIsEvenAroundACenteredCamera() {
        assertEquals(200f, box(IslandContent.MediaCompact, 0.5f).centerX.value, 0.01f)
    }

    @Test fun everythingButTheRestingIslandStaysOnScreenAndCoversTheCamera() {
        val contents = listOf(
            IslandContent.MediaCompact, IslandContent.Progress, IslandContent.MediaExpanded,
            IslandContent.Panel(IslandPanel.Controls), IslandContent.Event(IslandEvent.Unlocked()),
        )
        for (content in contents) for (at in listOf(0.06f, 0.12f, 0.5f, 0.88f, 0.94f)) {
            val box = box(content, at)
            val camera = screen * at
            assertTrue("$content at $at", box.left >= 7.99.dp && box.right <= 392.01.dp)
            assertTrue("$content at $at", box.left <= camera - 12.dp + 0.01.dp && box.right >= camera + 12.dp - 0.01.dp)
        }
    }

    @Test fun theRestingIslandStaysOnTheCameraEvenAtTheEdge() {
        assertEquals(8f, box(IslandContent.Idle, 0.02f).centerX.value, 0.01f)
    }

    @Test fun aNotificationCardMakesRoomForItsButtonsAndForAReply() {
        fun card(actions: List<NotificationAction>) = IslandContent.Event(
            IslandEvent.Notification("n", "app", "App", "Sam", "Hi", null, null, null, actions), expanded = true,
        )
        val plain = box(card(emptyList()), 0.5f).height
        val buttons = box(card(listOf(NotificationAction("Archive", null))), 0.5f).height
        island.showReplyField(true)
        val replying = box(card(emptyList()), 0.5f).height
        assertTrue(plain < buttons && buttons < replying)
    }
}
