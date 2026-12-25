package com.lattice.features.insights

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.lattice.core.data.insights.Span
import com.lattice.core.data.insights.TrendPoint
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlinx.datetime.LocalDate

@OptIn(ExperimentalTestApi::class)
class TrendChartTest {
    private fun around(p25: Double, p75: Double) = listOf(
        TrendPoint(LocalDate(2026, 1, 1), null, null, null),
        TrendPoint(LocalDate(2026, 2, 1), 0.0, p25, p75),
        TrendPoint(LocalDate(2026, 3, 1), null, null, null),
    )

    /** A period with empty neighbours still shows its middle-half band, not only its mean (#122). */
    @Test fun aLonePeriodShowsItsSpread() = runComposeUiTest {
        var points by mutableStateOf(around(0.0, 0.0))
        setContent { LatticeTheme { Box(Modifier.size(360.dp, 260.dp)) { TrendChart(Span.YEAR, points) } } }
        fun pixels() = onRoot().captureToImage().toPixelMap().let { m -> List(m.width * m.height) { m[it % m.width, it / m.width] } }
        val flat = pixels()
        points = around(-0.5, 0.5)
        waitForIdle()
        assertNotEquals(flat, pixels(), "the band from p25 to p75 is drawn")
    }
}
