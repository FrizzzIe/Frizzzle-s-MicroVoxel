# Frizzzle's MicroVoxel

**English** | [简体中文](README_zh.md)

[![Minecraft](https://img.shields.io/badge/Minecraft-1.21%20--%201.21.11-62B47A?style=flat-square)](gradle/minecraft-versions.json)
[![Loaders](https://img.shields.io/badge/Loaders-Fabric%20%7C%20NeoForge-3B82F6?style=flat-square)](https://github.com/FrizzzIe/Frizzzle-s-MicroVoxel/releases)
[![Java](https://img.shields.io/badge/Java-21-ED8B00?style=flat-square)](https://adoptium.net/)
[![License: AGPL v3](https://img.shields.io/badge/License-AGPL_v3-blue.svg?style=flat-square)](LICENSE)

**Frizzzle's MicroVoxel** subdivides Minecraft's natural terrain into **4×4×4 microvoxels** (quarter-block resolution) per block. While preserving Minecraft's blocky visual language, it brings smooth stepped landscapes, geological cliffs, carved caves, round-trunk trees with microvoxel foliage, multi-scale coral colonies, refined Nether terrain, and interactive snow mechanics.

Open-source under the **GNU AGPL v3.0**, built for both **Fabric** and **NeoForge** across **Minecraft 1.21 – 1.21.11**.

---

## Features

### Quarter-Block Natural Terrain
- **Smooth Stepped Relief**: Natural ground transitions smoothly in quarter-block steps, with configurable transition width or an optional **Super Smooth** mode where level ground also settles at the nearest quarter-block height.
- **Blended Boundaries**: Transitions between adjacent ground materials (such as sand and grass, or neighboring rock types) wind organically across sub-block boundaries instead of rigidly following full-block grids.
- **Biome Surfaces & Shorelines**: Continuous sand ridges, refined beaches, river and lake banks, wave notches, shoreline pools, frozen ocean details, and refined ice spikes.
- **Geological Cliffs & Rockfalls**: Broad geological regions generate layered sandstone, massive granite, solution grooves, columnar basalt, ledges, talus slopes, and interactive rockfalls.
- **Mountain Erosion** *(optional, off by default)*: Carves mountain slopes into branching ridges and water-worn gullies.

### Caves & Underground
- **Full-Depth Carved Caves**: Caves are refined to quarter-block resolution at every depth, featuring uneven floors and roofs, rubble piles, hollows, and narrow surface or underwater squeeze passages.
- **Dripstone Formations**: Quarter-block stalactites, stalagmites, columns, and curtains growing along rock cracks in place of vanilla pointed dripstone cones.

### Flora, Reefs & Nether
- **Round-Trunk Trees**: Overworld trees grow with round trunks, limbs, occasional crooked shapes, fallen mossy logs, jungle buttress roots, and mangrove prop roots.
- **Fine Leaves** *(optional, off by default)*: Quarter-block ragged leaf clumps hugging branches, drooping spruce boughs, and 1/8-block cold-biome pine needles.
- **Coral Colonies**: Warm reefs generate full colonies — organ pipes, brain boulders, bubble clusters, flame sheets, sea fans, staghorns, and tables — in quarter-block and 1/8-block detail.
- **Nether Terrain**: Refined quarter-block floors, ceilings, and walls, lava-retaining shoreline blocks, columnar basalt deltas, and refined Nether fungi and glowstone.

### Movement & World Interaction
- **Crawling & Underwater Roll**: Squeeze through tight passages with toggleable crawling (`C`) and underwater barrel rolling (`Z` / `X`), all remappable in Minecraft's Controls menu.
- **Snow Mechanics**: Snow conforms directly to stepped ground instead of floating over steps, renders as a smooth fitted surface (**Smooth Snow**), and supports powder sinking & ski trenches when paired with the **Ski** mod.
- **Terrain Impacts**: Weapon impacts and explosions can carve quarter-block craters into microvoxel terrain (controlled by a gamerule, with optional **Point Blank** integration).

### Rendering & Performance
- **Deep Sodium 0.8.x Integration**: Direct section meshing with cross-block face merging, zero-rebuild percentage-based **Full-Detail Range** with seamless half-resolution outer LOD, automatic unlit underground simplification beyond 3 chunks, VisGraph occlusion sealing, a dynamic **LOD Edge** ring for distant-LOD mods, and **Simple Shadows** proxy meshes for Iris shaders.
- **Optional AVX2 Native Worldgen Acceleration**: Prebuilt Windows and Linux `x86_64` C++/AVX2 native libraries accelerate hot worldgen kernels and automatically fall back to pure Java on unsupported CPUs or platforms.

---

## Installation & Requirements

- **Java**: Java 21
- **Minecraft**: `1.21` through `1.21.11`
  - Download the exact JAR matching both your loader and Minecraft version from [GitHub Releases](https://github.com/FrizzzIe/Frizzzle-s-MicroVoxel/releases).
  - Release filenames follow the pattern: `microvoxel-<loader>-<mc_version>-<mod_version>.jar`
- **Fabric**: Requires [Fabric API](https://modrinth.com/mod/fabric-api). [Mod Menu](https://modrinth.com/mod/modmenu) is recommended to access the in-game settings screen.
- **NeoForge**: Includes a built-in configuration screen accessible directly from the in-game Mods list.
- **Multiplayer**: **Required on both the server and all connecting clients.** (The internal mod ID is `microvoxel`.)

### Mod Compatibility

| Mod | Status | Notes |
| --- | --- | --- |
| **Sodium** | `0.8.x` Deep Support | Enables direct meshing, zero-rebuild Full-Detail Range / half-resolution LOD, dark underground simplification, LOD Edge ring, and Simple Shadows. Other versions (e.g., `0.6.x`) are safely skipped without crashing, though Sodium-specific rendering options will be unavailable. |
| **Iris Shaders** | Compatible | Pair with Sodium `0.8.x` to enable **Simple Shadows**, dramatically reducing shadow-map geometry overhead with shader packs. |
| **Voxy / Distant Horizons / Frizzzle's Dream** | Compatible | Pair with Sodium `0.8.x` to use the **LOD Edge** option in the Rendering tab, eliminating sky-hole seams where real chunks meet distant LOD terrain. |
| **MoreCulling** | Compatible | Automatically bypasses positionless face-culling caches for microvoxel carrier blocks. |
| **Tellus** | `0.8.x` Compatible | Toggle microvoxel refinement for Tellus terrain in settings. |
| **Ski / Point Blank** | Optional Integration | Supports deep powder snow trenches and snow condition tags (`microvoxel:wind_slab`, `microvoxel:snow_crust`), as well as bullet/explosion microvoxel craters. |

---

## Configuration, Controls, Commands & Game Rules

### Configuration
- Open the in-game **Frizzzle's MicroVoxel Settings** screen via **Mod Menu** (Fabric) or the **Mods** list (NeoForge), or edit `config/microvoxel.properties` directly. Any setting can also be overridden on the command line via `-Dmicrovoxel.<key>=<value>`.
- Settings are organized into four categories with distinct scopes:
  - **Terrain** & **Nature** *(new chunks / newly grown trees only)*: Existing chunks keep their current shape; toggling generation options in an existing world may create seams where old and new chunks meet. Note that **Mountain Erosion** (`erosion`) and **Fine Leaves** (`fineLeaves`) are **off by default** and can be enabled here.
  - **Gameplay** *(immediate on loaded worlds)*: Controls **Snow on Steps** and **Deep Snow**.
  - **Rendering** *(client-side, immediate, no world data modified)*: Controls **Smooth Snow** (default: on), **Full-Detail Range** (default: `100%`, adjustable `25%–100%` with Sodium `0.8.x`), **LOD Edge** (default: `1` chunk when a supported LOD mod is detected), and **Simple Shadows** (default: `2` chunks with Sodium `0.8.x` + Iris).

### Controls
All bindings live under the **Frizzzle's MicroVoxel** category in Minecraft's Controls screen and can be rebound freely:

| Action | Default Key | Description |
| --- | --- | --- |
| Toggle crawling | `C` | Enter or exit prone crawling to fit through narrow squeeze caves and 1-block gaps. |
| Roll left underwater | `Z` | Roll counter-clockwise while diving underwater. |
| Roll right underwater | `X` | Roll clockwise while diving underwater. |

### Admin Commands *(Permission Level 2+)*
- `/microvoxel rockfall [count]` — Triggers a rockfall on the dry rock face you are looking at (within 32 blocks).
- `/microvoxel rockfall at <pos> <direction> [count]` — Triggers a rockfall at a specific block position and face (`north`, `south`, `east`, `west`, or `up`).
- `/microvoxel squeeze` — Locates the nearest Overworld surface squeeze cave entrance and prints a clickable teleport suggestion.
- Development test commands `/microvoxel impact [energy] [count]` and `/microvoxel blast [power]` are only registered in development environments or when launched with `-Dmicrovoxel.devCommands=true`.

### Game Rules
- `microvoxelImpactTerrain` *(migrated to `microvoxel:impact_terrain` in Minecraft `1.21.11`+)*: Controls whether weapon impacts and explosions carve quarter-block craters into microvoxel terrain (default: `true`).

---

## Building from Source

Building requires **JDK 21** (set `JAVA_HOME`). Version-pinned loader and dependency metadata are defined in [`gradle/minecraft-versions.json`](gradle/minecraft-versions.json), with `1.21.1` as the default target.

### Build & Test

```bash
# List all supported Minecraft version targets
./gradlew minecraftTargets

# Run core and common unit tests (including architecture checks and native parity tests)
./gradlew :core:test :common:test

# Build, verify, and stage release JARs for a target Minecraft version
# Outputs to build/distribution/<version>/ alongside SHA256SUMS
./gradlew stageRelease -Pminecraft_version=1.21.1
./gradlew stageRelease -Pminecraft_version=1.21.11
```

*(On Windows PowerShell, quote `-P` properties if needed, e.g. `./gradlew stageRelease '-Pminecraft_version=1.21.1'`.)*

### Optional Native Acceleration Library (Windows / Linux `x86_64`)

```bash
# Auto-detect the current platform (MSVC on Windows, GCC/Clang on Linux)
python native/build-native.py

# Or target a specific platform explicitly
python native/build-native.py --target windows
python3 native/build-native.py --target linux
```

To disable the native library and force the pure-Java path at runtime, pass `-Dmicrovoxel.native=off` as a JVM argument.

### Multi-Version Smoke Testing

```bash
# Test selected versions
python tools/build-versions.py --versions 1.21.1 1.21.11 --smoke --client

# Test the entire 1.21 – 1.21.11 matrix
python tools/build-versions.py --smoke --client
```

The harness builds target JARs, boots a dedicated server to generate and reload microvoxel terrain (verifying save persistence, collision, and network serialization), and launches a client to verify chunk sync, render snapshots, models, crawling input, rockfalls, and particles (using Xvfb and software OpenGL in Linux CI). Logs and results are written to `build/multiversion/`. Development probes live under `common/src/probe/` and `common/src/smoke/` and are excluded from release JARs.

### Project Architecture

- `core/`: Pure Java terrain geometry, storage, codecs, simulation, and worldgen math — completely decoupled from Minecraft.
- `api/`: Public mod integration API (terrain & deep-snow queries).
- `common/`: Loader-neutral Minecraft integration, Mixins, rendering, networking, worldgen, and settings UI.
- `fabric/` & `neoforge/`: Thin loader entrypoints, platform model hooks, and packaging.
- `ports/`: Multi-version adaptation managed via **Stonecutter**, using `1.21.1` as the source baseline. Preprocessed sources are generated into `build/ports/<version>/` — always edit the original source roots rather than generated directories.

---

## License

This project is licensed under the [GNU Affero General Public License v3.0 (AGPL-3.0)](LICENSE).
