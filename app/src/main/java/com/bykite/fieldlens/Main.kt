package com.bykite.fieldlens

import android.util.Log
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bykite.fieldlens.spatial.RfVolumeStage
import com.bykite.fieldlens.ui.*
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.*
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.pico.spatial.ui.platform.containers.WindowContainerScope
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import kotlinx.coroutines.delay

internal enum class Instrument(val id: String, val title: String, val width: Int, val height: Int) {
    FIELD("rf_volume", "辐射场", 1192, 1300),
    CONTROLS("rf_controls", "控制台", 620, 888),
    ANALYZER("rf_analyzer", "分析仪", 556, 888),
    LAB("rf_advisor", "实验助教", 940, 336);

    var mountedId by mutableStateOf<String?>(null)
        private set
    val mounted get() = mountedId != null

    @Composable
    fun Track(container: String = id) {
        DisposableEffect(container) {
            mountedId = container
            onDispose { if (mountedId == container) mountedId = null }
        }
    }

    fun toggle(navigator: SpatialNavigator) {
        try {
            val open = mountedId
            if (open != null) navigator.closeWindowContainer(open)
            else navigator.openWindowContainer(if (this == FIELD) RESTORED_FIELD else id)
        } catch (e: RuntimeException) {
            Log.e("FieldLens", "Window navigation failed: $id", e)
        }
    }
}

private const val RESTORED_FIELD = "rf_volume_restored"

@Composable
private fun WindowContainerScope.Field(id: String) {
    val field = Instrument.FIELD
    field.Track(id)
    PicoTheme {
        RfVolumeStage(Modifier.windowConstraints(field.width.dp, field.height.dp, field.height.dp))
    }
}

fun mainApp(scope: SpatialAppScope) = with(scope) {
    val field = Instrument.FIELD
    // The default container takes its form and world scale from the launch Activity.
    DefaultWindowContainer {
        val navigator = LocalSpatialNavigator.current
        Field(field.id)
        LaunchedEffect(Unit) {
            delay(350)
            if (!Instrument.CONTROLS.mounted) Instrument.CONTROLS.toggle(navigator)
            delay(250)
            if (!Instrument.ANALYZER.mounted) Instrument.ANALYZER.toggle(navigator)
        }
    }

    // The launch container has no placement callback. Reopening it overlays the caller.
    WindowContainer(
        id = RESTORED_FIELD,
        form = Form.Volumetric,
        defaultSize = WindowContainerSize(width = field.width.dp, height = field.height.dp, depth = field.height.dp),
        resizeType = ContainerResizeType.ContentSize,
        worldScale = WorldScale.Fixed,
        enableMaterialBackground = false,
        placement = {
            val controls = containers.firstOrNull { it.id == Instrument.CONTROLS.id }
            if (controls == null) Placement.none() else Placement.right(controls, 16.dp)
        },
    ) { Field(RESTORED_FIELD) }

    for (panel in listOf(Instrument.CONTROLS, Instrument.ANALYZER, Instrument.LAB)) {
        WindowContainer(
            id = panel.id,
            form = Form.Planar,
            defaultSize = WindowContainerSize(width = panel.width.dp, height = panel.height.dp),
            resizeType = ContainerResizeType.ContentSize,
            worldScale = WorldScale.Dynamic,
            enableMaterialBackground = false,
            placement = {
                val anchor = containers.firstOrNull { it.id == field.id || it.id == RESTORED_FIELD }
                    ?: containers.firstOrNull { it.id != panel.id }
                when {
                    anchor == null -> Placement.none()
                    panel == Instrument.CONTROLS -> Placement.left(anchor, 16.dp)
                    panel == Instrument.ANALYZER -> Placement.right(anchor, 16.dp)
                    else -> Placement.bottom(anchor, 8.dp)
                }
            },
        ) {
            panel.Track()
            PicoTheme {
                val size = Modifier.windowConstraints(width = panel.width.dp, height = panel.height.dp)
                when (panel) {
                    Instrument.CONTROLS -> ControlPanelWindow(size)
                    Instrument.ANALYZER -> AnalyzerWindow(size)
                    Instrument.LAB -> AdvisorWindow(size)
                    Instrument.FIELD -> error("Volume is the launch container")
                }
            }
        }
    }
}
