package dev.sprax.emakimono.data.feed

import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.store.EntityStore
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedRegistryTest {
    private fun feed() = EntityStore().let { store ->
        Feed(store, { WorkPageResult(emptyList(), emptyList(), emptyList(), null) }, { error("unused") })
    }

    @Test fun registered_feed_is_found_until_released() {
        val registry = FeedRegistry()
        val a = feed()
        val b = feed()
        val keyA = registry.register(a)
        val keyB = registry.register(b)
        assertNotEquals(keyA, keyB)
        assertSame(a, registry.get(keyA))
        assertSame(b, registry.get(keyB))
        registry.release(keyA)
        assertNull(registry.get(keyA))
        assertSame(b, registry.get(keyB))
    }

    @Test fun clear_drops_every_feed() {
        val registry = FeedRegistry()
        val keys = List(2) { registry.register(feed()) }
        registry.clear()
        keys.forEach { assertNull(registry.get(it)) }
    }

    @Test fun keys_from_two_registries_never_collide() {
        val before = FeedRegistry()
        val after = FeedRegistry()
        val keys = List(3) { before.register(feed()) }
        val newKeys = List(3) { after.register(feed()) }
        assertTrue(keys.intersect(newKeys.toSet()).isEmpty())
        keys.forEach { assertNull(after.get(it)) }
    }
}
