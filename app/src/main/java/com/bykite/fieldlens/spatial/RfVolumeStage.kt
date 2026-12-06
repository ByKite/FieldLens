package com.bykite.fieldlens.spatial

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bykite.fieldlens.FieldLensStore
import com.bykite.fieldlens.VolumeCameraPreset
import com.bykite.fieldlens.rfengine.AntennaElement
import com.bykite.fieldlens.rfengine.ArrayPreset
import com.bykite.fieldlens.rfengine.LobeMeshData
import com.bykite.fieldlens.rfengine.RenderStyle
import com.bykite.fieldlens.rfengine.RfPhysicsEngine
import com.bykite.fieldlens.ui.FieldColors
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.PolygonFillMode
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.windows.Toolbar
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.geometry.Rotation3D
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialScaleGesture
import com.pico.spatial.ui.geometry.Offset3D
import com.pico.spatial.ui.platform.containers.WindowContainerScope
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sqrt

private const val TAG = "FieldLens3D"
private const val ATTACHMENT_LOBE_BADGE = "lobe_telemetry_badge"
private const val DEFAULT_STAGE_SCALE = 0.84f

private class VolumeSceneHolder {
    var rootEntity: Entity? = null
    var lobeSolidEntity: ModelEntity? = null
    var lobeWireEntity: ModelEntity? = null
    var ringsGroup: Entity? = null
    var beamVectorGroup: Entity? = null
    var arrayGroup: Entity? = null
    var substrateEntity: ModelEntity? = null
    var dipoleRodEntity: ModelEntity? = null
    var badgeEntity: Entity? = null
    var keyLightEntity: Entity? = null
    var rimLightEntity: Entity? = null

    var lobeMesh: MeshResource? = null
    var thermalTexture: TextureResource? = null
    var solidMaterial: PhysicallyBasedMaterial? = null
    var wireMaterial: UnlitMaterial? = null

    val ownedMeshes = mutableListOf<MeshResource>()
    val ownedMaterials = mutableListOf<com.pico.spatial.core.ecs.resource.Material>()
    val elementEntities = mutableListOf<Entity>()
    var elementMesh: MeshResource? = null
    var elementMaterial: PhysicallyBasedMaterial? = null
    var substrateMesh: MeshResource? = null
    var substrateMaterial: PhysicallyBasedMaterial? = null

    var collisionShape: ShapeResource? = null
    var physicsMaterial: PhysicsMaterialResource? = null

    var lastMeshRef: LobeMeshData? = null
    var lastElementSignature: String = ""
    var lastCameraRev: Long = -1L

    fun disposeAll() {
        try {
            elementEntities.forEach { e ->
                e.removeFromParent()
                if (e.valid) e.destroy()
            }
            elementEntities.clear()
            listOf(
                lobeSolidEntity,
                lobeWireEntity,
                ringsGroup,
                beamVectorGroup,
                substrateEntity,
                dipoleRodEntity,
                arrayGroup,
                keyLightEntity,
                rimLightEntity,
                rootEntity,
            ).forEach { e ->
                e?.removeFromParent()
                if (e?.valid == true) e.destroy()
            }
            badgeEntity?.removeFromParent()
            lobeMesh?.takeIf { it.valid }?.close()
            elementMesh?.takeIf { it.valid }?.close()
            substrateMesh?.takeIf { it.valid }?.close()
            ownedMeshes.forEach { m -> if (m.valid) m.close() }
            ownedMeshes.clear()
            thermalTexture?.takeIf { it.valid }?.close()
            solidMaterial?.takeIf { it.valid }?.close()
            wireMaterial?.takeIf { it.valid }?.close()
            elementMaterial?.takeIf { it.valid }?.close()
            substrateMaterial?.takeIf { it.valid }?.close()
            ownedMaterials.forEach { m -> if (m.valid) m.close() }
            ownedMaterials.clear()
            collisionShape?.takeIf { it.valid }?.close()
            physicsMaterial?.takeIf { it.valid }?.close()
        } catch (t: Throwable) {
            Log.e(TAG, "Error during VolumeSceneHolder.disposeAll: ${t.message}")
        }
    }
}

@Composable
fun WindowContainerScope.RfVolumeStage(modifier: Modifier = Modifier) {
    val state by FieldLensStore.uiState.collectAsState()
    val context = LocalContext.current
    val holder = remember { VolumeSceneHolder() }

    var scale by remember { mutableFloatStateOf(1.0f) }
    var shouldUpdateScale by remember { mutableStateOf(false) }
    var dragAmount by remember { mutableStateOf(Offset3D.Zero) }
    var hasDragDelta by remember { mutableStateOf(false) }
    var isScaleGestureActive by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        Log.e(TAG, "RfVolumeStage mounted (Form.Volumetric)")
        onDispose {
            Log.e(TAG, "RfVolumeStage disposing ECS resources")
            holder.disposeAll()
        }
    }

    Box(modifier = modifier) {
        SpatialView(
            modifier = Modifier
                .pointerInput(Unit) {
                    if (!isScaleGestureActive) {
                        detectSpatialDragGesture(
                            targetedToEntity = holder.rootEntity?.let { TargetEntity.hit(it) },
                            context = context,
                            onDragEnd = {
                                dragAmount = Offset3D.Zero
                                hasDragDelta = false
                            },
                            onDrag = { dragValue ->
                                dragAmount = dragValue.dragAmount
                                hasDragDelta = true
                            },
                        )
                    }
                }
                .pointerInput(Unit) {
                    detectSpatialScaleGesture(
                        targetedToEntity = holder.rootEntity?.let { TargetEntity.hit(it) },
                        context = context,
                        onScaleStart = { isScaleGestureActive = true },
                        onScaleEnd = { isScaleGestureActive = false },
                        onScale = { scaleValue ->
                            val next = (scale * scaleValue.scaleValue).coerceIn(0.55f, 1.85f)
                            scale = next
                            shouldUpdateScale = true
                        },
                    )
                },
            initial = { content, attachments ->
                try {
                    val root = Entity().apply {
                        components.set(
                            TransformComponent(
                                Vector3(0f, -0.02f, 0f),
                                EulerAngles(
                                    state.cameraPreset.pitchDeg,
                                    state.cameraPreset.yawDeg,
                                    0f,
                                ),
                                Vector3(DEFAULT_STAGE_SCALE, DEFAULT_STAGE_SCALE, DEFAULT_STAGE_SCALE),
                            )
                        )
                    }

                    // 1. Thermal 1D Plasma/Inferno gradient texture bound to lobe UV.u
                    val bitmap = createThermalGradientBitmap()
                    val thermalTex = TextureResource.create(bitmap)
                    bitmap.recycle()
                    holder.thermalTexture = thermalTex

                    // 2. Build initial 3D Radiation Lobe Mesh
                    val initialMeshData = state.result.mesh
                    val meshModel = buildMeshModel(initialMeshData)
                    val bounds = buildLobeBounds(initialMeshData.maxRadiusMeters)
                    val lobeMesh = MeshResource.createWithMeshModel(meshModel, bounds, "rf_lobe_mesh")
                    holder.lobeMesh = lobeMesh
                    holder.lastMeshRef = initialMeshData

                    // Luminous physically-based thermal surface
                    val solidMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                        setBaseColor(Color4(1f, 1f, 1f, 1f))
                        setBaseColorTexture(thermalTex)
                        setEmissiveColor(Color4(0.75f, 0.75f, 0.75f, 1f))
                        setEmissiveTexture(thermalTex)
                        setRoughness(0.24f)
                        setMetallic(0.10f)
                        setCullingMode(MaterialCullingMode.NONE)
                    }
                    holder.solidMaterial = solidMat

                    // Holographic cyan wireframe overlay
                    val wireMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                        setBaseColor(Color4(0.28f, 0.90f, 1.0f, 0.55f))
                        setOpacity(0.55f)
                        setPolygonFillMode(PolygonFillMode.LINE)
                        setCullingMode(MaterialCullingMode.NONE)
                    }
                    holder.wireMaterial = wireMat

                    val solidEntity = ModelEntity(lobeMesh, solidMat).apply {
                        components.set(TransformComponent())
                    }
                    val wireEntity = ModelEntity(lobeMesh, wireMat).apply {
                        components.set(
                            TransformComponent(
                                Vector3(0f, 0f, 0f),
                                EulerAngles(0f, 0f, 0f),
                                Vector3(1.004f, 1.004f, 1.004f),
                            )
                        )
                    }
                    root.addChild(solidEntity)
                    root.addChild(wireEntity)
                    holder.lobeSolidEntity = solidEntity
                    holder.lobeWireEntity = wireEntity

                    // 3. Coordinate Reference Rings (Azimuth XZ ring + E-plane XY ring)
                    // Note: PICO Spatial SDK createTorus(outerRingRadius, innerRingRadius)
                    val ringsGroup = Entity().apply {
                        components.set(TransformComponent())
                    }
                    val ringRadius = initialMeshData.maxRadiusMeters * 1.03f
                    val ringHalfTube = 0.0038f
                    val ringMesh = MeshResource.createTorus(
                        outerRingRadius = ringRadius + ringHalfTube,
                        innerRingRadius = ringRadius - ringHalfTube,
                    )
                    holder.ownedMeshes.add(ringMesh)

                    val azRingMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                        setBaseColor(Color4(0.22f, 0.74f, 0.97f, 0.80f))
                        setOpacity(0.80f)
                        setCullingMode(MaterialCullingMode.NONE)
                    }
                    val elRingMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                        setBaseColor(Color4(0.96f, 0.62f, 0.04f, 0.68f))
                        setOpacity(0.68f)
                        setCullingMode(MaterialCullingMode.NONE)
                    }
                    holder.ownedMaterials.add(azRingMat)
                    holder.ownedMaterials.add(elRingMat)

                    val azRing = ModelEntity(ringMesh, azRingMat).apply {
                        components.set(
                            TransformComponent(
                                Vector3(0f, 0f, 0f),
                                EulerAngles(90f, 0f, 0f),
                                Vector3(1f, 1f, 1f),
                            )
                        )
                    }
                    val elRing = ModelEntity(ringMesh, elRingMat).apply {
                        components.set(TransformComponent())
                    }
                    ringsGroup.addChild(azRing)
                    ringsGroup.addChild(elRing)
                    root.addChild(ringsGroup)
                    holder.ringsGroup = ringsGroup

                    // 4. Dynamic 3D Beam-Steering Laser Vector (points along +Y in local space)
                    // Note: PICO Spatial SDK createCylinder(height, radius) & createCone(height, radius)
                    val beamGroup = Entity().apply {
                        components.set(TransformComponent())
                    }
                    val shaftLen = initialMeshData.maxRadiusMeters * 1.12f
                    val shaftMesh = MeshResource.createCylinder(shaftLen, 0.0044f)
                    val coneMesh = MeshResource.createCone(0.036f, 0.015f)
                    val beamMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                        setBaseColor(Color4(0.98f, 0.24f, 0.58f, 0.96f))
                        setOpacity(0.96f)
                    }
                    holder.ownedMeshes.add(shaftMesh)
                    holder.ownedMeshes.add(coneMesh)
                    holder.ownedMaterials.add(beamMat)

                    val shaftEnt = ModelEntity(shaftMesh, beamMat).apply {
                        components.set(
                            TransformComponent(
                                Vector3(0f, shaftLen * 0.5f, 0f),
                                EulerAngles(0f, 0f, 0f),
                                Vector3(1f, 1f, 1f),
                            )
                        )
                    }
                    val tipEnt = ModelEntity(coneMesh, beamMat).apply {
                        components.set(
                            TransformComponent(
                                Vector3(0f, shaftLen + 0.018f, 0f),
                                EulerAngles(0f, 0f, 0f),
                                Vector3(1f, 1f, 1f),
                            )
                        )
                    }
                    beamGroup.addChild(shaftEnt)
                    beamGroup.addChild(tipEnt)
                    orientBeamVector(beamGroup, initialMeshData)
                    root.addChild(beamGroup)
                    holder.beamVectorGroup = beamGroup

                    // 5. Physical Antenna Array Baseplate + Element Primitives
                    val arrayGroup = Entity().apply {
                        components.set(TransformComponent())
                    }
                    val substrateMesh = MeshResource.createBox(Vector3(0.18f, 0.008f, 0.18f), 0.002f)
                    val substrateMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                        setBaseColor(Color4(0.08f, 0.14f, 0.24f, 1f))
                        setMetallic(0.72f)
                        setRoughness(0.32f)
                    }
                    val elemMesh = MeshResource.createBox(Vector3(0.014f, 0.006f, 0.014f), 0.0015f).apply {
                        toGlobal()
                    }
                    val elemMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                        toGlobal()
                        setBaseColor(Color4(0.96f, 0.72f, 0.22f, 1f))
                        setEmissiveColor(Color4(0.42f, 0.28f, 0.06f, 1f))
                        setMetallic(0.88f)
                        setRoughness(0.22f)
                    }
                    holder.substrateMesh = substrateMesh
                    holder.substrateMaterial = substrateMat
                    holder.elementMesh = elemMesh
                    holder.elementMaterial = elemMat

                    val substrateEnt = ModelEntity(substrateMesh, substrateMat).apply {
                        components.set(
                            TransformComponent(
                                Vector3(0f, -0.012f, 0f),
                                EulerAngles(0f, 0f, 0f),
                                Vector3(1f, 1f, 1f),
                            )
                        )
                    }
                    val dipoleRodMesh = MeshResource.createCylinder(0.16f, 0.0055f)
                    holder.ownedMeshes.add(dipoleRodMesh)
                    val dipoleRodEnt = ModelEntity(dipoleRodMesh, elemMat).apply {
                        components.set(TransformComponent())
                        enabled = false
                    }
                    arrayGroup.addChild(substrateEnt)
                    arrayGroup.addChild(dipoleRodEnt)
                    // Pre-allocate reusable pool of 64 antenna element entities (zero ECS destroy/create churn)
                    for (i in 0 until 64) {
                        val pooledEnt = ModelEntity(elemMesh, elemMat).apply {
                            components.set(TransformComponent())
                            enabled = false
                        }
                        arrayGroup.addChild(pooledEnt)
                        holder.elementEntities.add(pooledEnt)
                    }
                    root.addChild(arrayGroup)
                    holder.substrateEntity = substrateEnt
                    holder.dipoleRodEntity = dipoleRodEnt
                    holder.arrayGroup = arrayGroup
                    rebuildAntennaElements(holder, state.result.elements)

                    // 6. Scene Lighting (Key + Cool Rim) for crisp 3D depth shading
                    val keyLight = Entity().apply {
                        components.set(
                            TransformComponent(
                                Vector3(0.6f, 0.9f, 0.8f),
                                EulerAngles(-42f, 35f, 0f),
                                Vector3(1f, 1f, 1f),
                            )
                        )
                        components.set(DirectionalLightComponent(Color4(1f, 0.98f, 0.96f, 1f), 1.6f))
                    }
                    val rimLight = Entity().apply {
                        components.set(
                            TransformComponent(
                                Vector3(-0.7f, 0.4f, -0.6f),
                                EulerAngles(0f, 0f, 0f),
                                Vector3(1f, 1f, 1f),
                            )
                        )
                        components.set(PointLightComponent(Color4(0.35f, 0.78f, 1f, 1f), 1.2f, 2.5f))
                    }
                    content.addEntity(keyLight)
                    content.addEntity(rimLight)
                    holder.keyLightEntity = keyLight
                    holder.rimLightEntity = rimLight

                    // 7. Interactable sphere collision for direct 3D spatial drag/scale
                    val sphereShape = ShapeResource.createSphere(initialMeshData.maxRadiusMeters * 0.95f)
                    val physMat = PhysicsMaterialResource()
                    holder.collisionShape = sphereShape
                    holder.physicsMaterial = physMat
                    root.components.set(InteractableComponent())
                    root.components.set(
                        CollisionComponent(
                            collisionShape = listOf(sphereShape),
                            physicsMaterial = physMat,
                        )
                    )

                    content.addEntity(root)
                    holder.rootEntity = root

                    // 8. Floating 3D Telemetry Badge attached cleanly inside the top of the volume
                    holder.badgeEntity = attachments.entity(ATTACHMENT_LOBE_BADGE)?.apply {
                        components.get<TransformComponent>()?.setPosition(Vector3(0f, 0.34f, 0.04f))
                        content.addEntity(this)
                        enabled = state.showFloatingBadge
                    }

                    applyRenderStyle(holder, state.params.renderStyle)
                    Log.e(
                        TAG,
                        "3D Volumetric RF stage initialized: verts=${initialMeshData.vertexCount}, " +
                            "tris=${initialMeshData.triangleCount}, elements=${state.result.elements.size}"
                    )
                } catch (t: Throwable) {
                    Log.e(TAG, "FATAL initializing RfVolumeStage: ${t.stackTraceToString()}")
                }
            },
            update = { content, _ ->
                try {
                    val root = holder.rootEntity ?: return@SpatialView
                    val meshData = state.result.mesh

                    // Update 3D Radiation Lobe mesh in-place on parameter change
                    if (holder.lastMeshRef !== meshData) {
                        val lobeMesh = holder.lobeMesh
                        if (lobeMesh != null && lobeMesh.valid) {
                            val newModel = buildMeshModel(meshData)
                            val bounds = buildLobeBounds(meshData.maxRadiusMeters)
                            lobeMesh.replaceWithMeshModel(newModel, bounds)
                            holder.lastMeshRef = meshData
                        }
                        holder.beamVectorGroup?.let { orientBeamVector(it, meshData) }
                    }

                    // Rebuild physical antenna element positions only when topology changes
                    rebuildAntennaElements(holder, state.result.elements)
                    val isWireDipole = state.params.customElements == null &&
                        state.params.preset == ArrayPreset.HALF_WAVE_DIPOLE
                    val isYagi = state.params.customElements == null &&
                        state.params.preset == ArrayPreset.YAGI_4EL
                    holder.substrateEntity?.enabled = !isWireDipole && !isYagi
                    holder.dipoleRodEntity?.enabled = isWireDipole

                    // Apply render style & visibility toggles
                    applyRenderStyle(holder, state.params.renderStyle)
                    holder.ringsGroup?.enabled = state.showCutRings
                    holder.beamVectorGroup?.enabled = state.showBeamVector && !isWireDipole
                    holder.badgeEntity?.enabled = state.showFloatingBadge

                    val rootTx = root.components[TransformComponent::class.java]
                    if (rootTx != null) {
                        // Apply explicit camera preset reset when button clicked
                        if (holder.lastCameraRev != state.cameraPresetRevision) {
                            holder.lastCameraRev = state.cameraPresetRevision
                            rootTx.setEulerAngles(
                                EulerAngles(
                                    state.cameraPreset.pitchDeg,
                                    state.cameraPreset.yawDeg,
                                    0f,
                                )
                            )
                            scale = 1.0f
                            rootTx.setScaleVector(
                                Vector3(DEFAULT_STAGE_SCALE, DEFAULT_STAGE_SCALE, DEFAULT_STAGE_SCALE)
                            )
                        }

                        // Apply interactive 3D spatial drag rotation
                        if (hasDragDelta) {
                            val d = Vector3(dragAmount.x, dragAmount.y, dragAmount.z)
                            if (d.length() > 1e-4f) {
                                val axis = d.normalize()
                                val rot = Rotation3D(
                                    degree = (d.length() * 95f).coerceAtMost(18f),
                                    axis = RotationAxis3D(-axis.y, axis.x, axis.z),
                                    pivot = NormalizedPoint3D.Center,
                                ).toQuaternion()
                                val localRot = content.convertRotation(
                                    rotation = rot,
                                    from = ViewCoordinateSpace.Global,
                                    to = content.localSpatialCoordinateSpace,
                                )
                                rootTx.quaternion = localRot * rootTx.quaternion
                            }
                            hasDragDelta = false
                        }

                        if (shouldUpdateScale) {
                            val s = scale * DEFAULT_STAGE_SCALE
                            rootTx.setScaleVector(Vector3(s, s, s))
                            shouldUpdateScale = false
                        }
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "Error updating RfVolumeStage: ${t.message}")
                }
            },
            attachments = {
                AttachmentPanel(id = ATTACHMENT_LOBE_BADGE) {
                    val m = state.result.metrics
                    val statusColor = if (m.hasGratingLobe) FieldColors.CoralAlert else FieldColors.CyanPrimary
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .background(Color(0xE00B1220))
                            .border(1.5.dp, statusColor, RoundedCornerShape(24.dp))
                            .padding(horizontal = 22.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = state.params.customName ?: state.params.preset.shortTitle,
                            color = FieldColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "D₀ ${"%.1f".format(m.directivityDbi)} dBi",
                            color = FieldColors.CyanPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "HPBW ${"%.1f".format(m.hpbwEPlaneDeg)}°",
                            color = FieldColors.AmberAccent,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (m.hasGratingLobe) "⚠ 栅瓣溢出" else "SLL ${"%.1f".format(m.peakSidelobeDb)} dB",
                            color = if (m.hasGratingLobe) FieldColors.CoralAlert else FieldColors.EmeraldOk,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            },
        )

        // Floating Spatial Capsule Toolbar directly under the 3D Volume
        Toolbar(cornerSize = 44.dp) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VolumeToolbarChip(
                    label = if (state.autoSweepEnabled) "停止扫描" else "自动扫描",
                    active = state.autoSweepEnabled,
                    onClick = { FieldLensStore.toggleAutoSweep() },
                )
                VolumeToolbarChip(
                    label = state.params.renderStyle.titleZh,
                    active = state.params.renderStyle != RenderStyle.SOLID_GLOW,
                    onClick = { FieldLensStore.cycleRenderStyle() },
                )
                VolumeToolbarChip(
                    label = "参考环",
                    active = state.showCutRings,
                    onClick = { FieldLensStore.toggleCutRings() },
                )
                VolumeToolbarChip(
                    label = "E面",
                    active = state.cameraPreset == VolumeCameraPreset.E_PLANE,
                    onClick = { FieldLensStore.setCameraPreset(VolumeCameraPreset.E_PLANE) },
                )
                VolumeToolbarChip(
                    label = "H面",
                    active = state.cameraPreset == VolumeCameraPreset.H_PLANE,
                    onClick = { FieldLensStore.setCameraPreset(VolumeCameraPreset.H_PLANE) },
                )
                VolumeToolbarChip(
                    label = "重置视角",
                    active = false,
                    onClick = { FieldLensStore.setCameraPreset(VolumeCameraPreset.ISO) },
                )
            }
        }
    }
}

@Composable
private fun VolumeToolbarChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (active) FieldColors.CyanPrimary.copy(alpha = 0.28f) else FieldColors.ChipIdleBg
    val border = if (active) FieldColors.CyanPrimary else FieldColors.BorderHairline
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(20.dp))
            .semantics { contentDescription = label }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (active) FieldColors.TextPrimary else FieldColors.TextSecondary,
            fontSize = 14.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

private fun applyRenderStyle(holder: VolumeSceneHolder, style: RenderStyle) {
    val solidComp = holder.lobeSolidEntity?.components?.get(ModelComponent::class.java)
    val wireComp = holder.lobeWireEntity?.components?.get(ModelComponent::class.java)
    when (style) {
        RenderStyle.SOLID_GLOW -> {
            solidComp?.isVisible = true
            wireComp?.isVisible = false
        }
        RenderStyle.SOLID_WIRE -> {
            solidComp?.isVisible = true
            wireComp?.isVisible = true
        }
        RenderStyle.WIREFRAME -> {
            solidComp?.isVisible = false
            wireComp?.isVisible = true
        }
    }
}

private fun buildMeshModel(data: LobeMeshData): MeshModel {
    val positions = Vector3.fromFloatArray(data.positions)
    val normals = Vector3.fromFloatArray(data.normals)
    val uv0 = Vector2.fromFloatArray(data.uvs)
    val indices = data.triangleIndices.toList()
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        uv0 = uv0,
    )
}

private fun buildLobeBounds(maxRadius: Float): BoundingBox {
    val r = max(maxRadius, 0.1f)
    return BoundingBox(
        Vector3(-r, -r, -r),
        Vector3(r, r, r),
    )
}

private fun orientBeamVector(beamGroup: Entity, mesh: LobeMeshData) {
    val dx = mesh.mainBeamDirX
    val dy = mesh.mainBeamDirY
    val dz = mesh.mainBeamDirZ
    val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f)
    val nx = dx / len
    val ny = dy / len
    val nz = dz / len

    // Compute pitch/yaw aligning local +Y axis to (nx, ny, nz)
    val horiz = sqrt(nx * nx + nz * nz)
    val thetaDeg = (atan2(horiz.toDouble(), ny.toDouble()) * 180.0 / PI).toFloat()
    val phiDeg = (atan2(nx.toDouble(), nz.toDouble()) * 180.0 / PI).toFloat()
    beamGroup.components[TransformComponent::class.java]?.setEulerAngles(
        EulerAngles(thetaDeg, phiDeg, 0f)
    )
}

private fun rebuildAntennaElements(holder: VolumeSceneHolder, elements: List<AntennaElement>) {
    val sig = buildString {
        append(elements.size)
        elements.forEach { e ->
            append('|')
            append((e.xLambda * 100).toInt())
            append(',')
            append((e.yLambda * 100).toInt())
            append(',')
            append((e.zLambda * 100).toInt())
        }
    }
    if (sig == holder.lastElementSignature) return
    holder.lastElementSignature = sig

    val pool = holder.elementEntities
    if (pool.isEmpty()) return

    // Fit array span neatly inside a 0.16m physical platform at origin
    var maxSpan = 0.5f
    for (el in elements) {
        maxSpan = max(maxSpan, kotlin.math.abs(el.xLambda))
        maxSpan = max(maxSpan, kotlin.math.abs(el.yLambda))
        maxSpan = max(maxSpan, kotlin.math.abs(el.zLambda))
    }
    val scaleFactor = (0.075f / maxSpan).coerceAtMost(0.055f)
    val elemScale = if (elements.size > 24) 0.58f else 1.0f

    val activeCount = elements.size.coerceAtMost(pool.size)
    for (i in pool.indices) {
        val ent = pool[i]
        if (i < activeCount) {
            val el = elements[i]
            val ampScale = (0.45f + 0.75f * el.amplitude.coerceIn(0f, 1f)) * elemScale
            ent.components[TransformComponent::class.java]?.apply {
                setPosition(
                    Vector3(
                        el.xLambda * scaleFactor,
                        el.yLambda * scaleFactor,
                        el.zLambda * scaleFactor,
                    )
                )
                setScaleVector(Vector3(elemScale, ampScale, elemScale))
            }
            ent.enabled = true
        } else {
            ent.enabled = false
        }
    }
}

private fun createThermalGradientBitmap(): Bitmap {
    val width = 256
    val height = 4
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    for (x in 0 until width) {
        val t = x / (width - 1f)
        val rgba = RfPhysicsEngine.thermalColor(t)
        val r = (rgba[0].coerceIn(0f, 1f) * 255f).toInt()
        val g = (rgba[1].coerceIn(0f, 1f) * 255f).toInt()
        val b = (rgba[2].coerceIn(0f, 1f) * 255f).toInt()
        val argb = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        for (y in 0 until height) {
            bmp.setPixel(x, y, argb)
        }
    }
    return bmp
}
