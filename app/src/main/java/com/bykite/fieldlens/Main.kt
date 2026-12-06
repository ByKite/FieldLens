package com.bykite.fieldlens

import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bykite.fieldlens.spatial.RfVolumeStage
import com.bykite.fieldlens.ui.AdvisorWindow
import com.bykite.fieldlens.ui.AnalyzerWindow
import com.bykite.fieldlens.ui.ControlPanelWindow
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.Placement
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.foundation.dsl.WorldScale
import com.pico.spatial.ui.platform.resize.ContainerResizeType

const val WINDOW_RF_VOLUME_ID = "rf_volume"
const val WINDOW_RF_ANALYZER_ID = "rf_analyzer"
const val WINDOW_RF_ADVISOR_ID = "rf_advisor"

private val VOLUME_BOX_SIZE = 840.dp

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        // 1. Main Planar Control Console (Default Launch Container - Center)
        DefaultWindowContainer {
            PicoTheme {
                ControlPanelWindow(
                    modifier = Modifier.windowConstraints(
                        width = 810.dp,
                        height = 690.dp,
                    )
                )
            }
        }

        // 2. True 3D Volumetric Radiation Pattern & Phased Array Stage (Left Wing)
        WindowContainer(
            id = WINDOW_RF_VOLUME_ID,
            resizeType = ContainerResizeType.ContentSize,
            defaultSize = WindowContainerSize(
                width = VOLUME_BOX_SIZE,
                height = VOLUME_BOX_SIZE,
                depth = VOLUME_BOX_SIZE,
            ),
            form = Form.Volumetric,
            worldScale = WorldScale.Fixed,
            enableMaterialBackground = false,
            placement = {
                val anchor = containers.firstOrNull {
                    it.id != WINDOW_RF_VOLUME_ID &&
                        it.id != WINDOW_RF_ANALYZER_ID &&
                        it.id != WINDOW_RF_ADVISOR_ID
                } ?: containers.firstOrNull()
                if (anchor != null) Placement.left(anchor, 14.dp) else Placement.none()
            },
        ) {
            PicoTheme {
                RfVolumeStage(
                    modifier = Modifier.windowConstraints(
                        width = VOLUME_BOX_SIZE,
                        height = VOLUME_BOX_SIZE,
                        depth = VOLUME_BOX_SIZE,
                    )
                )
            }
        }

        // 3. Dedicated Polar E/H Cut & Smith Impedance Analyzer Window (Right Wing)
        WindowContainer(
            id = WINDOW_RF_ANALYZER_ID,
            resizeType = ContainerResizeType.ContentSize,
            defaultSize = WindowContainerSize(width = 500.dp, height = 690.dp),
            form = Form.Planar,
            worldScale = WorldScale.Dynamic,
            enableMaterialBackground = true,
            placement = {
                val anchor = containers.firstOrNull {
                    it.id != WINDOW_RF_VOLUME_ID &&
                        it.id != WINDOW_RF_ANALYZER_ID &&
                        it.id != WINDOW_RF_ADVISOR_ID
                } ?: containers.firstOrNull()
                if (anchor != null) Placement.right(anchor, 14.dp) else Placement.none()
            },
        ) {
            PicoTheme {
                AnalyzerWindow(
                    modifier = Modifier.windowConstraints(width = 500.dp, height = 690.dp)
                )
            }
        }

        // 4. Dedicated Offline AI RF Advisor, Guided Lab Challenges & JSON Spec Window
        WindowContainer(
            id = WINDOW_RF_ADVISOR_ID,
            resizeType = ContainerResizeType.ContentSize,
            defaultSize = WindowContainerSize(width = 480.dp, height = 690.dp),
            form = Form.Planar,
            worldScale = WorldScale.Dynamic,
            enableMaterialBackground = true,
            placement = {
                val analyzer = containers.firstOrNull { it.id == WINDOW_RF_ANALYZER_ID }
                val anchor = analyzer ?: containers.firstOrNull { it.id != WINDOW_RF_ADVISOR_ID }
                if (anchor != null) Placement.right(anchor, 14.dp) else Placement.none()
            },
        ) {
            PicoTheme {
                AdvisorWindow(
                    modifier = Modifier.windowConstraints(width = 480.dp, height = 690.dp)
                )
            }
        }
    }
