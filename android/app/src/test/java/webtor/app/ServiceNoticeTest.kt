package webtor.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceNoticeTest {
    private val base = ServiceNotice(
        DownloadNotification("Movie", "1 MB / 9 MB · 1 MB/s", 10, multiple = false, phase = "active 1 0 0 0"),
        stats = "", holdLocks = true,
    )
    private val faster = base.copy(notification = base.notification.copy(text = "2 MB / 9 MB · 3 MB/s", progress = 20))

    @Test
    fun liveNumbersAreSlowAndSlowerWithNoScreenOpen() {
        assertFalse(serviceUpdateDue(base, faster, 4_999, uiVisible = true))
        assertTrue(serviceUpdateDue(base, faster, 5_000, uiVisible = true))
        assertFalse(serviceUpdateDue(base, faster, 29_999, uiVisible = false))
        assertTrue(serviceUpdateDue(base, faster, 30_000, uiVisible = false))
    }

    @Test
    fun stateAndCountAndLockChangesAreNotHeldBack() {
        val counted = faster.copy(notification = faster.notification.copy(phase = "active 1 0 0 1"))
        assertTrue(serviceUpdateDue(base, counted, 1_000, uiVisible = false))
        assertTrue(serviceUpdateDue(base, base.copy(holdLocks = false), 1_000, uiVisible = false))
        assertTrue(serviceUpdateDue(null, base, 0, uiVisible = false))
    }

    @Test
    fun unchangedNoticeIsOnlyRepeatedEachMinute() {
        assertFalse(serviceUpdateDue(base, base.copy(), 59_999, uiVisible = true))
        assertTrue(serviceUpdateDue(base, base.copy(), 60_000, uiVisible = true))
    }
}
