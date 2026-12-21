package dev.sprax.emakimono.ui.viewer

import dev.sprax.emakimono.data.settings.Preload
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreloadTest {
    @Test fun always_preloads_when_the_gate_is_open() {
        assertTrue(shouldPreload(Preload.Always, unmetered = true, gateOpen = true))
        assertTrue(shouldPreload(Preload.Always, unmetered = false, gateOpen = true))
    }

    @Test fun wifi_only_needs_an_unmetered_network() {
        assertTrue(shouldPreload(Preload.WifiOnly, unmetered = true, gateOpen = true))
        assertFalse(shouldPreload(Preload.WifiOnly, unmetered = false, gateOpen = true))
    }

    @Test fun never_never() {
        assertFalse(shouldPreload(Preload.Never, unmetered = true, gateOpen = true))
        assertFalse(shouldPreload(Preload.Never, unmetered = false, gateOpen = true))
    }

    @Test fun nothing_preloads_while_the_gate_is_closed() {
        Preload.entries.forEach { setting ->
            assertFalse(shouldPreload(setting, unmetered = true, gateOpen = false))
            assertFalse(shouldPreload(setting, unmetered = false, gateOpen = false))
        }
    }
}
