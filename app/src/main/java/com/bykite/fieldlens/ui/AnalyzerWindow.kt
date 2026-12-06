package com.bykite.fieldlens.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bykite.fieldlens.FieldLensStore
import com.bykite.fieldlens.rfengine.PolarSample
import com.bykite.fieldlens.rfengine.SmithPoint
import com.pico.spatial.ui.design.Text
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

@Composable
fun AnalyzerWindow(modifier: Modifier = Modifier) {
    val state by FieldLensStore.uiState.collectAsState()
    val res = state.result
    val m = res.metrics

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(FieldColors.CanvasBg)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "极坐标切面 & Smith 阻抗分析仪",
                    color = FieldColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "E/H 双主平面方向图与有源扫描反射系数 Γ(f)",
                    color = FieldColors.TextSecondary,
                    fontSize = 12.sp,
                )
            }
            Text(
                text = "${"%.2f".format(state.params.frequencyGhz)} GHz",
                color = FieldColors.CyanPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // Top Card: Dual-Cut Polar Radiation Pattern
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1.08f)
                .clip(RoundedCornerShape(16.dp))
                .background(FieldColors.CardSurface)
                .border(1.dp, FieldColors.BorderHairline, RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "极坐标辐射方向图 (0 ~ -30 dB)",
                    color = FieldColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("━ E面 (青)", color = FieldColors.CyanPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text("━ H面 (金)", color = FieldColors.AmberAccent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text("┅ -3dB", color = FieldColors.MagentaPeak, fontSize = 12.sp)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(FieldColors.CardSubtle)
                    .padding(10.dp),
            ) {
                PolarPlotCanvas(
                    eCut = res.ePlaneCut,
                    hCut = res.hPlaneCut,
                    dynamicRangeDb = state.params.dynamicRangeDb,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Bottom Card: Smith Chart + Active Impedance Telemetry
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.92f)
                .clip(RoundedCornerShape(16.dp))
                .background(FieldColors.CardSurface)
                .border(1.dp, FieldColors.BorderHairline, RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Smith 阻抗圆图 (50 Ω 归一化)",
                    color = FieldColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "S11 ${"%.1f".format(m.activeS11Db)} dB · VSWR ${"%.2f".format(m.activeVswr)}",
                    color = if (m.activeVswr <= 2.0f) FieldColors.EmeraldOk else FieldColors.CoralAlert,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                        .background(FieldColors.CardSubtle)
                        .padding(8.dp),
                ) {
                    SmithChartCanvas(
                        points = res.smithCurve,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                Column(
                    modifier = Modifier.width(166.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CompactStatRow("方向性系数 D₀", "${"%.2f".format(m.directivityDbi)} dBi", FieldColors.CyanPrimary)
                    CompactStatRow("前后比 F/B", "${"%.1f".format(m.frontToBackDb)} dB", FieldColors.TextPrimary)
                    CompactStatRow("E面 HPBW", "${"%.1f".format(m.hpbwEPlaneDeg)}°", FieldColors.CyanPrimary)
                    CompactStatRow("H面 HPBW", "${"%.1f".format(m.hpbwHPlaneDeg)}°", FieldColors.AmberAccent)
                    CompactStatRow(
                        "有源回损 S11",
                        "${"%.1f".format(m.activeS11Db)} dB",
                        if (m.activeS11Db <= -10f) FieldColors.EmeraldOk else FieldColors.CoralAlert,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactStatRow(label: String, value: String, accent: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(FieldColors.CardSubtle)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, color = FieldColors.TextSecondary, fontSize = 12.sp)
        Text(text = value, color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PolarPlotCanvas(
    eCut: List<PolarSample>,
    hCut: List<PolarSample>,
    dynamicRangeDb: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val radius = min(size.width, size.height) * 0.46f
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val center = Offset(cx, cy)

        // Concentric dB rings (0, -10, -20, -30 dB)
        val gridColor = Color(0x3394A3B8)
        for (i in 1..3) {
            drawCircle(
                color = gridColor,
                radius = radius * (i / 3f),
                center = center,
                style = Stroke(width = 1.2f),
            )
        }
        // -3 dB HPBW dashed reference circle
        val r3db = ((dynamicRangeDb - 3f) / dynamicRangeDb).coerceIn(0.1f, 0.98f) * radius
        drawCircle(
            color = FieldColors.MagentaPeak.copy(alpha = 0.55f),
            radius = r3db,
            center = center,
            style = Stroke(
                width = 1.6f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
            ),
        )

        // Radial spokes every 30 deg
        for (deg in 0 until 360 step 30) {
            val rad = (deg - 90.0) * PI / 180.0
            val ex = cx + (radius * cos(rad)).toFloat()
            val ey = cy + (radius * sin(rad)).toFloat()
            drawLine(color = gridColor, start = center, end = Offset(ex, ey), strokeWidth = 1f)
        }

        fun drawCut(samples: List<PolarSample>, strokeColor: Color, fillAlpha: Float) {
            if (samples.size < 3) return
            val path = Path()
            samples.forEachIndexed { idx, s ->
                val norm = ((s.relativeDb + dynamicRangeDb) / dynamicRangeDb).coerceIn(0.02f, 1f)
                val r = norm * radius
                val rad = (s.angleDeg - 90.0) * PI / 180.0
                val px = cx + (r * cos(rad)).toFloat()
                val py = cy + (r * sin(rad)).toFloat()
                if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            drawPath(path = path, color = strokeColor.copy(alpha = fillAlpha))
            drawPath(path = path, color = strokeColor, style = Stroke(width = 2.6f))
        }

        drawCut(hCut, FieldColors.AmberAccent, 0.10f)
        drawCut(eCut, FieldColors.CyanPrimary, 0.16f)
    }
}

@Composable
private fun SmithChartCanvas(
    points: List<SmithPoint>,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val radius = min(size.width, size.height) * 0.46f
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val center = Offset(cx, cy)
        val gridColor = Color(0x3894A3B8)

        // Outer |Gamma| = 1 circle & real axis
        drawCircle(color = Color(0x6694A3B8), radius = radius, center = center, style = Stroke(1.6f))
        drawLine(
            color = gridColor,
            start = Offset(cx - radius, cy),
            end = Offset(cx + radius, cy),
            strokeWidth = 1.2f,
        )

        // Constant resistance circles r = 0.2, 0.5, 1.0, 2.0, 5.0
        for (rVal in floatArrayOf(0.2f, 0.5f, 1.0f, 2.0f, 5.0f)) {
            val cr = radius / (1f + rVal)
            val ccx = cx + radius * (rVal / (1f + rVal))
            drawCircle(
                color = if (rVal == 1.0f) Color(0x6638BDF8) else gridColor,
                radius = cr,
                center = Offset(ccx, cy),
                style = Stroke(width = if (rVal == 1.0f) 1.5f else 1.0f),
            )
        }

        // VSWR = 2.0 reference circle (|Gamma| = 1/3)
        drawCircle(
            color = FieldColors.EmeraldOk.copy(alpha = 0.45f),
            radius = radius * (1f / 3f),
            center = center,
            style = Stroke(
                width = 1.4f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f),
            ),
        )

        // Plot live frequency-sweep impedance curve
        if (points.size >= 2) {
            val path = Path()
            points.forEachIndexed { idx, p ->
                val px = cx + p.gammaReal.coerceIn(-1f, 1f) * radius
                val py = cy - p.gammaImag.coerceIn(-1f, 1f) * radius
                if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(path = path, color = FieldColors.CyanPrimary, style = Stroke(width = 3.0f))

            // Highlight center-frequency operating point
            val centerPt = points.minByOrNull { kotlin.math.abs(it.freqOffsetRatio) }
            if (centerPt != null) {
                val ox = cx + centerPt.gammaReal.coerceIn(-1f, 1f) * radius
                val oy = cy - centerPt.gammaImag.coerceIn(-1f, 1f) * radius
                val dotColor = if (centerPt.vswr <= 2.0f) FieldColors.EmeraldOk else FieldColors.CoralAlert
                drawCircle(color = dotColor.copy(alpha = 0.28f), radius = 12f, center = Offset(ox, oy))
                drawCircle(color = dotColor, radius = 6f, center = Offset(ox, oy))
            }
        }
    }
}
