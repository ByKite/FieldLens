# FieldLens — 空间电磁场与相控阵天线实验室

**FieldLens 3.0** 把一块 4×4 相控阵天线放进 PICO OS 6 的共享空间。你想把信号送向蓝色三角，白圈方向却几乎同样强。点蓝色把手，让天线靠近。白圈暗了，多出来的那束信号去哪了？

![PICO 模拟器实录。白圈只剩 0.06%，橙色菱形指向的方向仍有 36%](vibelab_assets/3.0/screenshot-03-section.png)

点「自动演示」观察全过程，或直接拖动把手、点选波束。进入「工作台」可以换阵型、调整加权或导入自己的阵列。首课使用理想远场模型，所有读数均由本机计算。

## 第一个实验

1. 先看 0.90λ 下的两束信号。三角是指定方向，圆圈是固定观察方向，菱形标出检查区里最强的方向。三维曲面的半径与颜色都表示相对全局峰值的场幅，显示下限 −24 dB，等值线相隔 3 dB。百分比用目标方向的功率作分母，取 100 × 10^(相对 dB / 10)。
2. 点蓝色把手，把间距调到 0.67λ。圆圈里的响应显著变弱，菱形已经移开。点橙色菱形或波束尖端，外壳会变透明，露出里面的截面。也可以再点一次把手或选「查看最强方向」。截面通过目标和菱形，边界是远场幅值，内部色带是径向刻度。右窗橙色表示检查区。
3. 再点把手试 0.50λ。原测点反而更亮，整个检查区的最强响应却降低了。保留剖面时，白色轮廓显示上一次 0.67λ 均匀加权的方向图。两幅图分别以自身峰值归一化。[查看前后对照](vibelab_assets/3.0/screenshot-04-comparison.png)。
4. 左窗把四列复振幅画成同一周期的波形。每列在同一时间的值相加就是右边的合成波，功率读数另计单元方向性。点「原理」看相量。切换切比雪夫加权后再判断，旁向信号更小是否值得牺牲主束宽度？

|均匀加权|固定方向相对目标|检查区最强相对目标|主束第一剖面宽度|课程判定|
|---|---:|---:|---:|---|
|0.90λ|−0.04 dB|+0.02 dB|17.4°|几乎等强的两束|
|0.67λ|−32.35 dB|−4.40 dB|22.8°|原测点变暗，仍有强峰|
|0.65λ|−19.09 dB|−5.41 dB|23.4°|副本中心已出界，仍未达标|
|0.50λ|−15.79 dB|−10.08 dB|29.2°|三项达标|

## 读数定义

- 阵面 XZ，法线 +Y，方向余弦 u = sinθ cosφ，v = sinθ sinφ。频率 5.8 GHz，设定方向 T 为 36° / 20°。圆圈方向 P 为 (u₀−1/0.90, v₀)，取上半球。在阵列坐标中 T 和 P 始终固定。改变 d/λ 时重算逐元激励相位，拖转模型只改变视角。
- 右窗电平为 20 log₁₀(|F|/|F(T)|)。检查区取与 T 相差至少 45° 的上半球，包含边界。达标须同时满足区内最大值 ≤ −9 dB、过目标侧峰的第一正交剖面半功率宽度 ≤ 31°，且不存在可见的非零阶副本。该宽度与点菱形后看到的剖面可能来自不同平面。
- 设 s = d/λ。非零整数阶 (m,n) 满足 (u₀+m/s)²+(v₀+n/s)² ≤ 1 时副本中心在可见圆内，等号表示与地平线相切。线阵仅约束 u。保守间距提示适用于所有方位。自定义阵列不套用规则阵的几何判据。
- 贴片采用经验单元因子，上半球为 cos(θ)^0.85，下半球为 0.08 |cosθ|。乘以阵列因子得到标量远场。规则阵在方向余弦上细化峰位，球面积分在 cosθ 上使用 Clenshaw–Curtis 求积，剖面取 1° 样点并插值求半功率交点。模型忽略互耦、极化、真实材料、房间和接收机。显示半径不表示信号传播距离。
- 工作台的全空间次峰是网格局部峰估计，主瓣排除角按较宽剖面的 1.25 倍并限幅。贴片阵将上半球次峰与下半球最强值分开报告。切比雪夫 25 dB 是一维理想阵因子设计值。Smith 圆图只演示独立的 55 Ω 串联谐振负载，Q = 5.2，参考阻抗 50 Ω，读数不参与评分。

## 工作台

「工作台」保留 4×4、8×8、宽距线阵、半波偶极子、等效八木和圆阵，支持均匀、切比雪夫、汉明和二项式加权。锁定参考 A 后可观察两条正交剖面和 A 的三维轮廓。返回「空间实验」后，同一进程内可恢复工作台参数。实验助教提供规则诊断、三道挑战与 [Array Spec v1](docs/ARRAY_SPEC_V1.md) 导入导出，限 1–128 个阵元。应用离线运行。

[旧版空间设计](DESIGN.md) · [2.0 → 2.1 实图对照与验收](VISUAL_REFACTOR.md)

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
│   │   ├── FieldOverlayGeometry.kt# 3D 正交切面丝带、Reference A 残影与 12 阶相位色轮
│   │   ├── RfAdvisorEngine.kt     # 离线物理诊断、实验挑战评分
│   │   └── ArraySpec.kt           # JSON 阵列编解码与校验
│   ├── spatial/
│   │   ├── FieldGeometry.kt       # 角网、色带、坐标盘与阵元足迹
│   │   └── RfVolumeStage.kt       # Form.Volumetric 3D 舞台（可扩展实体池 + 叠加层管理）
│   └── ui/
│       ├── ThemeTokens.kt         # 色彩、字号、数值格式与通用按钮
│       ├── LessonWindow.kt        # 首课、固定探针、半球图与相量
│       ├── ControlPanelWindow.kt  # 主控调参、一键演示与显示设置面板
│       ├── AnalyzerWindow.kt      # 正交极坐标、A/B 差值与 Smith 圆图分析仪
│       └── AdvisorWindow.kt       # 规则诊断、引导挑战与 JSON 阵列面板
├── app/src/test/java/com/bykite/fieldlens/  # 求解器、叠加几何、会话与 JSON 回归测试
├── scripts/RfBenchmark.java       # 桌面 JVM 求解性能基准
├── scripts/soak_30min.ps1         # PICO Emulator 30 分钟连续稳定性自动化压测脚本
├── docs/ARRAY_SPEC_V1.md          # 开源阵列扩展规范与示例
├── docs/BENCHMARK.md              # 桌面求解耗时三轮复测记录
└── vibelab_assets/                # 应用图标、宣传海报与 2560×1440 模拟器空间截图
```

---

## 编译、测试与运行方式

### 环境要求

- Gradle 构建使用 JDK 17，桌面基准使用 JDK 21
- Android SDK `API 35` / `API 36`（`minSdk = 35`, `targetSdk = 35`, ABI `arm64-v8a`）
- PICO Spatial SDK BOM `6.3.4`（Gradle 自动拉取）
- PICO OS `6.3.0` 真机或 **PICO Emulator 6.3.0** + `@picoxr/pico-cli`

### 1. 运行纯 JVM 射频与几何单元测试

```bash
./gradlew :app:testDebugUnitTest
```

JVM 测试覆盖首课数值、模式切换、相量、平面阵与直接复数求和逐点对照、半波偶极子 `2.15 dBi` 基准、线阵斜扫、3D 正交切面丝带与极图一致性、离面栅瓣存在性数学证明、Reference A 稀疏残影边界与标度同步、12 阶相位卷绕、德语区域诊断/JSON 往返、4 幕自动演示状态机与手调/切标度即时接管。

[历史基准及 Java 源文件运行方式](docs/BENCHMARK.md)。编译 Debug 后将 Kotlin 编译输出和 kotlin-stdlib 放入 CLASSPATH。运行 `java scripts/RfBenchmark.java` 得到每轮桌面耗时与分配量。用 `java scripts/RfReference.java | python scripts/verify_reference.py` 独立核对 72 组面阵、首课两种窗各 41 个间距及 3 个工作台工况。需另备 NumPy 与 SciPy，均不进入应用。参考程序采用 160 点 Gauss–Legendre 分半球积分、720 个方位角、连续寻峰和半功率求根。该检查只检验理想模型数值精度，无法外推到真实天线。

### 2. 编译独立包名的 Debug APK 并部署到 PICO Emulator

```bash
./gradlew :app:assembleDebug
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --replace -d emulator-5554
pico-cli app launch com.bykite.fieldlens.preview -d emulator-5554
```

### 3. 30 分钟连续稳定性压测

安装 APK 后运行 `pwsh -File scripts/soak_30min.ps1 -Device emulator-5554 -DurationSeconds 1860 -CycleSeconds 54`。脚本校验设备与本地 APK 的 SHA-256，冷启动并等待三窗与三维场景就绪后拍摄首帧，周期循环回读参考锁定、栅瓣、加权、恢复、扫描与预设切换状态，并将内存采样与全程过滤日志写入 `shots/soak-<时间>/`。

- **3.0.0（2026-12-16，PICO 模拟器）**：61 项 JVM 测试、157 组独立数值核对通过。模拟控制器完成 30 次端点拖动与 30 次峰值点选。稳定性测试中 ADB 断开，原脚本退出。重新连接后核对同一进程并补跑剩余操作，设备日志记录 1,863 秒内共 31 次心跳，未检出崩溃、ANR 或三维更新错误。这些数据来自独立包名的 Debug 版本，尚未在实体头显上验证。
- **2.1.0（2026-12-14，PICO Emulator 6.3.0）**：连续运行 **1,943 秒（32 分 23 秒）**通过，30 次采样同 PID `27640`，32 次心跳（末次 `uptime=1923s sims=2428`）与 25 次状态回读，PSS `228.0 → 226.9 MiB`（峰值 `244.0 MiB`），四张阶段截图（含冷启动三窗首帧）完整，过滤日志零崩溃、零 ANR、零 3D 更新错误。详见[验收记录](VISUAL_REFACTOR.md)。
- **2.0.0 基线（2026-12-12，PICO Emulator 6.3.0）**：连续运行 31 分 30 秒，31 次采样同 PID 21203，31 次心跳与 26 次状态回读，PSS `214.4 → 220.8 MiB`（峰值 `221.2 MiB`），过滤日志零目标错误。详见[验收记录](VISUAL_REFACTOR.md)。

---

## 开源协议

本项目基于 [Apache License 2.0](LICENSE) 开源，欢迎高校电磁场与天线课程、研究小组及空间计算开发者复用 `com.bykite.fieldlens.rfengine` 纯 Kotlin 物理与几何包，或按 `FieldLens Array Spec v1` 扩展自定义阵列。
