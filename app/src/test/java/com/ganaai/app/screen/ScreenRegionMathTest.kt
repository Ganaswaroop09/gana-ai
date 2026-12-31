package com.ganaai.app.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the pure-JVM screen selection geometry. No device or Android SDK needed.
 */
class ScreenRegionMathTest {

    @Test
    fun dragRectangleKeepsCornersInOrder() {
        val region = ScreenRegionMath.fromDragPoints(0.2f, 0.3f, 0.6f, 0.7f, SelectionMode.RECTANGLE)
        assertEquals(0.2, region.left.toDouble(), 0.0001)
        assertEquals(0.3, region.top.toDouble(), 0.0001)
        assertEquals(0.6, region.right.toDouble(), 0.0001)
        assertEquals(0.7, region.bottom.toDouble(), 0.0001)
    }

    @Test
    fun dragRectangleIsDirectionIndependent() {
        val forward = ScreenRegionMath.fromDragPoints(0.2f, 0.3f, 0.6f, 0.7f, SelectionMode.RECTANGLE)
        val backward = ScreenRegionMath.fromDragPoints(0.6f, 0.7f, 0.2f, 0.3f, SelectionMode.RECTANGLE)
        assertEquals(forward, backward)
    }

    @Test
    fun tinyDragIsExpandedToTheMinimumSpan() {
        val region = ScreenRegionMath.fromDragPoints(0.5f, 0.5f, 0.5f, 0.5f, SelectionMode.RECTANGLE)
        assertTrue(region.width >= ScreenRegionMath.MIN_REGION_SIZE - 0.0001f)
        assertTrue(region.height >= ScreenRegionMath.MIN_REGION_SIZE - 0.0001f)
        assertTrue(region.left >= 0f && region.right <= 1f)
        assertTrue(region.top >= 0f && region.bottom <= 1f)
    }

    @Test
    fun emptyStrokeFallsBackToTheCentreRegion() {
        val region = ScreenRegionMath.fromStrokePoints(emptyList(), emptyList())
        assertEquals(NormalizedRegion(0.25f, 0.25f, 0.75f, 0.65f), region)
    }

    @Test
    fun pixelCropScalesWithTheBitmap() {
        val region = NormalizedRegion(0f, 0f, 0.5f, 0.5f)
        val crop = ScreenRegionMath.toPixelCropRect(region, bitmapWidth = 1000, bitmapHeight = 2000)
        assertEquals(0, crop.x)
        assertEquals(0, crop.y)
        assertEquals(500, crop.width)
        assertEquals(1000, crop.height)
    }

    @Test
    fun pixelCropStaysInsideAZeroSizedBitmap() {
        val crop = ScreenRegionMath.toPixelCropRect(
            NormalizedRegion(0.4f, 0.4f, 0.6f, 0.6f),
            bitmapWidth = 0,
            bitmapHeight = 0,
        )
        assertTrue(crop.width >= 1)
        assertTrue(crop.height >= 1)
        assertTrue(crop.x >= 0)
        assertTrue(crop.y >= 0)
    }
}
