# FieldLens Array Spec v1（开放阵列扩展规范）

FieldLens 的射频计算层（`com.bykite.fieldlens.rfengine`）为位于 `:app` 内的纯 Kotlin 无 Android 依赖物理包，对外开放轻量 JSON 阵列描述协议 **FieldLens Array Spec v1**。高校师生、通信与微波方向开发者无需改写源码，只需按本规范构造三维阵元坐标与复激励权重，即可通过应用内「AI 射频工程助教 → JSON 二次开发 → 从剪贴板导入 JSON」直接在 PICO OS 6 空间体积窗中实时渲染三维辐射方向图。

## 1. 坐标系约定（右手 Y-up）

FieldLens 与 PICO Spatial SDK 保持一致的右手 Y-up 三维坐标系：

- **`+Y` 轴**：阵列法向（Broadside / 天顶方向，$\theta = 0^\circ$）。
- **`XZ` 平面**：常见平面阵列所在基底面，$\varphi$ 为水平方位角（$x = \sin\theta\cos\varphi,\ y = \cos\theta,\ z = \sin\theta\sin\varphi$）。
- **坐标单位**：全部以工作波长 $\lambda$ 归一化（例如半波长间距写 `0.50`）。

## 2. JSON 字段定义

```json
{
  "name": "6元六边形环形阵 (Custom)",
  "elements": [
    {"x": 0.500, "y": 0.000, "z": 0.000, "amp": 1.000, "phaseDeg": 0.0},
    {"x": 0.250, "y": 0.000, "z": 0.433, "amp": 1.000, "phaseDeg": 0.0},
    {"x": -0.250, "y": 0.000, "z": 0.433, "amp": 1.000, "phaseDeg": 0.0},
    {"x": -0.500, "y": 0.000, "z": 0.000, "amp": 1.000, "phaseDeg": 0.0},
    {"x": -0.250, "y": 0.000, "z": -0.433, "amp": 1.000, "phaseDeg": 0.0},
    {"x": 0.250, "y": 0.000, "z": -0.433, "amp": 1.000, "phaseDeg": 0.0}
  ]
}
```

| 字段 | 类型 | 必填 | 取值范围与说明 |
|---|---|---|---|
| `name` | String | 否 | 阵列显示名称（1–64 字符，缺省为 `Custom Array`） |
| `elements` | Array | 是 | 阵元列表，数量范围 `1..128`（3D 物理振子池同屏渲染前 64 个，所有阵元均参与电磁阵列因子精确求值） |
| `elements[].x` | Number | 是 | X 轴归一化位置（单位 $\lambda$，范围 `[-10, 10]`） |
| `elements[].y` | Number | 否 | Y 轴高度偏移（单位 $\lambda$，缺省 `0.0`，支持立体共形阵与双层阵） |
| `elements[].z` | Number | 是 | Z 轴归一化位置（单位 $\lambda$，范围 `[-10, 10]`） |
| `elements[].amp` | Number | 否 | 阵元激励幅度权重（范围 `[0, 10]`，缺省 `1.0`） |
| `elements[].phaseDeg` | Number | 否 | 阵元静态初始相位（单位度，缺省 `0.0`） |

> 数值格式采用国际标准小数点（`.`），导出接口统一按 `Locale.US` 序列化，确保跨语言环境稳定往返解析。

## 3. 更多可直接复制导入的拓扑示例

### 3.1 非均匀稀疏 5 元交叉阵（Cross Array）

```json
{
  "name": "5元稀疏交叉阵",
  "elements": [
    {"x": 0.000, "y": 0.000, "z": 0.000, "amp": 1.000, "phaseDeg": 0.0},
    {"x": 0.550, "y": 0.000, "z": 0.000, "amp": 0.780, "phaseDeg": 0.0},
    {"x": -0.550, "y": 0.000, "z": 0.000, "amp": 0.780, "phaseDeg": 0.0},
    {"x": 0.000, "y": 0.000, "z": 0.550, "amp": 0.780, "phaseDeg": 0.0},
    {"x": 0.000, "y": 0.000, "z": -0.550, "amp": 0.780, "phaseDeg": 0.0}
  ]
}
```

### 3.2 立体双层端射相控微阵（3D Stacked Array）

```json
{
  "name": "双层立体 4 元相控微阵",
  "elements": [
    {"x": -0.250, "y": 0.000, "z": 0.000, "amp": 1.000, "phaseDeg": 0.0},
    {"x": 0.250, "y": 0.000, "z": 0.000, "amp": 1.000, "phaseDeg": -45.0},
    {"x": -0.250, "y": 0.250, "z": 0.000, "amp": 0.850, "phaseDeg": -90.0},
    {"x": 0.250, "y": 0.250, "z": 0.000, "amp": 0.850, "phaseDeg": -135.0}
  ]
}
```

## 4. Kotlin 二次开发复用示例

开发者可直接复用 `RfPhysicsEngine` 在 JVM 单元测试、桌面工具或自定义 PICO Spatial 场景中计算 3D 方向图与球面网格：

```kotlin
val params = SimulationParams(
    preset = ArrayPreset.PA_8X8_28G,
    frequencyGhz = 28.0f,
    spacingLambda = 0.50f,
    steerThetaDeg = 25f,
    steerPhiDeg = 30f,
    windowFunction = WindowFunction.CHEBYSHEV,
)
val result = RfPhysicsEngine.simulate(params)
println("D0=${result.metrics.directivityDbi} dBi, SLL=${result.metrics.peakSidelobeDb} dB")
```
