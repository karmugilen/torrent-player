package webtor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkStateTest {
    @Test
    fun lateLostOnOldNetworkDoesNotDropValidatedRoute() {
        val state = DefaultNetworkState()
        state.available(1)
        state.capabilities(1, validated = true, wifi = true, metered = false)
        assertTrue(state.snapshot.connected)
        val wifiGeneration = state.snapshot.generation

        // Cellular becomes default while Wi-Fi loss is still in flight.
        state.available(2)
        state.capabilities(2, validated = true, wifi = false, metered = true)
        assertTrue(state.snapshot.connected)
        assertFalse(state.snapshot.wifi)
        assertTrue(state.snapshot.metered)
        val cellularGeneration = state.snapshot.generation
        assertTrue(cellularGeneration > wifiGeneration)

        // Delayed onLost for the previous network must not clobber the new route.
        val afterStaleLost = state.lost(1)
        assertEquals(cellularGeneration, afterStaleLost.generation)
        assertTrue(afterStaleLost.connected)
        assertFalse(afterStaleLost.wifi)
    }

    @Test
    fun unvalidatedOrBlockedNetworkIsOfflineUntilUsable() {
        val state = DefaultNetworkState()
        state.available(7)
        assertFalse(state.capabilities(7, validated = false, wifi = true, metered = false).connected)
        assertTrue(state.capabilities(7, validated = true, wifi = true, metered = false).connected)
        assertFalse(state.blocked(7, true).connected)
        assertTrue(state.blocked(7, false).connected)
    }

    private fun wifi(): DefaultNetworkState = DefaultNetworkState().apply {
        available(3)
        capabilities(3, validated = true, wifi = true, metered = false, transports = setOf(1))
        links(3, LinkAddresses(setOf("192.168.1.5", "2001:db8::1")))
    }

    @Test
    fun repeatedOrAddedAddressesAreNotARouteChange() {
        val state = wifi()
        val before = state.snapshot.generation
        // A DNS or route update repeats the same addresses.
        assertEquals(before, state.links(3, LinkAddresses(setOf("192.168.1.5", "2001:db8::1"))).generation)
        assertEquals(before, state.links(3, LinkAddresses(setOf("192.168.1.5", "2001:db8::1", "2001:db8::2"))).generation)
    }

    @Test
    fun ipv6PrivacyRotationIsNotARouteChange() {
        val state = wifi()
        val before = state.snapshot.generation
        val both = setOf("192.168.1.5", "2001:db8::1", "2001:db8::2")
        state.links(3, LinkAddresses(both, usable = both - "2001:db8::1"))
        val after = state.links(3, LinkAddresses(both - "2001:db8::1"))
        assertEquals(before, after.generation)
    }

    @Test
    fun losingAnAddressInUseIsARouteChange() {
        val state = wifi()
        val before = state.snapshot.generation
        val after = state.links(3, LinkAddresses(setOf("192.168.1.9", "2001:db8::1")))
        assertTrue(after.connected)
        assertEquals(before + 1, after.generation)
    }

    @Test
    fun transportChangeOnTheSameNetworkIsARouteChange() {
        val state = wifi()
        val before = state.snapshot.generation
        val after = state.capabilities(3, validated = true, wifi = true, metered = false, transports = setOf(0, 1))
        assertEquals(before + 1, after.generation)
    }

    @Test
    fun linkBurstSettlesOnTheNewestReport() {
        val state = DefaultNetworkState()
        state.available(3)
        state.capabilities(3, validated = true, wifi = true, metered = false)
        val timers = mutableListOf<() -> Unit>()
        val published = mutableListOf<NetworkSnapshot>()
        val settler = LinkSettler(state, { timers += it }, { published += it })
        settler.offer(3, LinkAddresses(setOf("a")))
        assertEquals(1, published.size) // the first counts at once
        val before = state.snapshot.generation
        settler.offer(3, LinkAddresses(emptySet()))
        settler.offer(3, LinkAddresses(setOf("a", "b")))
        assertEquals(1, timers.size)
        assertEquals(1, published.size)
        timers.removeAt(0)()
        assertEquals(before, state.snapshot.generation) // "a" was only gone for a moment
        settler.offer(3, LinkAddresses(setOf("b")))
        timers.removeAt(0)()
        assertEquals(before + 1, state.snapshot.generation)
    }

    @Test
    fun settledLinksOfAnOldNetworkAreIgnored() {
        val state = wifi()
        val timers = mutableListOf<() -> Unit>()
        val settler = LinkSettler(state, { timers += it }, {})
        settler.offer(3, LinkAddresses(emptySet()))
        state.available(4)
        val generation = state.capabilities(4, validated = true, wifi = false, metered = true).generation
        timers.single()()
        assertEquals(generation, state.snapshot.generation)
    }
}
