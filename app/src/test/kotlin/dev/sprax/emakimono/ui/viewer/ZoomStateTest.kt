package dev.sprax.emakimono.ui.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomStateTest {
    private val box = Size(1000f, 2000f)
    private val center = Offset(500f, 1000f)

    private fun assertOffset(expected: Offset, actual: Offset) {
        assertEquals(expected.x, actual.x, 0.01f)
        assertEquals(expected.y, actual.y, 0.01f)
    }

    @Test fun starts_unzoomed() {
        val zoom = ZoomState()
        assertEquals(1f, zoom.scale)
        assertOffset(Offset.Zero, zoom.offset)
        assertFalse(zoom.isZoomed)
    }

    @Test fun pinch_scales_within_1_and_5() {
        val zoom = ZoomState()
        zoom.onGesture(center, Offset.Zero, 2f, box)
        assertEquals(2f, zoom.scale)
        assertTrue(zoom.isZoomed)
        zoom.onGesture(center, Offset.Zero, 4f, box)
        assertEquals(5f, zoom.scale)
        zoom.onGesture(center, Offset.Zero, 0.01f, box)
        assertEquals(1f, zoom.scale)
        assertFalse(zoom.isZoomed)
    }

    @Test fun pinch_keeps_the_point_under_the_fingers() {
        val zoom = ZoomState()
        val centroid = Offset(700f, 1200f)
        zoom.onGesture(centroid, Offset.Zero, 2f, box)
        assertOffset(Offset(-200f, -200f), zoom.offset)
    }

    @Test fun double_tap_zooms_to_2_5_then_back_to_1() {
        val zoom = ZoomState()
        zoom.onDoubleTap(Offset(600f, 1000f), box)
        assertEquals(2.5f, zoom.scale)
        assertOffset(Offset(-150f, 0f), zoom.offset)
        zoom.onDoubleTap(Offset(100f, 100f), box)
        assertEquals(1f, zoom.scale)
        assertOffset(Offset.Zero, zoom.offset)
    }

    @Test fun offset_is_clamped_to_overflow() {
        val zoom = ZoomState()
        zoom.onGesture(center, Offset.Zero, 2f, box)
        zoom.onGesture(center, Offset(5000f, -5000f), 1f, box)
        assertOffset(Offset(500f, -1000f), zoom.offset)
        zoom.onGesture(center, Offset(-9000f, 9000f), 1f, box)
        assertOffset(Offset(-500f, 1000f), zoom.offset)
    }

    @Test fun pan_within_the_overflow_is_all_consumed() {
        val zoom = ZoomState()
        zoom.onGesture(center, Offset.Zero, 2f, box)
        assertOffset(Offset.Zero, zoom.onGesture(center, Offset(100f, -300f), 1f, box))
        assertOffset(Offset(100f, -300f), zoom.offset)
    }

    @Test fun pan_past_the_edge_returns_the_unconsumed_rest() {
        val zoom = ZoomState()
        zoom.onGesture(center, Offset.Zero, 2f, box)
        zoom.onGesture(center, Offset(0f, -800f), 1f, box)
        assertOffset(Offset(0f, -300f), zoom.onGesture(center, Offset(0f, -500f), 1f, box))
        assertOffset(Offset(0f, -1000f), zoom.offset)
        assertOffset(Offset(200f, 0f), zoom.onGesture(center, Offset(700f, 0f), 1f, box))
        assertOffset(Offset(0f, 400f), zoom.onGesture(center, Offset(0f, 2400f), 1f, box))
        assertOffset(Offset(500f, 1000f), zoom.offset)
    }

    private val slop = 20f

    private fun zoomedAtRightEdge() = ZoomState().apply {
        onGesture(center, Offset.Zero, 2f, box)
        onGesture(center, Offset(-5000f, 0f), 1f, box)
    }

    @Test fun drag_waits_for_the_slop_before_moving_the_image() {
        val zoom = ZoomState().apply { onGesture(center, Offset.Zero, 2f, box) }
        val drag = OneFingerDrag(zoom, slop, box)
        drag.onMove(center, Offset(10f, 0f))
        assertEquals(DragOwner.Undecided, drag.owner)
        assertOffset(Offset.Zero, zoom.offset)
        drag.onMove(center, Offset(15f, 0f))
        assertEquals(DragOwner.Image, drag.owner)
        assertOffset(Offset(25f, 0f), zoom.offset)
    }

    @Test fun pan_inside_the_image_hands_nothing_off() {
        val zoom = ZoomState().apply { onGesture(center, Offset.Zero, 2f, box) }
        val drag = OneFingerDrag(zoom, slop, box)
        assertOffset(Offset.Zero, drag.onMove(center, Offset(-100f, 0f)))
        assertEquals(DragOwner.Image, drag.owner)
        assertOffset(Offset(-100f, 0f), zoom.offset)
    }

    @Test fun reaching_the_edge_during_a_drag_does_not_hand_off() {
        val zoom = ZoomState().apply { onGesture(center, Offset.Zero, 2f, box) }
        val drag = OneFingerDrag(zoom, slop, box)
        drag.onMove(center, Offset(-400f, 0f))
        drag.onMove(center, Offset(-400f, 0f))
        assertEquals(DragOwner.Image, drag.owner)
        assertOffset(Offset(-500f, 0f), zoom.offset)
    }

    @Test fun dragging_further_out_from_the_edge_hands_the_drag_to_the_pager() {
        val zoom = zoomedAtRightEdge()
        val drag = OneFingerDrag(zoom, slop, box)
        drag.onMove(center, Offset(-30f, 5f))
        assertEquals(DragOwner.Pager, drag.owner)
        drag.onMove(center, Offset(-200f, 50f))
        assertOffset(Offset(-500f, 0f), zoom.offset)
    }

    @Test fun dragging_back_in_from_the_edge_pans() {
        val zoom = zoomedAtRightEdge()
        val drag = OneFingerDrag(zoom, slop, box)
        drag.onMove(center, Offset(30f, 0f))
        assertEquals(DragOwner.Image, drag.owner)
        assertOffset(Offset(-470f, 0f), zoom.offset)
    }

    @Test fun a_mostly_vertical_drag_from_the_edge_pans_and_passes_the_vertical_rest_on() {
        val zoom = zoomedAtRightEdge()
        val drag = OneFingerDrag(zoom, slop, box)
        drag.onMove(center, Offset(-5f, -30f))
        assertEquals(DragOwner.Image, drag.owner)
        assertOffset(Offset(0f, -100f), drag.onMove(center, Offset(0f, -1070f)))
        assertOffset(Offset(-500f, -1000f), zoom.offset)
    }

    @Test fun the_left_edge_hands_off_a_drag_to_the_right() {
        val zoom = ZoomState().apply {
            onGesture(center, Offset.Zero, 2f, box)
            onGesture(center, Offset(5000f, 0f), 1f, box)
        }
        val drag = OneFingerDrag(zoom, slop, box)
        drag.onMove(center, Offset(30f, 0f))
        assertEquals(DragOwner.Pager, drag.owner)
    }

    @Test fun an_unzoomed_image_never_hands_off_and_is_left_untouched() {
        val zoom = ZoomState()
        assertFalse(zoom.isAtEdgeToward(Offset(-30f, 0f), box))
        assertFalse(zoom.isAtEdgeToward(Offset(30f, 0f), box))
    }

    @Test fun a_pinch_claims_the_drag_for_the_image() {
        val zoom = zoomedAtRightEdge()
        val drag = OneFingerDrag(zoom, slop, box)
        drag.claim()
        drag.onMove(center, Offset(-30f, 0f))
        assertEquals(DragOwner.Image, drag.owner)
    }

    @Test fun reset_returns_to_scale_1() {
        val zoom = zoomedAtRightEdge()
        zoom.reset()
        assertEquals(1f, zoom.scale)
        assertOffset(Offset.Zero, zoom.offset)
        assertFalse(zoom.isZoomed)
    }

    @Test fun returning_to_scale_1_resets_offset() {
        val zoom = ZoomState()
        zoom.onGesture(Offset(900f, 1900f), Offset(100f, 100f), 3f, box)
        assertTrue(zoom.offset.getDistance() > 1f)
        zoom.onGesture(center, Offset.Zero, 1f / 3f, box)
        assertEquals(1f, zoom.scale)
        assertOffset(Offset.Zero, zoom.offset)
    }
}
