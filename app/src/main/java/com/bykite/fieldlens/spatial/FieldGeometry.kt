package com.bykite.fieldlens.spatial

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.toArgb
import com.bykite.fieldlens.rfengine.AntennaElement
import com.bykite.fieldlens.rfengine.FieldOverlayGeometry
import com.bykite.fieldlens.rfengine.LobeMeshData
import com.bykite.fieldlens.rfengine.RibbonMeshData
import com.bykite.fieldlens.ui.spectrum
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlin.math.*

internal fun thermalTexture(): TextureResource {
    val pixels = IntArray(spectrum.size * 4) { spectrum[it % spectrum.size].toArgb() }
    val bitmap = Bitmap.createBitmap(pixels, spectrum.size, 4, Bitmap.Config.ARGB_8888)
    return try { TextureResource.create(bitmap) } finally { bitmap.recycle() }
}

// The overlay uses spherical angles, independent of the field-amplitude UV on the solid.
internal fun graticuleTexture(): TextureResource {
    val bitmap = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF10293C.toInt() }
    for (i in 0..36) {
        val x = i * 1024f / 36
        ink.strokeWidth = if (i % 3 == 0) 3.2f else 1.6f
        canvas.drawLine(x, 0f, x, 512f, ink)
    }
    for (i in 0..36) {
        val y = i * 512f / 36
        ink.strokeWidth = if (i % 3 == 0) 2.8f else 1.4f
        canvas.drawLine(0f, y, 1024f, y, ink)
    }
    return try { TextureResource.create(bitmap) } finally { bitmap.recycle() }
}

internal fun angularUvs(mesh: LobeMeshData): List<Vector2> {
    val cols = mesh.columns
    val rows = mesh.vertexCount / cols
    return List(mesh.vertexCount) { i ->
        Vector2((i % cols) / (cols - 1f), (i / cols) / (rows - 1f))
    }
}

/** Fixed local XZ dial and dashed XY meridian. One static draw, no per-tick entities. */
internal fun referenceDial(radius: Float): MeshModel {
    val points = ArrayList<Vector3>()
    val indices = ArrayList<Int>()
    fun strip(start: Double, end: Double, inner: Float, outer: Float, vertical: Boolean) {
        fun add(a: Double, r: Float) {
            val x = r * cos(a).toFloat()
            val v = r * sin(a).toFloat()
            points.add(if (vertical) Vector3(x, v, 0f) else Vector3(x, 0f, v))
        }
        val j = points.size
        add(start, inner)
        add(start, outer)
        add(end, outer)
        add(end, inner)
        indices.addAll(listOf(j, j + 1, j + 2, j, j + 2, j + 3))
    }
    for (i in 0 until 180) {
        val a = i * PI / 90
        strip(a, a + PI / 90, radius - .0042f, radius, false)
        if (i % 2 == 0) strip(a, a + PI / 90, radius - .0032f, radius, true)
    }
    for (i in 0 until 72) {
        val a = i * PI / 36
        val length = when {
            i % 18 == 0 -> .034f
            i % 3 == 0 -> .019f
            else -> .009f
        }
        val half = if (i % 18 == 0) .016 else .008
        strip(a - half, a + half, radius - length, radius, false)
        if (i % 3 == 0) strip(a - half, a + half, radius - length, radius, true)
    }
    return MeshModel(positions = points, triangleIndices = indices)
}

internal fun ribbonModel(data: RibbonMeshData): MeshModel =
    MeshModel(positions = Vector3.fromFloatArray(data.positions), triangleIndices = data.triangleIndices.toList())

internal fun sameElementLayout(a: List<AntennaElement>, b: List<AntennaElement>, checkPhase: Boolean = false): Boolean =
    a === b || a.size == b.size && a.indices.all { i ->
        val x = a[i]
        val y = b[i]
        x.xLambda == y.xLambda && x.yLambda == y.yLambda && x.zLambda == y.zLambda &&
            x.amplitude == y.amplitude &&
            (!checkPhase || FieldOverlayGeometry.phaseBucketIndex(x.phaseRad) == FieldOverlayGeometry.phaseBucketIndex(y.phaseRad))
    }

internal class ArrayFootprint(elements: List<AntennaElement>) {
    private val peak = elements.maxOf { it.amplitude }
    private val x = elements.maxOf { abs(it.xLambda) }
    private val z = elements.maxOf { abs(it.zLambda) }
    private val span = maxOf(x, z, elements.maxOf { abs(it.yLambda) }, .25f)
    val scale = min(.112f / span, .22f)
    val width = 2f * x * scale + .036f
    val depth = 2f * z * scale + .036f
    val pad = when {
        elements.size > 64 -> .008f
        elements.size > 24 -> .014f
        else -> .021f
    }
    fun height(e: AntennaElement) = .003f + .019f * (if (peak > 0f) e.amplitude / peak else 0f)
}
