package com.bykite.fieldlens.spatial

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bykite.fieldlens.*
import com.bykite.fieldlens.rfengine.*
import com.bykite.fieldlens.ui.*
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.windows.Toolbar
import com.pico.spatial.ui.design.windows.ToolbarDefaults
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.geometry.Rotation3D
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialScaleGesture
import com.pico.spatial.ui.geometry.Offset3D
import com.pico.spatial.ui.platform.containers.WindowContainerScope
import kotlin.math.*

private const val TAG = "FieldLens3D"
private const val BADGE = "lobe_telemetry_badge"
private const val STAGE_SCALE = 1.64f
private fun uniform(v: Float) = Vector3(v, v, v)

private class VolumeSceneHolder {
    var root: Entity? = null
    var badge: Entity? = null
    private val entities = mutableListOf<Entity>()
    private val meshes = mutableListOf<MeshResource>()
    private val materials = mutableListOf<Material>()
    private val textures = mutableListOf<TextureResource>()
    private var collision: ShapeResource? = null
    private var physics: PhysicsMaterialResource? = null

    private lateinit var fieldMesh: MeshResource
    private lateinit var bounds: BoundingBox
    private lateinit var overlayBounds: BoundingBox
    private lateinit var solid: ModelEntity
    private lateinit var wire: ModelEntity
    private var grid: ModelEntity? = null
    private var gridMesh: MeshResource? = null
    private var gridUvs = emptyList<Vector2>()
    private var eCutEntity: ModelEntity? = null
    private var hCutEntity: ModelEntity? = null
    private var eCutMesh: MeshResource? = null
    private var hCutMesh: MeshResource? = null
    private var ghostEntity: ModelEntity? = null
    private var ghostMesh: MeshResource? = null
    private lateinit var indices: List<Int>
    private lateinit var model: MeshModel
    private lateinit var dial: ModelEntity
    private lateinit var arrow: Entity
    private lateinit var substrate: ModelEntity
    private lateinit var dipole: ModelEntity
    private lateinit var pad: MeshResource
    private lateinit var copper: PhysicallyBasedMaterial
    private val phaseMaterials = mutableListOf<PhysicallyBasedMaterial>()
    private val pads = mutableListOf<ModelEntity>()
    private val padMaterialBuckets = mutableListOf<Int>()
    private var lastMesh: LobeMeshData? = null
    private var lastGrid: LobeMeshData? = null
    private var lastCutMesh: LobeMeshData? = null
    private var lastGhostSource: LobeMeshData? = null
    private var lastElements = emptyList<AntennaElement>()
    private var lastPreset: ArrayPreset? = null
    private var lastStyle: RenderStyle? = null
    private var lastPhaseColored: Boolean? = null
    var lastCamera = -1L
    var rotated by mutableStateOf(false)

    private fun Entity.attach(child: Entity) {
        addChild(child)
        entities.add(child)
    }

    private fun Entity.part(mesh: MeshResource, material: Material, at: TransformComponent = TransformComponent()) =
        ModelEntity(mesh, material).also {
            it.components.set(at)
            attach(it)
        }

    private fun fieldModel(data: LobeMeshData): MeshModel {
        if (!data.triangleIndices.contentEquals(lastMesh?.triangleIndices)) {
            indices = data.triangleIndices.toList()
        }
        return MeshModel(positions = Vector3.fromFloatArray(data.positions), triangleIndices = indices,
            normals = Vector3.fromFloatArray(data.normals), uv0 = Vector2.fromFloatArray(data.uvs))
    }

    fun create(result: SimulationResult, showPhaseColors: Boolean, add: (Entity) -> Unit) {
        val scene = Entity().apply {
            components.set(TransformComponent(Vector3(0f, -.11f, 0f), EulerAngles(0f, 0f, 0f), uniform(STAGE_SCALE)))
        }
        root = scene
        entities.add(scene)
        val data = result.mesh
        val r = data.maxRadiusMeters
        bounds = BoundingBox(uniform(-r), uniform(r))
        overlayBounds = BoundingBox(uniform(-(r + .03f)), uniform(r + .03f))
        model = fieldModel(data)
        fieldMesh = MeshResource.createWithMeshModel(model, bounds, "rf_lobe_mesh").apply {
            toGlobal()
            meshes.add(this)
        }
        lastMesh = data
        val thermal = thermalTexture().also { textures.add(it) }
        val ceramic = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            materials.add(this)
            setBaseColor(Color4(.92f, .96f, 1f, 1f))
            setBaseColorTexture(thermal)
            setEmissiveColor(Color4(.24f, .24f, .24f, 1f))
            setEmissiveTexture(thermal)
            setRoughness(.32f)
            setMetallic(.08f)
            setCullingMode(MaterialCullingMode.NONE)
        }
        solid = scene.part(fieldMesh, ceramic)
        val lattice = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            materials.add(this)
            setBaseColor(Color4(.035f, .56f, .83f, 1f))
            setOpacity(.58f)
            setPolygonFillMode(PolygonFillMode.LINE)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
        }
        wire = scene.part(fieldMesh, lattice)

        val dialMaterial = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            materials.add(this)
            setBaseColor(Color4(.055f, .33f, .46f, 1f))
            setOpacity(.72f)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
        }
        val dialMesh = MeshResource.createWithMeshModel(referenceDial(r * .79f), overlayBounds, "rf_local_dial").apply {
            toGlobal()
            meshes.add(this)
        }
        dial = scene.part(dialMesh, dialMaterial)

        arrow = Entity().apply { components.set(TransformComponent()) }
        scene.attach(arrow)
        val pointer = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            toGlobal()
            materials.add(this)
            setBaseColor(Color4(.025f, .51f, .66f, 1f))
        }
        val shaft = MeshResource.createCylinder(.04f, .0032f).apply { toGlobal(); meshes.add(this) }
        val tip = MeshResource.createCone(.021f, .009f).apply { toGlobal(); meshes.add(this) }
        arrow.part(shaft, pointer, atHeight(r + .01f))
        arrow.part(tip, pointer, atHeight(r + .039f))
        orientArrow(data)

        val pcb = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            materials.add(this)
            setBaseColor(Color4(.09f, .19f, .27f, 1f))
            setEmissiveColor(Color4(.02f, .055f, .075f, 1f))
            setMetallic(.38f)
            setRoughness(.48f)
        }
        val plate = MeshResource.createBox(Vector3(.2f, .006f, .2f), .002f).apply { toGlobal(); meshes.add(this) }
        substrate = scene.part(plate, pcb, atHeight(-.003f))
        copper = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            toGlobal()
            materials.add(this)
            setBaseColor(Color4(.94f, .54f, .22f, 1f))
            setEmissiveColor(Color4(.17f, .073f, .015f, 1f))
            setMetallic(.56f)
            setRoughness(.36f)
        }
        for (bucket in 0 until FieldOverlayGeometry.PHASE_BUCKET_COUNT) {
            val rgb = FieldOverlayGeometry.phaseBucketColorRgb(bucket)
            val mat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                toGlobal()
                materials.add(this)
                setBaseColor(Color4(rgb[0], rgb[1], rgb[2], 1f))
                setEmissiveColor(Color4(rgb[0] * .28f, rgb[1] * .28f, rgb[2] * .28f, 1f))
                setMetallic(.38f)
                setRoughness(.32f)
            }
            phaseMaterials.add(mat)
        }
        val rod = MeshResource.createCylinder(.19f, .0055f).apply { toGlobal(); meshes.add(this) }
        dipole = scene.part(rod, copper)
        pad = MeshResource.createBox(uniform(.02f), .002f).apply { toGlobal(); meshes.add(this) }
        ensureCapacity(64)
        updateArray(result, showPhaseColors)

        val key = Entity().apply {
            components.set(TransformComponent(Vector3(.6f, .9f, .8f), EulerAngles(-45f, 32f, 0f), uniform(1f)))
            components.set(DirectionalLightComponent(Color4(1f, .98f, .94f, 1f), 1.42f))
        }
        val rim = Entity().apply {
            components.set(TransformComponent(Vector3(-.65f, .55f, -.65f), EulerAngles(0f, 0f, 0f), uniform(1f)))
            components.set(PointLightComponent(Color4(.45f, .80f, 1f, 1f), 1.85f, 2.5f))
        }
        entities.add(key)
        entities.add(rim)
        add(key)
        add(rim)
        val shape = ShapeResource.createSphere(r).also { collision = it }
        val material = PhysicsMaterialResource().also { physics = it }
        scene.components.set(InteractableComponent())
        scene.components.set(CollisionComponent(collisionShape = listOf(shape), physicsMaterial = material))
        add(scene)
    }

    private fun atHeight(y: Float) =
        TransformComponent(Vector3(0f, y, 0f), EulerAngles(0f, 0f, 0f), uniform(1f))

    private fun orientArrow(data: LobeMeshData) {
        val x = data.mainBeamDirX
        val z = data.mainBeamDirZ
        val horizontal = hypot(x, z)
        val axis = if (horizontal > 1e-6f) RotationAxis3D(z / horizontal, 0f, -x / horizontal)
            else RotationAxis3D(1f, 0f, 0f)
        val angle = Math.toDegrees(atan2(horizontal, data.mainBeamDirY).toDouble()).toFloat()
        arrow.components.get<TransformComponent>()?.quaternion =
            Rotation3D(degree = angle, axis = axis, pivot = NormalizedPoint3D.Center).toQuaternion()
    }

    private fun ensureCapacity(count: Int) {
        val scene = checkNotNull(root)
        while (pads.size < count) {
            pads.add(scene.part(pad, copper).apply { enabled = false })
            padMaterialBuckets.add(-1)
        }
    }

    private fun updateArray(result: SimulationResult, showPhaseColors: Boolean) {
        val preset = result.params.preset.takeIf { result.params.customElements == null }
        val elements = result.elements
        if (lastPreset == preset && lastPhaseColored == showPhaseColors &&
            sameElementLayout(lastElements, elements, checkPhase = showPhaseColors)
        ) return
        val single = preset == ArrayPreset.HALF_WAVE_DIPOLE
        val yagi = preset == ArrayPreset.YAGI_4EL
        val colorByPhase = showPhaseColors && !single && !yagi
        dipole.enabled = single
        substrate.enabled = !single && !yagi && preset != null
        val fit = ArrayFootprint(elements)
        substrate.components.get<TransformComponent>()?.setScaleVector(Vector3(fit.width / .2f, 1f, fit.depth / .2f))
        ensureCapacity(elements.size)
        for (i in 0 until max(lastElements.size, elements.size)) {
            val entity = pads[i]
            entity.enabled = !single && i < elements.size
            if (single || i >= elements.size) continue
            val e = elements[i]
            val height = fit.height(e)
            val side = if (yagi) .008f else fit.pad
            entity.components.get<TransformComponent>()?.apply {
                setPosition(Vector3(e.xLambda * fit.scale, e.yLambda * fit.scale + if (yagi) 0f else height / 2, e.zLambda * fit.scale))
                setScaleVector(Vector3(side / .02f, if (yagi) 5f else height / .02f, side / .02f))
            }
            val bucket = if (colorByPhase) FieldOverlayGeometry.phaseBucketIndex(e.phaseRad) else -1
            if (padMaterialBuckets[i] != bucket) {
                val targetMat = if (bucket >= 0) phaseMaterials[bucket] else copper
                entity.components.get<ModelComponent>()?.materials?.set(0, targetMat)
                padMaterialBuckets[i] = bucket
            }
        }
        lastPreset = preset
        lastElements = elements
        lastPhaseColored = showPhaseColors
    }

    private fun updateGrid(data: LobeMeshData) {
        if (data === lastGrid) return
        if (data.columns != lastGrid?.columns || data.vertexCount != lastGrid?.vertexCount) {
            gridUvs = angularUvs(data)
        }
        // Share current positions/normals. No extra mesh upload during normal surface sweeps.
        val overlay = MeshModel(positions = model.positions, triangleIndices = indices, normals = model.normals, uv0 = gridUvs)
        val existing = gridMesh
        if (existing == null) {
            val mesh = MeshResource.createWithMeshModel(overlay, bounds, "rf_graticule").apply {
                toGlobal()
                meshes.add(this)
            }
            val texture = graticuleTexture().also { textures.add(it) }
            val ink = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                materials.add(this)
                setBaseColor(Color4(1f, 1f, 1f, 1f))
                setBaseColorTexture(texture)
                setOpacity(.62f)
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
            }
            grid = checkNotNull(root).part(mesh, ink, TransformComponent(uniform(0f), EulerAngles(0f, 0f, 0f), uniform(1.003f)))
            gridMesh = mesh
        } else {
            check(existing.replaceWithMeshModel(overlay, bounds)) { "Grid upload failed" }
        }
        lastGrid = data
    }

    private fun updateCutPlanes(result: SimulationResult) {
        val data = result.mesh
        if (data === lastCutMesh) return
        val ribbons = FieldOverlayGeometry.buildPrincipalCutRibbons(result)
        if (ribbons.ePlane.vertexCount == 0 || ribbons.hPlane.vertexCount == 0) return
        val eModel = ribbonModel(ribbons.ePlane)
        val hModel = ribbonModel(ribbons.hPlane)
        val existingE = eCutMesh
        val existingH = hCutMesh
        if (existingE == null || existingH == null) {
            val scene = checkNotNull(root)
            val eMesh = MeshResource.createWithMeshModel(eModel, overlayBounds, "rf_e_plane_cut").apply {
                toGlobal()
                meshes.add(this)
            }
            val hMesh = MeshResource.createWithMeshModel(hModel, overlayBounds, "rf_h_plane_cut").apply {
                toGlobal()
                meshes.add(this)
            }
            val eMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                toGlobal()
                materials.add(this)
                setBaseColor(Color4(.263f, .851f, 1f, 1f))
                setOpacity(.92f)
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
            }
            val hMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                toGlobal()
                materials.add(this)
                setBaseColor(Color4(1f, .737f, .341f, 1f))
                setOpacity(.90f)
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
            }
            eCutEntity = scene.part(eMesh, eMat)
            hCutEntity = scene.part(hMesh, hMat)
            eCutMesh = eMesh
            hCutMesh = hMesh
        } else {
            check(existingE.replaceWithMeshModel(eModel, overlayBounds)) { "E-plane cut upload failed" }
            check(existingH.replaceWithMeshModel(hModel, overlayBounds)) { "H-plane cut upload failed" }
        }
        lastCutMesh = data
    }

    private fun updateGhost(reference: SimulationResult) {
        val refMesh = reference.mesh
        if (refMesh === lastGhostSource) return
        val ghostData = FieldOverlayGeometry.buildReferenceGhostMesh(refMesh)
        if (ghostData.vertexCount == 0 || ghostData.triangleCount == 0) return
        val ghostModel = ribbonModel(ghostData)
        val existing = ghostMesh
        if (existing == null) {
            val mesh = MeshResource.createWithMeshModel(ghostModel, overlayBounds, "rf_reference_ghost").apply {
                toGlobal()
                meshes.add(this)
            }
            val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                toGlobal()
                materials.add(this)
                setBaseColor(Color4(.88f, .96f, 1f, 1f))
                setOpacity(.44f)
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
            }
            ghostEntity = checkNotNull(root).part(mesh, mat)
            ghostMesh = mesh
        } else {
            check(existing.replaceWithMeshModel(ghostModel, overlayBounds)) { "Reference ghost upload failed" }
        }
        lastGhostSource = refMesh
    }

    fun update(state: FieldLensUiState) {
        val data = state.result.mesh
        val meshChanged = lastMesh !== data
        if (meshChanged) {
            model = fieldModel(data)
            check(fieldMesh.replaceWithMeshModel(model, bounds)) { "Surface upload failed" }
            orientArrow(data)
            lastMesh = data
        }
        if (meshChanged || lastPhaseColored != state.showPhaseColors) {
            updateArray(state.result, state.showPhaseColors)
        }
        val style = state.params.renderStyle
        if (style == RenderStyle.SOLID_WIRE) updateGrid(data)
        if (lastStyle != style) {
            solid.components.get<ModelComponent>()?.isVisible = style != RenderStyle.WIREFRAME
            wire.components.get<ModelComponent>()?.isVisible = style == RenderStyle.WIREFRAME
            grid?.components?.get(ModelComponent::class.java)?.isVisible = style == RenderStyle.SOLID_WIRE
            lastStyle = style
        }
        if (state.showCutPlanes) updateCutPlanes(state.result)
        eCutEntity?.enabled = state.showCutPlanes
        hCutEntity?.enabled = state.showCutPlanes

        val ref = state.reference
        if (state.showReferenceGhost && ref != null && ref.mesh !== data &&
            ref.params.scaleMode == state.params.scaleMode &&
            ref.params.dynamicRangeDb == state.params.dynamicRangeDb
        ) {
            updateGhost(ref)
            ghostEntity?.enabled = true
        } else {
            ghostEntity?.enabled = false
        }

        dial.enabled = state.showCutRings
        arrow.enabled = lastPreset != ArrayPreset.HALF_WAVE_DIPOLE
        badge?.enabled = state.showFloatingBadge
    }

    fun disposeAll() {
        fun release(action: () -> Unit) {
            try { action() } catch (e: Exception) { Log.e(TAG, "Error during VolumeSceneHolder.disposeAll", e) }
        }
        release { badge?.removeFromParent() }
        root = null
        for (e in entities.asReversed()) release {
            if (e.valid) { e.removeFromParent(); e.destroy() }
        }
        for (m in meshes) release { if (m.valid) m.close() }
        for (m in materials) release { if (m.valid) m.close() }
        for (t in textures) release { if (t.valid) t.close() }
        release { collision?.takeIf { it.valid }?.close() }
        release { physics?.takeIf { it.valid }?.close() }
    }
}

@Composable
fun WindowContainerScope.RfVolumeStage(modifier: Modifier = Modifier) {
    val state by FieldLensStore.uiState.collectAsState()
    val context = LocalContext.current
    val holder = remember { VolumeSceneHolder() }
    var sceneReady by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    val preset = state.params.preset.takeIf { state.params.customElements == null }
    // A rotated lobe can point straight through the near face of the volume.
    val fullSphere = holder.rotated || state.cameraPreset == VolumeCameraPreset.TOP_DOWN ||
        (preset != ArrayPreset.PA_4X4_5G8 && preset != ArrayPreset.PA_8X8_28G)
    var scaleChanged by remember(preset, fullSphere, holder.rotated) { mutableStateOf(true) }
    var drag by remember { mutableStateOf(Offset3D.Zero) }
    var scaling by remember { mutableStateOf(false) }
    DisposableEffect(holder) {
        onDispose {
            Log.e(TAG, "RfVolumeStage disposing ECS resources")
            holder.disposeAll()
        }
    }
    Box(modifier) {
        SpatialView(
            modifier = Modifier.pointerInput(sceneReady) {
                detectSpatialDragGesture(
                    targetedToEntity = holder.root?.let { TargetEntity.hit(it) } ?: TargetEntity.any(),
                    context = context, onDragEnd = {},
                    onDrag = { if (!scaling) drag += it.dragAmount },
                )
            }.pointerInput(sceneReady) {
                detectSpatialScaleGesture(
                    targetedToEntity = holder.root?.let { TargetEntity.hit(it) } ?: TargetEntity.any(),
                    context = context,
                    onScaleStart = { scaling = true; drag = Offset3D.Zero },
                    onScaleEnd = { scaling = false },
                    onScale = {
                        scale = (scale * it.scaleValue).coerceIn(.50f, 1.65f)
                        scaleChanged = true
                    },
                )
            },
            initial = { content, attachments ->
                try {
                    holder.create(state.result, state.showPhaseColors) { content.addEntity(it) }
                    holder.badge = attachments.entity(BADGE)?.apply {
                        components.get<TransformComponent>()?.apply {
                            setPosition(Vector3(0f, .495f, .49f))
                            setScaleVector(uniform(1.48f))
                        }
                        content.addEntity(this)
                    }
                    holder.update(state)
                    sceneReady = true
                    Log.e(TAG, "3D Volumetric RF stage initialized: verts=${state.result.mesh.vertexCount}, elements=${state.result.elements.size}")
                } catch (e: Exception) {
                    Log.e(TAG, "FATAL initializing RfVolumeStage", e)
                    holder.disposeAll()
                }
            },
            update = { content, _ ->
                try {
                    val tx = holder.root?.components?.get(TransformComponent::class.java) ?: return@SpatialView
                    holder.update(state)
                    if (holder.lastCamera != state.cameraPresetRevision) {
                        holder.lastCamera = state.cameraPresetRevision
                        holder.rotated = false
                        tx.setEulerAngles(EulerAngles(state.cameraPreset.pitchDeg, state.cameraPreset.yawDeg, 0f))
                        drag = Offset3D.Zero
                        scale = 1f
                        scaleChanged = true
                    }
                    if (drag != Offset3D.Zero) {
                        val d = Vector3(drag.x, drag.y, drag.z)
                        drag = Offset3D.Zero
                        val length = hypot(d.x, d.y)
                        if (length > 1e-4f) {
                            val rot = Rotation3D(
                                degree = (length * 95f).coerceAtMost(12f),
                                axis = RotationAxis3D(-d.y / length, d.x / length, 0f),
                                pivot = NormalizedPoint3D.Center,
                            ).toQuaternion()
                            tx.quaternion = content.convertRotation(rotation = rot, from = ViewCoordinateSpace.Global,
                                to = content.localSpatialCoordinateSpace) * tx.quaternion
                            holder.rotated = true
                        }
                    }
                    if (scaleChanged) {
                        val size = when {
                            preset == ArrayPreset.HALF_WAVE_DIPOLE -> 1.36f
                            fullSphere -> 1.23f
                            else -> STAGE_SCALE
                        }
                        // Leave room for the Yagi's end-fire pointer on the +X side.
                        val origin = when {
                            preset == ArrayPreset.YAGI_4EL && !holder.rotated && state.cameraPreset != VolumeCameraPreset.SIDE ->
                                Vector3(-.08f, 0f, 0f)
                            fullSphere -> uniform(0f)
                            else -> Vector3(0f, -.125f, -.045f)
                        }
                        tx.setPosition(origin)
                        tx.setScaleVector(uniform(scale * size))
                        scaleChanged = false
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error updating RfVolumeStage", e)
                }
            },
            attachments = { AttachmentPanel(id = BADGE) { Telemetry(state) } },
        )
        Toolbar(contentConfiguration = ToolbarDefaults.contentConfiguration(
            enableMaterial = false, backgroundColor = Ink.panel, cornerSize = 18.dp,
            contentPadding = PaddingValues(12.dp),
        )) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = gap) {
                Row(horizontalArrangement = tight, verticalAlignment = Alignment.CenterVertically) {
                    RenderStyle.entries.forEach { style ->
                        Key(style.titleZh, active = state.params.renderStyle == style) { FieldLensStore.setRenderStyle(style) }
                    }
                    Spacer(Modifier.width(8.dp))
                    VolumeCameraPreset.entries.forEach { view ->
                        Key(if (view == VolumeCameraPreset.ISO) "复位" else view.titleZh,
                            active = !holder.rotated && state.cameraPreset == view) { FieldLensStore.setCameraPreset(view) }
                    }
                    Spacer(Modifier.width(6.dp))
                    Key("E/H 切面", active = state.showCutPlanes) { FieldLensStore.toggleCutPlanes() }
                    Key("残影", active = state.showReferenceGhost) { FieldLensStore.toggleReferenceGhost() }
                }
                Row(horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
                    val db = state.params.scaleMode == ScaleMode.LOG_DB
                    Key(if (db) "对数 dB" else "线性场强") {
                        FieldLensStore.setScaleMode(if (db) ScaleMode.LINEAR_POWER else ScaleMode.LOG_DB)
                    }
                    Label(if (db) "-${state.params.dynamicRangeDb.fmt(0)}" else "0", Ink.soft, Type.small, mono = true)
                    val ramp = remember { Brush.horizontalGradient(spectrum) }
                    Spacer(Modifier.width(156.dp).height(12.dp).background(ramp))
                    Label(if (db) "0 dB" else "1.0", Ink.white, Type.small, mono = true)
                    Spacer(Modifier.width(6.dp))
                    Key("相位色", active = state.showPhaseColors) { FieldLensStore.togglePhaseColors() }
                    WindowKey(Instrument.CONTROLS)
                    WindowKey(Instrument.ANALYZER)
                    WindowKey(Instrument.LAB)
                }
            }
        }
    }
}

@Composable
private fun Telemetry(state: FieldLensUiState) {
    val result = state.result
    val m = result.metrics
    val mesh = result.mesh
    val peak = remember(mesh) {
        val theta = Math.toDegrees(acos(mesh.mainBeamDirY.coerceIn(-1f, 1f)).toDouble()).roundToInt()
        val phi = Math.toDegrees(atan2(mesh.mainBeamDirZ, mesh.mainBeamDirX).toDouble()).roundToInt()
        when {
            result.params.customElements == null && result.params.preset == ArrayPreset.HALF_WAVE_DIPOLE -> "水平全向"
            theta == 0 || theta == 180 -> "峰值 θ $theta°"
            else -> "峰值 θ $theta°   φ $phi°"
        }
    }
    Row(Modifier.background(Ink.panel, wellShape).padding(16.dp, 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Label("三维辐射场", Ink.cyan, Type.section, strong = true)
        Label(peak, Ink.white, Type.section, mono = true)
        Label("D₀ ${m.directivityDbi.fmt()} dBi", Ink.soft, Type.section, mono = true)
        if (m.hasGratingLobe) Label("出现栅瓣", Ink.fault, Type.body, strong = true)
        else if (state.reference != null && !state.params.isDipole) {
            Label("ΔSLL ${(m.peakSidelobeDb - state.reference.metrics.peakSidelobeDb).delta()} dB", Ink.cyan, Type.body, mono = true)
        }
        val ref = state.reference
        if (state.showReferenceGhost && ref != null && ref.mesh !== mesh &&
            ref.params.scaleMode == state.params.scaleMode &&
            ref.params.dynamicRangeDb == state.params.dynamicRangeDb
        ) {
            Label("3D 残影 A", Ink.amber, Type.small, strong = true)
        }
    }
}
