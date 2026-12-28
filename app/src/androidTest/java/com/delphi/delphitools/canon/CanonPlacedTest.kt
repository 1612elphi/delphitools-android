package com.delphi.delphitools.canon

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CanonPlacedTest {
    @get:Rule
    val rule = createComposeRule()

    private fun placedAt(placement: CanonDimensionPlacement): Offset {
        lateinit var parent: LayoutCoordinates
        lateinit var child: LayoutCoordinates
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.requiredSize(100.dp).onPlaced { parent = it }) {
                    Box(Modifier.canonPlaced(placement).onPlaced { child = it })
                }
            }
        }
        rule.waitForIdle()
        return parent.localPositionOf(child, Offset.Zero)
    }

    @Test
    fun smallerThanParent() =
        assertEquals(Offset(20f, 30f), placedAt(CanonDimensionPlacement(Offset(40f, 40f), Size(40f, 20f))))

    @Test
    fun largerThanParent() =
        assertEquals(Offset(-10f, -40f), placedAt(CanonDimensionPlacement(Offset(50f, 50f), Size(120f, 180f))))
}
