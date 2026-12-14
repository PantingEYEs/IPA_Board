package com.example.ipa_board

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitLayoutGeometryTest {
    private fun row(vararg weights: Int) = RowLayout(1f, weights.map { KeySlot(it.toFloat()) })

    private fun page(
        layers: List<SplitLayer>,
        rows: List<RowLayout> = listOf(row(1, 1, 1)),
        background: SplitLayer = SplitLayer(SplitPosition.CENTER, snap = false)
    ) = KeyboardLayout("page", rows, split = SplitLayoutConfig(background = background, layers = layers))

    private fun assertRegions(regions: List<SplitKeyRegion>, vararg expected: Triple<Int, Int, Int>) {
        assertEquals(expected.map { it.first }, regions.map { it.column })
        regions.zip(expected.asList()).forEach { (region, bounds) ->
            assertEquals(bounds.second.toDouble(), region.left, 1e-8)
            assertEquals(bounds.third.toDouble(), region.right, 1e-8)
        }
    }

    @Test fun perPageDefaultsActivationAndLayerCount() {
        val initial = SplitLayoutConfig()
        assertFalse(initial.isActive(1024.0))
        val enabled = initial.copy(enabled = true)
        assertFalse(enabled.isActive(599.9))
        assertTrue(enabled.isActive(600.0))
        assertTrue(enabled.copy(thresholdDp = 512.0).isActive(540.0))
        assertEquals(listOf(SplitPosition.LEFT, SplitPosition.RIGHT), initial.layers.map { it.position })
        val empty = enabled.copy(layers = emptyList())
        assertTrue(SplitLayoutGeometry.keys(page(empty.layers), 800.0, 360.0).isEmpty())
        val first = empty.addLayer()
        assertEquals(SplitPosition.LEFT, first.layers.single().position)
        for ((last, next) in listOf(
            SplitPosition.LEFT to SplitPosition.RIGHT, SplitPosition.CENTER to SplitPosition.CENTER,
            SplitPosition.RIGHT to SplitPosition.LEFT
        )) {
            val pair = first.copy(layers = listOf(SplitLayer(last))).addLayer()
            assertEquals(listOf(last, next), pair.layers.map { it.position })
            assertEquals(pair, pair.addLayer())
        }
    }

    @Test fun eachPositionPreservesItsSourceAnchorAndFixedCropWidthOnResize() {
        val layer = SplitLayer(SplitPosition.CENTER).withCrop(-60.0, 400.0, 400.0)
        assertEquals(SplitSpan(-102.5, 357.5), layer.cropRange(300.0))
        val left = layer.withPosition(SplitPosition.LEFT, 400.0)
        val right = layer.withPosition(SplitPosition.RIGHT, 400.0)
        assertEquals(SplitSpan(-60.0, 400.0), left.cropRange(400.0))
        assertEquals(SplitSpan(-60.0, 400.0), right.cropRange(400.0))
        assertEquals(SplitSpan(-45.0, 415.0), left.cropRange(300.0))
        assertEquals(SplitSpan(-160.0, 300.0), right.cropRange(300.0))
        assertEquals(SplitSpan(0.0, 300.0), layer.copy(crop = null).cropRange(300.0))
    }

    @Test fun cropReflowsShortPieceOnlyAcrossRealKeyArea() {
        val cropped = SplitLayer(widthDp = 210.0).withCrop(45.0, 150.0, 210.0)
        val layout = page(listOf(cropped), listOf(row(60, 60, 90)))
        assertRegions(SplitLayoutGeometry.keys(layout, 400.0, 330.0), Triple(1, 0, 70), Triple(2, 70, 105))
        assertRegions(SplitLayoutGeometry.keys(layout, 400.0, 330.0, oneThirdRule = false),
            Triple(0, 0, 15), Triple(1, 15, 75), Triple(2, 75, 105))
        val full = SplitLayer(widthDp = 210.0).withCrop(-25.0, 132.0, 210.0)
        assertRegions(SplitLayoutGeometry.keys(page(listOf(full), layout.rows), 400.0, 330.0),
            Triple(0, 25, 91), Triple(1, 91, 157))
    }

    private fun overlap(topLeft: Int, topWidth: Int): KeyboardLayout {
        val bottom = SplitLayer(widthDp = 270.0)
        val top = SplitLayer(widthDp = topWidth.toDouble()).withCrop(
            -topLeft.toDouble(), topWidth.toDouble(), topWidth.toDouble()
        )
        return page(listOf(bottom, top))
    }

    @Test fun twoSmallFragmentsAreHiddenAndRefilledOnTheirOwnSides() {
        val layout = overlap(110, 50)
        val regions = SplitLayoutGeometry.keys(layout, 270.0, 100.0)
        assertRegions(regions.filter { it.layer == 1 }, Triple(0, 0, 110), Triple(2, 160, 270))
        assertEquals(110.0, regions.first { it.layer == 2 }.left, 1e-8)
        assertEquals(160.0, regions.last { it.layer == 2 }.right, 1e-8)
        assertRegions(SplitLayoutGeometry.keys(layout, 270.0, 100.0, oneThirdRule = false)
            .filter { it.layer == 1 }, Triple(0, 0, 90), Triple(1, 90, 110), Triple(1, 160, 180),
            Triple(2, 180, 270))
    }

    @Test fun exactThirdSurvivesIndependentlyOfTheOtherSide() {
        val leftOnly = SplitLayoutGeometry.keys(overlap(120, 40), 270.0, 100.0).filter { it.layer == 1 }
        assertRegions(leftOnly, Triple(0, 0, 90), Triple(1, 90, 120), Triple(2, 160, 270))
        val both = SplitLayoutGeometry.keys(overlap(120, 30), 270.0, 100.0).filter { it.layer == 1 }
        assertRegions(both, Triple(0, 0, 90), Triple(1, 90, 120), Triple(1, 150, 180), Triple(2, 180, 270))
    }

    @Test fun noSurvivorOnOneSideLeavesItEmptyWithoutMovingOppositeSide() {
        val layout = overlap(20, 40)
        assertRegions(SplitLayoutGeometry.keys(layout, 270.0, 100.0).filter { it.layer == 1 },
            Triple(0, 60, 90), Triple(1, 90, 180), Triple(2, 180, 270))
    }

    @Test fun topRowsWithNoRetainedKeyDoNotOccludeLowerRows() {
        val top = SplitLayer(widthDp = 180.0).withCrop(75.0, 105.0, 180.0)
        // The upper first row contains only two slivers. In the second row, one complete key
        // survives. All bindings are empty; the upper key's cell still owns its area.
        val layout = page(listOf(SplitLayer(widthDp = 180.0), top), listOf(row(1, 1), row(75, 30, 75)))
        val regions = SplitLayoutGeometry.keys(layout, 360.0, 360.0)
        assertRegions(regions.filter { it.layer == 1 && it.row == 0 }, Triple(0, 0, 90), Triple(1, 90, 180))
        assertTrue(regions.none { it.layer == 2 && it.row == 0 })
        assertRegions(regions.filter { it.layer == 2 && it.row == 1 }, Triple(1, 0, 30))
        assertRegions(regions.filter { it.layer == 1 && it.row == 1 },
            Triple(0, 30, 75), Triple(1, 75, 105), Triple(2, 105, 180))
    }

    @Test fun backgroundPositionsChildrenAndClipsOverflowWithoutASecondReflow() {
        val background = SplitLayer(SplitPosition.RIGHT, snap = false).withCrop(120.0, 270.0, 300.0)
        val layer = SplitLayer(SplitPosition.CENTER, widthDp = 270.0)
        val layout = page(listOf(layer), background = background)
        assertRegions(SplitLayoutGeometry.keys(layout, 300.0, 100.0),
            Triple(0, 150, 180), Triple(1, 180, 270), Triple(2, 270, 300))
        val padded = SplitLayer(widthDp = 100.0).withCrop(-20.0, 80.0, 100.0)
        assertRegions(SplitLayoutGeometry.keys(page(listOf(padded), listOf(row(1)), background), 300.0, 100.0),
            Triple(0, 170, 250))
        val outside = padded.withCrop(125.0, 190.0, 100.0)
        assertTrue(SplitLayoutGeometry.keys(page(listOf(outside), background = background), 300.0, 100.0).isEmpty())
    }

    @Test fun swappingOrderChangesWhichUnboundKeysOwnTheOverlap() {
        val layout = overlap(110, 50)
        val swapped = layout.copy(split = layout.split.copy(layers = layout.split.layers.reversed()))
        val regions = SplitLayoutGeometry.keys(swapped, 270.0, 100.0)
        assertTrue(regions.all { it.layer == 2 })
        assertRegions(regions, Triple(0, 0, 90), Triple(1, 90, 180), Triple(2, 180, 270))
    }

    @Test fun snapUsesPeriodicUnionOfWeightedRowsAndNeverCrossesOtherHandle() {
        val layout = page(emptyList(), listOf(row(20, 30, 50), row(35, 65)))
        fun snap(x: Double, leftOf: Double? = null, rightOf: Double? = null) =
            SplitLayoutGeometry.snap(layout, 100.0, x, leftOf, rightOf)
        assertEquals(135.0, snap(136.0), 1e-8)
        assertEquals(-65.0, snap(-64.0), 1e-8)
        assertEquals(120.0, snap(118.0), 1e-8)
        assertEquals(150.0, snap(174.0), 1e-8)
        assertEquals(135.0, snap(145.0, leftOf = 150.0), 1e-8)
        assertEquals(150.0, snap(-200.0, rightOf = 135.0), 1e-8)
    }
}
