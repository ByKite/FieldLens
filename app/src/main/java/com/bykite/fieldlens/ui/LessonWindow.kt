package com.bykite.fieldlens.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bykite.fieldlens.*
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.bykite.fieldlens.rfengine.*
import kotlin.math.*

private fun Float.level() = if (this <= -60f) "≤−60" else fmt(2)

internal fun Float.powerRatio() = 10f.pow(this / 10f)

internal fun Float.powerLabel(): String {
    val pct = powerRatio() * 100
    return when {
        pct < .01f -> "<0.01%"
        pct < 1f -> pct.fmt(2) + "%"
        pct < 10f -> pct.fmt() + "%"
        else -> pct.fmt(0) + "%"
    }
}

internal fun FieldLensUiState.lessonMessage(): String {
    val r = result.lesson ?: return ""
    val old = comparisonReading?.lesson
    return when {
        r.passed && old != null -> "达标！多余信号从 ${old.outsideDb.powerLabel()} 降到 ${r.outsideDb.powerLabel()}"
        r.passed -> "达标！多余信号变弱，主束变宽"
        r.outsideDb <= -9f && result.metrics.hpbwEPlaneDeg > 31 -> "多余信号够弱了，但主束太宽"
        params.windowFunction == WindowFunction.CHEBYSHEV -> "切回均匀加权，比较主束宽度"
        params.spacingLambda > .67f && lessonPlaying -> "收紧天线间距，观察多余的一束"
        params.spacingLambda > .67f -> "点蓝色把手，压低多余的信号"
        params.spacingLambda == .67f && !sectionOpen && !lessonPlaying -> "点橙色菱形，剖开跑偏的信号"
        params.spacingLambda == .67f && lessonPlaying -> "圆圈只剩 ${r.probeDb.powerLabel()}，别处仍有 ${r.outsideDb.powerLabel()}"
        lessonPlaying -> "继续收紧，观察菱形方向"
        else -> "再点蓝色把手，继续收紧天线"
    }
}

@Composable
internal fun LessonControls(state: FieldLensUiState, modifier: Modifier) {
    val p = state.params
    val d = p.spacingLambda
    val r = checkNotNull(state.result.lesson)
    val tapered = p.windowFunction == WindowFunction.CHEBYSHEV
    Panel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = gap) {
            Label("FieldLens", Ink.white, 34.sp, Modifier.weight(1f), strong = true)
            Label("空间实验   /   01", Ink.cyan, Type.body)
            Key("工作台") { FieldLensStore.switchLab() }
        }
        Spacer(Modifier.height(10.dp))
        Label(when {
            r.passed -> "多余信号压下去了"
            tapered -> "边缘减弱有用吗？"
            d == .67f -> "圆圈暗了，就成功了吗？"
            d < .67f -> "还能再弱一些吗？"
            else -> "为什么多了一束信号？"
        }, Ink.white, 40.sp, strong = true)
        Label(when {
            r.passed -> "代价是主束变宽，信号没那么集中了。"
            d == .67f && !tapered -> "四列信号在圆圈处抵消，别处仍然很强。"
            else -> "只想发给蓝色三角，白色圆圈也收到了。"
        }, Ink.soft, Type.section)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = gap) {
            Key(if (state.lessonPlaying) "停止演示" else "自动演示", Modifier.weight(1f).height(64.dp),
                primary = true) { FieldLensStore.toggleLessonTour() }
            Key(if (state.sectionOpen) "收起剖面" else "查看最强方向", Modifier.weight(1f).height(64.dp),
                active = state.sectionOpen) { FieldLensStore.toggleSection() }
        }
        Spacer(Modifier.height(8.dp))
        Column(Modifier.fillMaxWidth().background(Ink.canvas, wellShape).padding(18.dp), gap) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("4 × 4   /   5.80 GHz", Ink.soft, Type.section, Modifier.weight(1f))
                Label("${(51.688f * d).fmt(2)} mm", Ink.cyan, Type.section, mono = true)
            }
            ProbeWaves(r, Modifier.fillMaxWidth().height(124.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Label("四列信号  ·  一个周期", Ink.cyan, Type.body)
                Label("○  合成功率  ${r.probeDb.powerLabel()}", Ink.amber, Type.body, strong = true)
            }
            ScaleControl("阵元间距", d, .50f.. .90f, .01f, null, hint = "点按分步 · 拖动微调") {
                FieldLensStore.setLessonSpacing(it)
            }
            Row(horizontalArrangement = gap) {
                for (s in listOf(.90f, .67f, .50f)) {
                    Key("${s.fmt(2)} λ", Modifier.weight(1f), active = abs(d - s) < .001f) {
                        FieldLensStore.setLessonSpacing(s)
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Label(when {
            state.lessonPlaying -> "演示中   ${d.fmt(2)} λ   ·   拖动把手随时接管"
            r.passed && d == .50f -> "再点把手重来，或拖动找临界间距"
            r.passed -> "拖动把手，找出刚好达标的间距"
            tapered && d == .50f -> "点蓝色把手重来，或切回均匀加权"
            tapered -> "边缘天线变弱，主束会怎样？"
            d > .67f -> "① 点蓝色把手，让天线靠近"
            d == .67f && !state.sectionOpen -> "② 点橙色菱形，查看剖面"
            else -> "③ 再点把手，比较前后两次读数"
        }, Ink.cyan, Type.section, strong = true)
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = gap) {
            Label("边缘减弱", Ink.white, Type.section, Modifier.weight(1f))
            Key(if (tapered) "切比雪夫  ·  开" else "切比雪夫  ·  关", active = tapered) {
                FieldLensStore.toggleLessonWindow()
            }
            val navigator = LocalSpatialNavigator.current
            Key("原理", active = Instrument.LAB.mounted) { Instrument.LAB.toggle(navigator) }
        }
        Rule()
        Label(when {
            r.passed && state.comparisonReading != null -> "选 0.67λ 还是 ${d.fmt(2)}λ？哪组主束更宽？"
            r.passed -> "切换边缘加权，主束还够窄吗？"
            tapered && d == .90f -> "只改权重，两个方向仍然几乎一样强。"
            tapered -> "切回均匀加权，再比较主束的宽度。"
            d > .70f -> "先收至 0.67 λ，看圆圈里的信号去哪了。"
            else -> "圆圈剩 ${r.probeDb.powerLabel()}，检查区最强仍有 ${r.outsideDb.powerLabel()}。"
        }, Ink.soft, Type.section, lines = 2)
    }
}

internal fun probeCycle(c: FloatArray): Array<FloatArray> {
    val samples = Array(5) { FloatArray(81) }
    // One RF cycle, common phase reference and vertical scale for all five traces.
    for (j in 0..80) {
        val t = j * PI / 40
        for (i in 0..3) {
            samples[i][j] = (c[2*i]*cos(t) - c[2*i+1]*sin(t)).toFloat()
            samples[4][j] += samples[i][j]
        }
    }
    return samples
}

@Composable
private fun ProbeWaves(r: LessonReading, modifier: Modifier) {
    val waves = remember(r.probeColumns) { probeCycle(r.probeColumns) }
    Canvas(modifier) {
        for (i in waves.indices) {
            val total = i == 4
            val x = if (total) size.width*.56f else 0f
            val y = if (total) center.y else size.height*(i+.5f)/4
            val w = size.width*.44f
            drawLine(Ink.grid, Offset(x,y), Offset(x+w,y), 2f)
            val wave = Path()
            for ((j, v) in waves[i].withIndex()) {
                val py = y - size.height*.31f*v
                if (j == 0) wave.moveTo(x,py) else wave.lineTo(x+w*j/80,py)
            }
            drawPath(wave, if (total) Ink.amber else Ink.cyan, style = Stroke(if (total) 5.dp.toPx() else 3.dp.toPx()))
        }
        for (sign in listOf(-1,1)) {
            val y = center.y + sign*6.dp.toPx()
            drawLine(Ink.white, Offset(size.width*.47f,y), Offset(size.width*.53f,y), 4.dp.toPx())
        }
    }
}

@Composable
internal fun LessonAnalyzer(state: FieldLensUiState, modifier: Modifier) {
    val result = state.result
    val r = checkNotNull(result.lesson)
    val m = result.metrics
    val ok = r.passed
    Panel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = gap) {
            Label(if (state.sectionOpen) "沿最强方向剖开" else "上半球方向图", Ink.white,
                Type.title, Modifier.weight(1f), strong = true)
            Key(if (state.sectionOpen) "全景" else "剖面", active = state.sectionOpen) { FieldLensStore.toggleSection() }
        }
        Label("以 △ 目标方向的功率为 100%", Ink.soft, Type.body)
        Box(Modifier.fillMaxWidth().weight(1f).background(Ink.canvas, wellShape), contentAlignment = Alignment.Center) {
            if (state.sectionOpen) LessonPlot(r) else Hemisphere(result)
        }
        Label(if (state.sectionOpen) "横轴为偏离目标的角度，橙色为检查区" else "虚线外为检查区，偏离目标至少 45°",
            Ink.soft, Type.label)
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = gap) {
            Level("○  固定测点", r.probeDb, Ink.white)
            Level("◆  区内最强", r.outsideDb, if (r.outsideDb <= -9f) Ink.pass else Ink.amber)
        }
        Rule()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("主束宽度  ${m.hpbwEPlaneDeg.fmt()}°", Ink.white, Type.section, Modifier.weight(1f))
            Label(if (m.hasGratingLobe) "有栅瓣" else "无栅瓣中心", if (m.hasGratingLobe) Ink.amber else Ink.soft, Type.body)
        }
        val old = state.comparisonReading
        if (old != null && old.params != state.params) {
            val baseline = if (state.sectionOpen && ok) "白色轮廓" else "对照"
            val ref = old.lesson!!
            Label("$baseline 0.67λ   ○ ${ref.probeDb.level()}    ◆ ${ref.outsideDb.level()} dB    ${old.metrics.hpbwEPlaneDeg.fmt()}°",
                Ink.soft, Type.label)
        }
        Label(if (ok) "达标   ·   检查区与主束宽度均合格" else "要求   ≤ 12.6% (−9 dB)   /   ≤ 31°   /   无栅瓣",
            if (ok) Ink.pass else Ink.soft, Type.body, strong = true)
        Label("模拟远场   ·   电平相对目标   ·   非实测", Ink.muted, Type.small)
    }
}

@Composable
private fun RowScope.Level(title: String, value: Float, color: Color) {
    Column(Modifier.weight(1f).background(Ink.surface, wellShape).padding(14.dp)) {
        Label(title, color, Type.body)
        Label(value.powerLabel(), color, 38.sp, mono = true, strong = true)
        Box(Modifier.fillMaxWidth().height(7.dp).background(Ink.canvas)) {
            Spacer(Modifier.fillMaxHeight().fillMaxWidth(value.powerRatio().coerceIn(0f,1f)).background(color))
        }
        Label("${value.level()} dB", Ink.soft, Type.body, mono = true)
    }
}

// Direction coordinates depend on the grid, not on antenna spacing.
internal class HemisphereProjection(private val cols: Int, rows: Int) {
    val n = 224
    private val offsets = IntArray(n*n) { -1 }
    private val xWeight = FloatArray(n*n)
    private val yWeight = FloatArray(n*n)

    init {
        for (i in offsets.indices) {
            val x = (2f*(i%n)+1f)/n - 1f
            val z = (2f*(i/n)+1f)/n - 1f
            val d = hypot(x,z)
            if (d > 1f) continue
            val row = asin(d) / PI.toFloat() * (rows-1)
            val col = ((atan2(z,x) / (2*PI) + 1.0) % 1.0).toFloat() * (cols-1)
            val j = col.toInt().coerceAtMost(cols-2)
            val k = row.toInt()
            offsets[i] = (k * cols + j)*2
            xWeight[i] = col-j
            yWeight[i] = row-k
        }
    }

    fun pixels(uv: FloatArray, colors: IntArray): IntArray {
        val pixels = IntArray(n*n)
        for (i in pixels.indices) {
            val a = offsets[i]
            if (a < 0) continue
            val b = a+cols*2
            val lo = uv[a]+(uv[a+2]-uv[a])*xWeight[i]
            val hi = uv[b]+(uv[b+2]-uv[b])*xWeight[i]
            val value = lo+(hi-lo)*yWeight[i]
            pixels[i] = colors[(value*256).toInt().coerceIn(0,255)]
        }
        return pixels
    }
}

@Composable
private fun Hemisphere(result: SimulationResult) {
    val r = result.lesson!!
    val mesh = result.mesh
    val projection = remember(mesh.columns, mesh.vertexCount) {
        HemisphereProjection(mesh.columns, mesh.vertexCount/mesh.columns)
    }
    val colors = remember { IntArray(spectrum.size) { spectrum[it].toArgb() } }
    val image = remember(mesh) {
        android.graphics.Bitmap.createBitmap(projection.pixels(mesh.uvs,colors),
            projection.n,projection.n,android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    Canvas(Modifier.fillMaxSize().padding(12.dp)) {
        val radius = size.minDimension / 2
        drawImage(image, dstOffset = androidx.compose.ui.unit.IntOffset((center.x-radius).roundToInt(),(center.y-radius).roundToInt()),
            dstSize = androidx.compose.ui.unit.IntSize((2*radius).roundToInt(), (2*radius).roundToInt()))
        val t = r.target
        val h = hypot(t[0],t[2])
        val boundary = Path()
        for (i in 0..120) {
            val a = i*PI/60
            val u = (t[0] + (cos(a)*t[1]*t[0]-sin(a)*t[2])/h)/sqrt(2.0)
            val v = (t[2] + (cos(a)*t[1]*t[2]+sin(a)*t[0])/h)/sqrt(2.0)
            val p = center + Offset(u.toFloat(),v.toFloat())*radius
            if (i==0) boundary.moveTo(p.x,p.y) else boundary.lineTo(p.x,p.y)
        }
        drawPath(boundary, Ink.white, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f,7f))))
        fun pos(dir: FloatArray) = center + Offset(dir[0], dir[2])*radius
        val target = pos(t)
        val marker = Path().apply {
            moveTo(target.x, target.y-14.dp.toPx())
            lineTo(target.x+12.dp.toPx(),target.y+9.dp.toPx())
            lineTo(target.x-12.dp.toPx(),target.y+9.dp.toPx())
            close()
        }
        for (outline in listOf(true,false)) {
            val stroke = Stroke(if (outline) 7.dp.toPx() else 3.dp.toPx())
            val color = if (outline) Ink.canvas else Ink.white
            drawPath(marker,color,style=stroke)
            drawCircle(color,16.dp.toPx(),pos(r.probe),style=stroke)
        }
        val peak = pos(r.peak)
        val dot = Path().apply {
            val s = 9.dp.toPx()
            moveTo(peak.x,peak.y-s); lineTo(peak.x+s,peak.y)
            lineTo(peak.x,peak.y+s); lineTo(peak.x-s,peak.y); close()
        }
        drawPath(dot,Ink.amber)
        drawPath(dot,Ink.canvas,style=Stroke(2.dp.toPx()))
    }
}

@Composable
private fun LessonPlot(r: LessonReading) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Label("目标  0 dB      ◆  ${r.peakAngleDeg.fmt()}°",Ink.cyan,Type.body,mono=true)
        Canvas(Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp)) {
            fun point(deg: Float, db: Float) = Offset(size.width * deg / 180f,
                size.height * ((2-db)/42f).coerceIn(0f,1f))
            for (db in 0 downTo -40 step 10) drawLine(Ink.grid, point(0f,db.toFloat()), point(180f,db.toFloat()),2f)
            val edge = point(45f,2f)
            val end = point(r.horizonDeg,2f)
            drawRect(Ink.amber.copy(alpha=.11f),edge,Size(end.x-edge.x,size.height))
            drawLine(Ink.pass, point(45f,-9f),point(r.horizonDeg,-9f),2.dp.toPx())
            drawLine(Ink.amber,edge,point(45f,-40f),2f,pathEffect=PathEffect.dashPathEffect(floatArrayOf(8f,6f)))
            val line = Path()
            for (i in 0..180) {
                val p = point(i.toFloat(),r.cut[i].relativeDb)
                if (i==0) line.moveTo(p.x,p.y) else line.lineTo(p.x,p.y)
            }
            drawPath(line,Ink.cyan,style=Stroke(3.dp.toPx()))
            val peak = point(r.peakAngleDeg, r.outsideDb)
            val s = 10.dp.toPx()
            val diamond = Path().apply {
                moveTo(peak.x,peak.y-s); lineTo(peak.x+s,peak.y)
                lineTo(peak.x,peak.y+s); lineTo(peak.x-s,peak.y); close()
            }
            drawPath(diamond,Ink.amber)
            drawPath(diamond,Ink.canvas,style=Stroke(2.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween) {
            for (d in 0..180 step 45) Label("$d°",Ink.soft,Type.small)
        }
        Label("每格 10 dB   /   绿线 −9 dB   /   下限 −40 dB", Ink.muted, Type.small)
    }
}

@Composable
internal fun LessonTheory(state: FieldLensUiState, modifier: Modifier) {
    val d = state.params.spacingLambda
    val r = state.result.lesson!!
    Panel(modifier) {
        Label("为什么换权重也消不掉第二束？", Ink.white, Type.title, strong = true)
        Label("原测点相邻列的相位差   ${(-360*d/.90f).fmt()}°    /    四列合成", Ink.cyan, Type.section)
        Row(Modifier.fillMaxWidth().weight(1f),horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
            val c = r.probeColumns
            for (i in 0..3) Canvas(Modifier.size(83.dp)) {
                val u = Offset(c[i*2], -c[i*2+1])
                val radius = size.minDimension*.42f
                drawCircle(Ink.grid,radius, style=Stroke(2.dp.toPx()))
                val tip = center + u*(radius*2.5f)
                drawLine(Ink.cyan,center,tip,4.dp.toPx(),StrokeCap.Round)
                drawCircle(Ink.white,3.dp.toPx(),tip)
            }
            Canvas(Modifier.size(196.dp,118.dp)) {
                val start = Offset(12.dp.toPx(),center.y)
                var head = start
                val scale = min(size.width - 24.dp.toPx(), size.height*.85f)
                for (i in 0..3) {
                    val next = head + Offset(c[i*2], -c[i*2+1])*scale
                    drawLine(if(i%2==0) Ink.cyan else Ink.amber,head,next,4.dp.toPx())
                    drawCircle(Ink.white,3.dp.toPx(),head)
                    head = next
                }
                drawCircle(Ink.pass,6.dp.toPx(),head)
            }
            Label("测点   ${r.probeDb.level()} dB", Ink.white, Type.title, Modifier.weight(1f), align=androidx.compose.ui.text.style.TextAlign.Center)
        }
        Label("0.90λ 时相邻列恰差一整圈，四列同向相加。收紧间距后，相位错开，部分抵消。", Ink.soft, Type.body, lines=2)
    }
}
