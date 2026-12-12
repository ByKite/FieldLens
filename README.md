# FieldLens — 空间电磁场与相控阵天线实验室

**FieldLens 2.0** 是 PICO OS 6 上的原生天线实验室。左边改阵元间距，正前方看哪些方向冒出了额外的波瓣，右边核对切面和读数。仿真、诊断、挑战和阵列导入都可以离线使用。

> **第一次试用**：从默认 4×4、5.80 GHz、18° / 25° 开始，依次点「锁定参考 A」「观察栅瓣」「消除栅瓣」「抑制旁瓣」。点「恢复 A」可回到第一次测算的工况。

![FieldLens 2.0 三窗全景，PICO 模拟器空间截图](vibelab_assets/2.0/screenshot-01-home.png)

|操作|间距|栅瓣|SLL|E / H 面半功率波束宽度|D₀|
|---|---|---|---:|---:|---:|
|锁定均匀加权 A|0.50λ|无|−11.9 dB|28° / 27°|17.1 dBi|
|只改变间距|1.20λ|有|−1.2 dB|13° / 12°|18.8 dBi|
|收回间距|0.50λ|无|−11.9 dB|28° / 27°|17.1 dBi|
|改用切比雪夫加权|0.50λ|无|−22.0 dB|33° / 31°|16.0 dBi|

看最后两行：旁瓣低了 10.1 dB，E 面主瓣宽了 5°，方向性下降了 1.1 dB。收间距和改加权解决的是两个不同的问题。

---

## 为什么做成 PICO OS 6 空间多窗口应用

平面相控阵的两条极坐标曲线都穿过主瓣，却不一定穿过每个栅瓣。转动体积窗里的方向图，能找到切面以外的峰；仪表保持原位，方便核对波束宽度和旁瓣电平。

FieldLens 使用 PICO Spatial SDK `6.3.4`。启动时在 `Shared Space` 展开三个窗口，主控台顶栏可以打开第四个窗口：

- **中央 · 三维辐射场（`DefaultWindowContainer`，`Form.Volumetric`）**：拖转或缩放方向图，切换热力曲面、曲面网格、结构线框。实环和虚环是模型局部 XZ、XY 坐标参考。箭头与悬浮角度指向网格采样峰，可能与设定角不同。贴片高度反映相对激励幅度。
- **左侧 · 控制台**：切换六种预设，调节俯仰角、方位角、阵元间距和幅度窗。自动扫描期间手动调参会停扫。「显示设置」可切换对数 dB 和线性场强。看偶极子轴向零点，推荐用线性场强和俯视。
- **右侧 · 分析仪**：青色是 E 面，琥珀色是 H 面。虚线 A 和实线 B 各按自身空间峰值归一化。表格给出 SLL、E/H 面宽度和 D₀ 的差值。点「Smith」放大按 50 Ω 归一化的教学近似阻抗图。
- **下方 · 实验助教**：根据本地规则解释诊断，给出可直接试用的参数。「实验挑战」有三个自动评分任务。「阵列 JSON」可导入六元环、128 阵元示例，或通过剪贴板交换坐标与复权重。

[空间设计规范](DESIGN.md) · [实图迭代与验收记录](VISUAL_REFACTOR.md)

---

## 核心物理引擎与功能清单

`com.bykite.fieldlens.rfengine` 不依赖 Android 运行时。单独复用求解器只需 Kotlin 标准库；JSON 编解码另用 Gson。平面阵利用对称性分别计算两轴的阵列因子，再修正单精度激励的舍入误差。自定义阵列仍逐阵元做复数求和。

1. **6 类内置天线拓扑**
   - `4×4 均匀平面相控阵`（5.80 GHz，16 振子，默认 $D_0 \approx 17.1\text{ dBi}$）
   - `8×8 毫米波高增益阵`（28.00 GHz，64 振子，窄笔形波束 $D_0 \approx 22.8\text{ dBi}$）
   - `半波偶极子天线`（2.40 GHz，水平全向，球面积分 $D_0 \approx 2.15\text{ dBi}$）
   - `四单元八木定向天线`（433 MHz，反射器 + 有源振子 + 双引向器端射结构）
   - `8 单元均匀圆阵（UCA）`（3.50 GHz，360° 方位角对称扫描）
   - `宽间距相干干涉阵（栅瓣实验）`（5.80 GHz，$d = 1.20\lambda$，直观呈现空间栅瓣产生与收敛）
2. **4 种阵元幅度加权窗**
   - 均匀加权（Uniform）、精确逆 DFT 求解的 **Dolph-Chebyshev 切比雪夫加权**（4×4 相控阵 SLL 从 `-11.9 dB` 压低至 `-22.0 dB`）、汉明窗（Hamming）与二项式窗（Binomial）。
3. **栅瓣判定与切面**
   - 平面阵检查 $\min_{(m,n)\neq(0,0)} \sqrt{(u_0 + m/d)^2 + (v_0 + n/d)^2} \le 0.995$。这里 $d$ 是以波长为单位的阵元间距，$u_0,v_0$ 分别是扫描方向在 X、Z 轴上的方向余弦。四元线阵只约束 X 轴，判据为 $1/d-|u_0|\le 0.995$。圆阵和自定义点集不套用这两条规则。
   - 平面阵、线阵和自定义阵列围绕网格采样的主峰构造正交切面，偶极子、八木和圆阵取垂直与水平切面。每个切面按 1° 步长采样，HPBW 和 SLL 受采样分辨率限制。
4. **开放式二次开发（FieldLens Array Spec v1）**
    - 支持从剪贴板导入、导出三维阵元坐标和复权重。范围、精度与示例见 [docs/ARRAY_SPEC_V1.md](docs/ARRAY_SPEC_V1.md)。

> **物理模型边界说明**：为保证在移动空间设备上实时响应滑块与自动扫描，FieldLens 采用解析三维阵列因子与单元方向图乘积定理求解远场辐射方向图；Smith 阻抗圆图与 VSWR 读数为融合大角扫描失配与栅瓣惩罚项的**教学近似模型**，用于呈现阵元间距与扫描角对端口匹配的影响趋势，不替代全波电磁仿真（FDTD / MoM）或矢量网络分析仪（VNA）实测。

---

## 工程目录结构

```text
FieldLens/
├── app/src/main/java/com/bykite/fieldlens/
│   ├── FieldLensApplication.kt    # SpatialApp 入口注册
│   ├── LaunchActivity.kt          # 主入口 Activity
│   ├── Main.kt                    # 4 个空间窗口容器与 Placement 相对空间排布
│   ├── FieldLensStore.kt          # 跨窗口原子 StateFlow 状态同步与周期心跳探针
│   ├── rfengine/                  # 纯 Kotlin 射频物理引擎（可独立脱离 Android 复用）
│   │   ├── AntennaModels.kt       # 阵列拓扑、仿真参数、网格与诊断数据模型
│   │   ├── RfPhysicsEngine.kt     # 阵列因子、球面积分 D0、切比雪夫权重、3D 网格与 Smith 模型
│   │   ├── RfAdvisorEngine.kt     # 离线物理诊断、实验挑战评分
│   │   └── ArraySpec.kt           # JSON 阵列读写与输入校验
│   ├── spatial/
│   │   ├── FieldGeometry.kt       # 角网、色带、参考盘和阵元尺寸
│   │   └── RfVolumeStage.kt       # Form.Volumetric 3D 渲染舞台（可扩展实体池 + 实时网格更新）
│   └── ui/
│       ├── ThemeTokens.kt         # 色彩、字号、数值和按钮
│       ├── ControlPanelWindow.kt  # 主控调参面板
│       ├── AnalyzerWindow.kt      # E/H 极坐标与 Smith 圆图分析仪
│       └── AdvisorWindow.kt       # 规则诊断、引导实验与 JSON 面板
├── app/src/test/java/com/bykite/fieldlens/  # 求解器、会话状态和 JSON 回归测试
├── scripts/RfBenchmark.java       # 桌面 JVM 求解性能基准
├── docs/ARRAY_SPEC_V1.md          # 开源阵列扩展规范与示例
├── scripts/soak_30min.ps1         # PICO Emulator 30 分钟连续稳定性自动化压测脚本
└── vibelab_assets/                # 应用图标、宣传海报与 2560×1440 模拟器空间截图
```

---

## 编译、测试与运行方式

### 环境要求

- JDK 21
- Android SDK `API 35` / `API 36`（`minSdk = 35`, `targetSdk = 35`, ABI `arm64-v8a`）
- PICO Spatial SDK BOM `6.3.4`（Gradle 自动拉取）
- PICO OS `6.3.0` 真机或 **PICO Emulator 6.3.0** + `@picoxr/pico-cli`

### 1. 运行纯 JVM 射频物理单元测试

```bash
./gradlew :app:testDebugUnitTest
```

**27 项 JVM 测试**覆盖同角度对照、平面阵与直接复数求和的一致性、半波偶极子 `2.15 dBi` 基准、线阵斜扫、过期结果拦截、A/B 恢复、挑战重入、JSON 校验、色带亮度、极图与曲面的一致性及贴片高度。

2.0 桌面 JVM 单次求解中位数（三轮中位数再取中位数）：4×4 为 0.451 ms，8×8 为 0.625 ms。计时不含模型上传或渲染。[测量方法、旧版对照与三轮数据](docs/BENCHMARK.md)。

### 2. 编译 Debug APK 并部署到 PICO Emulator

```bash
./gradlew :app:assembleDebug
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --replace -d emulator-5554
pico-cli app launch com.bykite.fieldlens -d emulator-5554
```

### 3. 30 分钟连续稳定性压测与实测结果

安装 APK 后运行 `pwsh -File scripts/soak_30min.ps1 -Device emulator-5554 -DurationSeconds 1860 -CycleSeconds 54`。如模拟器编号不同，请按 `adb devices` 的输出替换安装、启动和测试命令中的编号。脚本核对设备与本地 APK 的 SHA-256，冷启动应用，回读参考曲线、栅瓣实验、加权、参数恢复、自动扫描和预设切换后的界面状态。每次测试的过滤日志、内存采样和截图单独写入 `shots/soak-<时间>/`。

**2.0.0，2026-12-12，PICO Emulator 6.3.0**：连续运行 31 分 30 秒，31 次采样的 PID 均为 21203，记录到 31 次心跳和 26 次关键操作结果回读。PSS 首样 214.4 MiB，采样峰值 221.2 MiB，末样 220.8 MiB。全程过滤日志未发现崩溃、应用 ANR 或三维场景更新错误。

首张长测截图早于场景初始化，交付脚本已增加三窗就绪检查。详见[验收记录](VISUAL_REFACTOR.md)。`soak_evidence/` 根目录下的历史记录属于 12 月 6 日旧版。

---

## 开源协议

本项目基于 [Apache License 2.0](LICENSE) 开源，欢迎高校电子信息/通信课程教学、研究小组及空间计算开发者复用 `com.bykite.fieldlens.rfengine` 物理包或按规范扩展新的天线拓扑插件。
