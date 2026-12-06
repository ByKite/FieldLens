# FieldLens — 空间电磁场与相控阵天线实验室

**FieldLens** 是一款面向 **PICO OS 6（Android 16 Spatial）** 原生开发的三维电磁辐射场与相控阵天线交互实验室。它将原本被折叠在二维教科书切片或笨重桌面仿真器里的三维天线辐射方向图，以独立悬浮体积窗的形式放进空间桌面，并同步联动参数主控台、极坐标 / Smith 阻抗分析仪以及离线射频诊断助教。

> 适用于电子信息工程、通信工程与微波天线教学演示、相控阵波束成形调试与开放阵列原型验证。

![FieldLens 三窗全景模拟器空间渲染](vibelab_assets/screenshot-01-4x4-cockpit-2560x1440.png)

---

## 为什么做成 PICO OS 6 空间多窗口应用

学习或调试相控阵天线时，最难建立的是**参数变化、空间三维波束形态与端口阻抗漂移之间的同步直觉**。在传统平面屏幕上，工程师只能在三维方向图、E/H 主平面极坐标图、Smith 阻抗圆图和移相参数表之间来回切换标签页。

FieldLens 基于 PICO Spatial SDK `6.3.4` 的 `Shared Space` 多窗口与 `Form.Volumetric` 原生立体容器，把整套射频实验台自然环绕在眼前：

- **左翼 · 独立 3D 体积场窗（`Form.Volumetric`）**：直接悬浮可 360° 拖拽绕看、双指缩放的三维辐射瓣曲面（实时热力色带 + 可切换全息线框网格）、动态波束主轴矢量、E/H 空间参考环与 64 实体零销毁复用振子阵列模型，底部附带悬浮 `Toolbar`。
- **中央 · 主控参数台（`DefaultWindowContainer`）**：6 类经典天线拓扑一键切换、俯仰角 $\theta_0$ / 方位角 $\varphi_0$ / 阵元电间距 $d/\lambda$ 实时调参、4 种幅度加权窗、自动波束扫描与顶部高对比核心指标条（$D_0$、HPBW、SLL、VSWR）。
- **右翼 · 极坐标切面 & Smith 阻抗分析仪（`Form.Planar`）**：实时绘制穿过实际扫描主瓣的 E/H 双正交主平面极坐标方向图（含 `-3 dB` 半功率圆）与 50 Ω 归一化有源扫描 Smith 阻抗轨迹（教学近似模型）。
- **扩展窗 · 离线 AI 射频工程助教 & 实验工坊（`Form.Planar`）**：100% 离线确定性物理推理，实时识别栅瓣溢出、旁瓣偏高与大角扫描失配并提供一键修复；内置 3 个自动评分的射频实验挑战与开放 JSON 阵列导入/导出接口。

---

## 核心物理引擎与功能清单

位于 `:app` 内的纯 Kotlin 物理包 `com.bykite.fieldlens.rfengine` 不依赖 Android 运行时，可直接抽离到独立 JVM 项目中复用。全部辐射指标按经典天线理论实时求解：

1. **6 类内置天线拓扑**
   - `4×4 均匀平面相控阵`（5.80 GHz，16 振子，默认 $D_0 \approx 17.1\text{ dBi}$）
   - `8×8 毫米波高增益阵`（28.00 GHz，64 振子，窄笔形波束 $D_0 \approx 22.8\text{ dBi}$）
   - `半波偶极子天线`（2.40 GHz，经典水平全向甜甜圈辐射场，实测球面积分 $D_0 = 2.15\text{ dBi}$）
   - `四单元八木定向天线`（433 MHz，反射器 + 有源振子 + 双引向器端射结构）
   - `8 单元均匀圆阵（UCA）`（3.50 GHz，360° 方位角对称扫描）
   - `宽间距相干干涉阵（栅瓣实验）`（5.80 GHz，$d = 1.20\lambda$，直观呈现空间栅瓣产生与收敛）
2. **4 种阵元幅度加权窗**
   - 均匀加权（Uniform）、精确逆 DFT 求解的 **Dolph-Chebyshev 切比雪夫加权**（4×4 相控阵 SLL 从 `-11.9 dB` 压低至 `-22.0 dB`）、汉明窗（Hamming）与二项式窗（Binomial）。
3. **二维倒格矢栅瓣精确判据与正交主瓣切面**
   - 平面阵依据二维可视方向余弦空间 $\min_{(m,n)\neq(0,0)} \sqrt{(u_0 + m/d)^2 + (v_0 + n/d)^2} \le 0.995$ 判定真实栅瓣，避免斜向扫描时的 1D 保守误报。
   - 任意电扫指向下，极坐标 E 面与 H 面主切面均以实际主瓣峰值为轴构造正交切面，保证主瓣峰值与 3 dB 波束宽度读数严格自洽。
4. **开放式二次开发（FieldLens Array Spec v1）**
   - 支持导出完整标准小数格式（`Locale.US`）阵列 JSON 到剪贴板，也支持直接从剪贴板导入任意自定义三维阵元坐标与复权重，完整协议见 [docs/ARRAY_SPEC_V1.md](docs/ARRAY_SPEC_V1.md)。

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
│   │   └── RfAdvisorEngine.kt     # 离线物理诊断、3 个实验挑战评分、JSON 插件编解码
│   ├── spatial/
│   │   └── RfVolumeStage.kt       # Form.Volumetric 3D 渲染舞台（64 实体对象池 + 实时网格更新）
│   └── ui/
│       ├── ThemeTokens.kt         # 深空磨砂玻璃视觉 Token
│       ├── ControlPanelWindow.kt  # 主控调参面板
│       ├── AnalyzerWindow.kt      # E/H 极坐标与 Smith 圆图分析仪
│       └── AdvisorWindow.kt       # AI 射频助教、引导实验与 JSON 面板
├── app/src/test/java/com/bykite/fieldlens/rfengine/
│   └── RfPhysicsEngineTest.kt     # 12 项 JVM 单元测试（含德语区域 JSON 与 2D 栅瓣回归）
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

当前套件包含 **12 项自动化校验**，覆盖半波偶极子 `2.15 dBi` 理论基准、Dolph-Chebyshev 旁瓣抑制、二维倒格矢栅瓣判据、电扫正交主瓣切面、无奇点 3D 球面网格法线、实验防绕过判定及跨区域（含 `de-DE`）JSON 往返解析。

### 2. 编译 Debug APK 并部署到 PICO Emulator

```bash
./gradlew :app:assembleDebug
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --replace
pico-cli app launch com.bykite.fieldlens
```

### 3. 30 分钟连续稳定性压测与实测结果

项目附带自动化压测脚本 [scripts/soak_30min.ps1](scripts/soak_30min.ps1)，周期性通过 `pico-cli interact` 驱动自动波束扫描、6 类天线预设、4 种加权窗与 3D 渲染模式切换，同时采集 `dumpsys meminfo` 内存曲线、`Log.e` 心跳探针与阶段截屏。

在 **PICO Emulator 6.3.0（PICO OS 6.3.0 / Android 16 / arm64-v8a）** 上的完整压测记录已归档至 `soak_evidence/`：

| 指标项 | 实测结果 | 证据文件 |
|---|---|---|
| 连续运行时长 | **1916 秒（31 分 56 秒）**，全程无重启（`PID 9885` 一致） | [soak_30min_report.log](soak_evidence/soak_30min_report.log) |
| 实时 3D 仿真推进 | 累计完成 **5,564 帧** 实时三维电磁场求解与网格更新 | [soak_30min_logcat.txt](soak_evidence/soak_30min_logcat.txt) |
| 内存占用曲线（PSS） | 起始 `217.7 MB` → 峰值 `231.6 MB` → 终值 `218.1 MB`（净变化 `+0.4 MB`，无泄漏） | [soak_30min_metrics.csv](soak_evidence/soak_30min_metrics.csv) |
| Java / Native Heap | Java `14.0 → 11.8 MB`；Native `45.0 → 10.2 MB`（64 实体池回收正常） | [soak_30min_metrics.csv](soak_evidence/soak_30min_metrics.csv) |
| 异常与崩溃统计 | **0 Fatal Exception · 0 ANR · 0 3D 渲染报错** | [soak_30min_logcat.txt](soak_evidence/soak_30min_logcat.txt) |
| 阶段空间截屏 | 0 分钟（4×4 热力实体）→ 15 分钟（8 元圆阵）→ 32 分钟（栅瓣全息线框）均渲染正常 | `soak_evidence/soak-*.png` |

---

## 开源协议

本项目基于 [Apache License 2.0](LICENSE) 开源，欢迎高校电子信息/通信课程教学、研究小组及空间计算开发者复用 `com.bykite.fieldlens.rfengine` 物理包或按规范扩展新的天线拓扑插件。
