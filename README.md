# FieldLens — 空间电磁场与相控阵天线实验室

**FieldLens 2.1** 是面向 PICO OS 6 开发的原生空间天线实验室。左边调阵元间距、扫描角和加权窗，正前方看三维辐射方向图、随波束偏转的 E/H 三维切面丝带与阵列相位波前，右边同步核对二维极坐标切面和差值。求解、诊断、实验挑战和 JSON 阵列导入全程离线运行，不请求网络权限。

> **15 秒快速体验**：冷启动进入默认 4×4、5.80 GHz、18° / 25° 工况后，点左侧控制台的「自动演示」可一键观看四幕完整实验；也可手动依次点「锁定参考 A」「观察栅瓣」「消除栅瓣」「抑制旁瓣」，点「恢复 A」随时回到初态。

![FieldLens 2.1 三窗全景，PICO 模拟器 2560×1440 空间截图](vibelab_assets/2.1/screenshot-01-home.png)

|操作|间距|栅瓣|SLL|E / H 面半功率波束宽度|D₀|
|---|---|---|---:|---:|---:|
|锁定均匀加权 A|0.50λ|无|−11.9 dB|28° / 27°|17.1 dBi|
|只拉开间距|1.20λ|有（离面刺出 E/H 丝带）|−1.2 dB|13° / 12°|18.8 dBi|
|收回间距|0.50λ|无|−11.9 dB|28° / 27°|17.1 dBi|
|切换切比雪夫加权|0.50λ|无（3D 残影内直视旁瓣收缩）|−22.0 dB|33° / 31°|16.0 dBi|

对照第一行和最后一行：旁瓣压低了 10.1 dB，E 面主瓣展宽了 5°，方向性下降 1.1 dB。收间距消除空间栅瓣，换加权抑制旁瓣，两步解决的是不同的物理问题。

---

## 为什么必须做成 PICO OS 6 空间多窗口应用

平面相控阵的两条正交极坐标曲线都穿过主瓣，但空间栅瓣往往落在两个切面之外。2.1 版直接把与右侧极图同源的**青色 E 面、琥珀色 H 面三维切面丝带**贴到立体方向图表面：把间距拉到 `1.20λ` 时，不需要翻说明书，肉眼就能看到多余的强峰直接刺出双色切面之外。锁定参考 A 后，中央体积窗还会叠出 A 的**稀疏经纬三维残影**，切换切比雪夫加权时，旧旁瓣气泡和新主瓣展宽都在同一个三维空间里对照，同时两侧仪表保持原位可读。

FieldLens 基于 PICO Spatial SDK `6.3.4`，启动时在 `Shared Space` 展开三个窗口，主控台顶栏或体积工具条可随时展开第四个窗口：

- **中央 · 三维辐射场（`DefaultWindowContainer`，`Form.Volumetric`）**：支持拖转、缩放与四向预设视角，以及热力曲面、曲面网格、结构线框三种渲染模式。青色 E 面与琥珀色 H 面三维丝带随主瓣偏转；参考 A 锁定时自动叠加三维残影；底部阵元贴片用高度表示幅度加权，用 12 阶循环相位色呈现电扫渐进相移波前（可一键切回纯铜）。箭头与悬浮条报告离散网格采样峰。
- **左侧 · 控制台**：切换六类内置天线，调节俯仰角 $\theta_0$、方位角 $\varphi_0$、阵元间距 $d/\lambda$ 和四种幅度窗；提供一键四幕「自动演示」与「自动扫描」（任一手动操作立即接管）。「显示设置」支持 `20 / 30 / 40 dB` 动态范围、对数/线性标度及各层三维叠加开关。
- **右侧 · 分析仪**：青色 E 面、琥珀色 H 面极坐标曲线与中央三维丝带同源。虚线保留参考 A，实线实时跟随 B，下方对齐列出 SLL、E/H 宽与 D₀ 差值。切到「Smith」可精读按 50 Ω 归一化的 25 点教学近似阻抗轨迹。
- **下方 · 实验助教**：基于本地物理规则给出诊断与一键试参按钮；「实验挑战」包含三道自动评分工程题；「阵列 JSON」支持六元环与 128 阵元示例，以及剪贴板导入导出三维坐标和复权重。

[空间设计规范](DESIGN.md) · [2.0 → 2.1 实图对照与验收记录](VISUAL_REFACTOR.md)

---

## 核心物理引擎与功能清单

`com.bykite.fieldlens.rfengine` 不依赖 Android 或 PICO 运行时。单独复用求解器与三维叠加几何仅需 Kotlin 标准库，JSON 读写另用 Gson。平面阵利用对称性分解两轴阵列因子并补偿单精度舍入残差，自定义阵列走逐阵元直接复数求和。

1. **6 类内置天线拓扑**
   - `4×4 均匀平面相控阵`（5.80 GHz，16 振子，默认 $D_0 \approx 17.1\text{ dBi}$）
   - `8×8 毫米波高增益阵`（28.00 GHz，64 振子，窄笔形波束 $D_0 \approx 22.8\text{ dBi}$）
   - `半波偶极子天线`（2.40 GHz，水平全向，球面积分 $D_0 \approx 2.15\text{ dBi}$）
   - `四单元八木定向天线`（433 MHz，反射器 + 有源振子 + 双引向器端射阵）
   - `8 单元均匀圆阵（UCA）`（3.50 GHz，360° 方位角对称扫描）
   - `宽距线阵`（5.80 GHz，4 单元 $d = 1.20\lambda$ 栅瓣干涉实验）
2. **4 种幅度加权窗**
   - 均匀（Uniform）、逆 DFT 精确求解的 **Dolph-Chebyshev 切比雪夫**（4×4 默认工况 SLL 从 `-11.9 dB` 压至 `-22.0 dB`）、汉明（Hamming）与二项式（Binomial）。
3. **三维叠加几何与栅瓣判据**
   - `FieldOverlayGeometry` 与 `RfPhysicsEngine` 共用主切面正交基向量与半径映射，分别构造 E/H 双交叉丝带、Reference A 稀疏经纬残影与 12 阶循环相位色轮。
   - 平面阵检查倒格矢可视空间条件 $\min_{(m,n)\neq(0,0)} \sqrt{(u_0 + m/d)^2 + (v_0 + n/d)^2} \le 0.995$；四元线阵按扫描投影约束 $1/d-|u_0|\le 0.995$。圆阵与自定义点集不套用规则阵栅瓣判据。
4. **开放式二次开发（FieldLens Array Spec v1）**
   - 通过 JSON 交换 1–128 个三维阵元坐标与复权重，详见 [docs/ARRAY_SPEC_V1.md](docs/ARRAY_SPEC_V1.md)。

> **物理模型边界说明**：远场三维方向图与球面积分 $D_0$、HPBW、SLL 按经典天线理论解析阵列因子与单元方向图乘积定理实时计算；Smith 阻抗圆图与 VSWR 为结合大角扫描失配与栅瓣惩罚项的**教学近似模型**，用于帮助建立参数与匹配趋势的直观联系，不替代全波电磁仿真（FDTD / MoM）或矢量网络分析仪（VNA）实测。

---

## 工程目录结构

```text
FieldLens/
├── app/src/main/java/com/bykite/fieldlens/
│   ├── FieldLensApplication.kt    # SpatialApp 入口注册
│   ├── LaunchActivity.kt          # 主入口 Activity
│   ├── Main.kt                    # 4 个空间窗口容器与 Placement 相对排布
│   ├── FieldLensStore.kt          # 跨窗口 StateFlow 状态同步、4 幕自动演示与心跳探针
│   ├── rfengine/                  # 纯 Kotlin 射频物理与几何包（零 Android 依赖）
│   │   ├── AntennaModels.kt       # 拓扑、参数、网格、丝带与诊断数据契约
│   │   ├── RfPhysicsEngine.kt     # 阵列因子、球面积分 D0、切比雪夫权重、3D 网格与 Smith 模型
│   │   ├── FieldOverlayGeometry.kt# 3D E/H 切面丝带、Reference A 残影与 12 阶相位色轮
│   │   ├── RfAdvisorEngine.kt     # 离线物理诊断、实验挑战评分
│   │   └── ArraySpec.kt           # JSON 阵列编解码与校验
│   ├── spatial/
│   │   ├── FieldGeometry.kt       # 角网、色带、坐标盘与阵元足迹
│   │   └── RfVolumeStage.kt       # Form.Volumetric 3D 舞台（可扩展实体池 + 叠加层管理）
│   └── ui/
│       ├── ThemeTokens.kt         # 色彩、字号、数值格式与通用按钮
│       ├── ControlPanelWindow.kt  # 主控调参、一键演示与显示设置面板
│       ├── AnalyzerWindow.kt      # E/H 极坐标、A/B 差值与 Smith 圆图分析仪
│       └── AdvisorWindow.kt       # 规则诊断、引导挑战与 JSON 阵列面板
├── app/src/test/java/com/bykite/fieldlens/  # 43 项求解器、叠加几何、会话与 JSON 回归测试
├── scripts/RfBenchmark.java       # 桌面 JVM 求解性能基准
├── scripts/soak_30min.ps1         # PICO Emulator 30 分钟连续稳定性自动化压测脚本
├── docs/ARRAY_SPEC_V1.md          # 开源阵列扩展规范与示例
├── docs/BENCHMARK.md              # 桌面求解耗时三轮复测记录
└── vibelab_assets/                # 应用图标、宣传海报与 2560×1440 模拟器空间截图
```

---

## 编译、测试与运行方式

### 环境要求

- JDK 21
- Android SDK `API 35` / `API 36`（`minSdk = 35`, `targetSdk = 35`, ABI `arm64-v8a`）
- PICO Spatial SDK BOM `6.3.4`（Gradle 自动拉取）
- PICO OS `6.3.0` 真机或 **PICO Emulator 6.3.0** + `@picoxr/pico-cli`

### 1. 运行纯 JVM 射频与几何单元测试

```bash
./gradlew :app:testDebugUnitTest
```

**43 项 JVM 测试**覆盖平面阵与直接复数求和逐点对照、半波偶极子 `2.15 dBi` 基准、线阵斜扫、3D E/H 切面丝带与极图一致性、离面栅瓣存在性数学证明、Reference A 稀疏残影边界与标度同步、12 阶相位卷绕、德语区域诊断/JSON 往返、4 幕自动演示状态机与手调/切标度即时接管。

2.1.0 桌面 JVM 单次求解中位数（三轮中位数取中位数）：4×4 为 `0.407 ms`，8×8 为 `0.599 ms`，校验和与分配量较 1.1 / 2.0 保持不变。计时不含模型上传或渲染。[测量方法与三轮数据](docs/BENCHMARK.md)。

### 2. 编译 Debug APK 并部署到 PICO Emulator

```bash
./gradlew :app:assembleDebug
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --replace -d emulator-5554
pico-cli app launch com.bykite.fieldlens -d emulator-5554
```

### 3. 30 分钟连续稳定性压测

安装 APK 后运行 `pwsh -File scripts/soak_30min.ps1 -Device emulator-5554 -DurationSeconds 1860 -CycleSeconds 54`。脚本校验设备与本地 APK 的 SHA-256，冷启动并等待三窗与三维场景就绪后拍摄首帧，周期循环回读参考锁定、栅瓣、加权、恢复、扫描与预设切换状态，并将内存采样与全程过滤日志写入 `shots/soak-<时间>/`。

- **2.1.0（2026-12-14，PICO Emulator 6.3.0）**：连续运行 **1,943 秒（32 分 23 秒）**通过，30 次采样同 PID `27640`，32 次心跳（末次 `uptime=1923s sims=2428`）与 25 次状态回读，PSS `228.0 → 226.9 MiB`（峰值 `244.0 MiB`），四张阶段截图（含冷启动三窗首帧）完整，过滤日志零崩溃、零 ANR、零 3D 更新错误。详见[验收记录](VISUAL_REFACTOR.md)。
- **2.0.0 基线（2026-12-12，PICO Emulator 6.3.0）**：连续运行 31 分 30 秒，31 次采样同 PID 21203，31 次心跳与 26 次状态回读，PSS `214.4 → 220.8 MiB`（峰值 `221.2 MiB`），过滤日志零目标错误。详见[验收记录](VISUAL_REFACTOR.md)。

---

## 开源协议

本项目基于 [Apache License 2.0](LICENSE) 开源，欢迎高校电磁场与天线课程、研究小组及空间计算开发者复用 `com.bykite.fieldlens.rfengine` 纯 Kotlin 物理与几何包，或按 `FieldLens Array Spec v1` 扩展自定义阵列。
