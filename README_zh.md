# Frizzzle's MicroVoxel（微体素）

[English](README.md) | **简体中文**

[![Minecraft](https://img.shields.io/badge/Minecraft-1.21%20--%201.21.11-62B47A?style=flat-square)](gradle/minecraft-versions.json)
[![Loaders](https://img.shields.io/badge/Loaders-Fabric%20%7C%20NeoForge-3B82F6?style=flat-square)](https://github.com/FrizzzIe/Frizzzle-s-MicroVoxel/releases)
[![Java](https://img.shields.io/badge/Java-21-ED8B00?style=flat-square)](https://adoptium.net/)
[![License: AGPL v3](https://img.shields.io/badge/License-AGPL_v3-blue.svg?style=flat-square)](LICENSE)

**Frizzzle's MicroVoxel（微体素）** 将 Minecraft 的自然地形细分为每方块 **4×4×4**（1/4 格）的微体素，在保留方块美术语言的同时带来平滑地形、地质崖壁、精细洞穴、圆树干与微体素树叶、多尺度珊瑚群体、下界微体素地形以及雪面交互体验。

本项目基于 **GNU AGPL v3.0** 协议开源，同时提供 **Fabric** 与 **NeoForge** 版本，支持 **Minecraft 1.21 – 1.21.11**。

---

## 核心特性

### 1/4 格微体素自然地形
- **平滑台阶起伏**：自然地表以 1/4 格精细台阶过渡，支持自定义台阶过渡宽度，或开启 **超级平滑（Super Smooth）** 让平地也能落在最近的 1/4 格高度。
- **材质交融边界**：相邻地面材质（如沙与草、不同岩层）的交界线会在方块内部自然蜿蜒，不再死板地贴合整格网格。
- **群系地表与岸线细节**：连贯沙脊、精细沙滩与河湖岸线、海蚀凹槽、岸边潮池、冰洋细节与精细冰刺。
- **地质崖壁与落石**：按大片地质区域生成层状砂岩、块状花岗岩、溶蚀沟槽、柱状玄武岩、岩台、碎石坡与可触发的落石模拟。
- **山体侵蚀** *（可选，默认关闭）*：在山坡上雕刻分叉山脊与流水冲沟。

### 洞穴与地下景观
- **全深度洞穴雕刻**：洞穴在任意深度均以 1/4 格精细雕刻，包含起伏的洞底与洞顶、碎石堆、浅坑，以及地表与水下狭窄裂隙通道。
- **钟乳石景观**：1/4 格精度的钟乳石、石笋、石柱与石幔，沿岩石裂隙成排生长，替代原版滴水石锥。

### 生态、珊瑚与下界
- **圆树干树木**：主世界树木拥有圆树干、枝杈、偶发弯曲树干、覆苔倒木、丛林树板根与红树拱形支柱根。
- **微体素树叶** *（可选，默认关闭）*：包裹枝干与细枝的 1/4 格参差叶团、下垂云杉枝层，以及寒带 1/8 格细针叶松树。
- **珊瑚群体**：暖海珊瑚礁按完整群体生长——管风琴珊瑚、脑纹团块、气泡簇、火焰片、海扇、鹿角与桌面珊瑚，支持 1/4 格与 1/8 格精细体素。
- **下界微体素地形**：精细的下界地面、顶棚与岩壁、岸边含岩浆方块、柱状节理玄武岩三角洲，以及精细化下界菌与萤石。

### 动作与世界交互
- **爬行与水下侧滚**：支持趴下爬行（默认 `C`）与水下侧滚（默认 `Z` / `X`），便于钻过狭窄裂隙与水下通道；所有按键均可在游戏内按键设置中重绑。
- **积雪与深雪机制**：雪层直接贴合台阶地形而不再悬空，支持拟合曲面渲染（**平滑雪面**），并与 **Ski** 模组联动实现粉雪下陷与压实雪沟。
- **弹着与爆炸弹坑**：射击与爆炸可在微体素地形上炸出 1/4 格弹坑（由游戏规则控制，支持 **Point Blank** 联动）。

### 渲染与性能
- **Sodium 0.8.x 深度集成**：直接区块网格化与跨方块合面、零重建百分比 **高精度渲染范围** 与外圈半精度 LOD 平滑切换、3 区块外无光地下地形自动简化、VisGraph 遮挡封闭、面向远景 LOD 模组的动态 **LOD 交接环**，以及配合 Iris 光影的 **简化阴影** 代理网格。
- **可选 AVX2 原生世界生成加速**：内置 Windows / Linux `x86_64` C++/AVX2 原生加速库，用于加速热点世界生成计算；不支持的 CPU 或平台会自动回退至纯 Java 路径。

---

## 安装与运行要求

- **Java**：Java 21
- **Minecraft**：`1.21` – `1.21.11`
  - 请前往 [GitHub Releases](https://github.com/FrizzzIe/Frizzzle-s-MicroVoxel/releases) 下载与当前游戏版本及加载器完全匹配的 JAR。
  - 发布包命名格式：`microvoxel-<loader>-<mc_version>-<mod_version>.jar`
- **Fabric**：需要安装对应版本的 [Fabric API](https://modrinth.com/mod/fabric-api)；推荐安装 [Mod Menu](https://modrinth.com/mod/modmenu) 以在游戏内打开设置界面。
- **NeoForge**：内置配置入口，可在游戏内模组列表中直接点击「配置」。
- **多人联机**：**服务端与客户端必须同时安装 Frizzzle's MicroVoxel。**（内部模组 ID 为 `microvoxel`。）

### 模组兼容性

| 模组 | 兼容状态 | 说明 |
| --- | --- | --- |
| **Sodium** | `0.8.x` 深度支持 | 启用直接网格化、零重建高精度渲染范围 / 半精度 LOD、无光地下减面、LOD 交接环与简化阴影。其他版本（如 `0.6.x`）会被安全跳过，不崩溃但无法使用 Sodium 专属渲染选项。 |
| **Iris Shaders** | 兼容 | 配合 Sodium `0.8.x` 可开启 **简化阴影**，大幅降低光影包阴影贴图几何开销。 |
| **Voxy / Distant Horizons / Frizzzle's Dream** | 兼容 | 配合 Sodium `0.8.x` 可在渲染页调整 **LOD 交接环**，消除真实区块与远景 LOD 交界处的天空破洞接缝。 |
| **MoreCulling** | 兼容 | 自动为微体素载体方块绕过无坐标面剔除缓存。 |
| **Tellus** | `0.8.x` 兼容 | 可在设置中开关对 Tellus 地形的微体素细分支持。 |
| **Ski / Point Blank** | 可选联动 | 支持深雪雪沟与雪况方块标签（`microvoxel:wind_slab`、`microvoxel:snow_crust`），以及弹着/爆炸微体素弹坑。 |

---

## 游戏内设置、按键、命令与规则

### 配置文件与设置界面
- 可通过 **Mod Menu**（Fabric）或 **模组列表**（NeoForge）打开 **Frizzzle's MicroVoxel 设置** 界面，或直接编辑 `config/microvoxel.properties`。所有配置项均支持通过 JVM 参数 `-Dmicrovoxel.<key>=<value>` 覆盖。
- 设置分为四大类别，生效范围各不相同：
  - **地形** 与 **生态** *（仅对新生成区块 / 新长出树木生效）*：已有区块保持原状；在旧存档切换生成开关可能在新旧区块交界处产生接缝。注意 **山体侵蚀**（`erosion`）与 **微体素树叶**（`fineLeaves`）**默认关闭**，按需开启即可。
  - **玩法** *（对已有世界立即生效）*：控制 **积雪贴合** 与 **真实积雪**。
  - **渲染** *（仅客户端显示，立即生效且不修改存档）*：控制 **平滑雪面**（默认开启）、**高精度渲染范围**（默认 `100%`，配合 Sodium `0.8.x` 可在 `25%–100%` 调节）、**LOD 交接环**（检测到远景 LOD 模组时默认 `1` 区块）以及 **简化阴影**（配合 Sodium `0.8.x` + Iris 默认 `2` 区块）。

### 按键操作
所有按键位于控制设置的 **Frizzzle's MicroVoxel 动作** 分类下，可自由重绑：

| 操作 | 默认按键 | 说明 |
| --- | --- | --- |
| 切换趴下爬行 | `C` | 进入或退出趴下爬行姿态，便于穿过地表裂隙与 1 格低矮通道。 |
| 水下向左侧滚 | `Z` | 潜水时向左旋转翻滚。 |
| 水下向右侧滚 | `X` | 潜水时向右旋转翻滚。 |

### 管理员命令 *（需要权限等级 2+）*
- `/microvoxel rockfall [count]` — 对准 32 格以内的干燥岩面触发落石。
- `/microvoxel rockfall at <pos> <direction> [count]` — 在指定方块坐标与朝向（`north`、`south`、`east`、`west`、`up`）触发落石。
- `/microvoxel squeeze` — 定位主世界附近最近的地表裂隙入口，并输出可点击的传送建议。
- 开发测试命令 `/microvoxel impact [energy] [count]` 与 `/microvoxel blast [power]` 仅在开发环境或传入 `-Dmicrovoxel.devCommands=true` 时注册。

### 游戏规则
- `microvoxelImpactTerrain` *（Minecraft `1.21.11` 起迁移为 `microvoxel:impact_terrain`）*：控制射击与爆炸是否在微体素地形上炸出 1/4 格弹坑（默认开启）。

---

## 从源码构建与验证

开发与构建需要 **JDK 21**（请设置 `JAVA_HOME`）。各版本依赖固定在 [`gradle/minecraft-versions.json`](gradle/minecraft-versions.json)，默认构建目标为 `1.21.1`。

### 构建与测试

```powershell
# 查看支持的全部 Minecraft 目标
./gradlew minecraftTargets

# 运行核心与通用单元测试（含架构分层检查与原生一致性测试）
./gradlew :core:test :common:test

# 构建、校验并打包指定 Minecraft 版本的发布 JAR（输出到 build/distribution/<版本>/ 并生成 SHA256SUMS）
./gradlew stageRelease '-Pminecraft_version=1.21.1'
./gradlew stageRelease '-Pminecraft_version=1.21.11'
```

### 编译可选原生加速库（Windows / Linux `x86_64`）

```powershell
# 自动识别当前平台（Windows 使用 MSVC，Linux 使用 GCC/Clang）
python native/build-native.py

# 或显式指定目标平台
python native/build-native.py --target windows
python3 native/build-native.py --target linux
```

若要禁用原生加速并强制走纯 Java 路径，可在 JVM 参数中加入 `-Dmicrovoxel.native=off`。

### 多版本烟测

```powershell
# 测试指定版本
python tools/build-versions.py --versions 1.21.1 1.21.11 --smoke --client

# 测试完整 1.21 – 1.21.11 矩阵
python tools/build-versions.py --smoke --client
```

脚本会构建对应 JAR，运行专用服务端写入微体素地形并重启验证存档读取、碰撞与网络编码，再启动客户端验证区块同步、渲染快照、模型、爬行输入、落石与粒子（Linux CI 下使用 Xvfb 与软件 OpenGL）。日志与结果保存在 `build/multiversion/`；开发探针源码位于 `common/src/probe/` 与 `common/src/smoke/`，不会被打包进发布 JAR。

### 工程架构与多版本适配

- `core/`：纯 Java 的地形几何、存储、编解码、物理模拟与世界生成算法，与 Minecraft 完全解耦。
- `api/`：对外模组联动 API（地形与深雪查询）。
- `common/`：跨加载器的 Minecraft 集成、Mixin、渲染、网络同步、世界生成与设置界面。
- `fabric/` 与 `neoforge/`：轻量化加载器入口、平台模型挂钩与打包配置。
- `ports/`：基于 **Stonecutter** 的多版本适配层，以 `1.21.1` 为源码基准。预处理后的生成源码位于 `build/ports/<版本>/`，开发时请只修改原始源码，不要直接编辑生成目录。

---

## 开源协议

本项目基于 [GNU Affero General Public License v3.0 (AGPL-3.0)](LICENSE) 开源。
