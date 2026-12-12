# FieldLens Array Spec v1（开放阵列扩展规范）

打开「实验助教 → 阵列 JSON」。点「导入示例」看六元环，或点「128 阵元」载入 16×8 平面阵。也可以先复制下方示例，再点「剪贴板导入」。预览图是 XZ 投影，Y 坐标相异的阵元可能重合，求解仍使用三维坐标。导入阵列会停止扫描、清除参考 A 并退出挑战。

点「复制完整 JSON」导出当前阵列。「恢复 4×4」回到默认实验。`com.bykite.fieldlens.rfengine` 可在普通 JVM 上使用；单独复用 `ArraySpec.kt` 编解码器时需引入 `com.google.code.gson:gson:2.10.1`。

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
| `elements` | Array | 是 | 1–128 个阵元。全部参与求解，3D 振子池初始为 64 个，按需扩展至 128 个。 |
| `elements[].x` | Number | 是 | X 轴归一化位置（单位 $\lambda$，范围 `[-10, 10]`） |
| `elements[].y` | Number | 否 | Y 轴高度偏移（单位 $\lambda$，缺省 `0.0`，支持立体共形阵与双层阵） |
| `elements[].z` | Number | 是 | Z 轴归一化位置（单位 $\lambda$，范围 `[-10, 10]`） |
| `elements[].amp` | Number | 否 | 阵元激励幅度权重（范围 `[0, 10]`，缺省 `1.0`） |
| `elements[].phaseDeg` | Number | 否 | 阵元静态初始相位（单位度，缺省 `0.0`）。导入时先按 360° 取余再转为弧度，导出不保留整圈数。 |

输入最多 65,536 个字符。三轴坐标均在 `[-10, 10]` 内，至少一个阵元的幅度大于零。数值用小数点 `.`，也接受科学计数法；不要用引号包裹数字。重复字段、越界值、残缺阵元或文档末尾的多余内容会导致整次导入失败，当前实验保留。

预设导出当前阵元坐标和有效激励。自定义阵列导出原始静态相位，避免再次导入时重复叠加扫描相位。格式 v1 不保存扫描角、单元方向图或阻抗数据；自定义阵列使用贴片单元方向图，不对任意点集做规则网格栅瓣判定。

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
