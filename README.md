# Blacklight: Dynamic BGM & Soundtrack Pack Toolkit（《黑光进化》动态配乐资源包与打包工具）

> 面向《黑光进化（Blacklight: Ascension）》的独立动态配乐套件：包含可直接放入 `mods/` 与黑光 8.0 并排启用的**独立客户端动态切歌附属 Mod（`Blacklight-Dynamic-Music-Addon-1.0.0.jar`）**、开箱即用的 **8 槽位动态配乐资源包**（Releases 提供完整 21 首 `Blacklight-Prototype1-OST-Pack.zip` 与 8 首暗黑工业风 `Blacklight-DarkIndustrial-Placeholder-BGM.zip`，放入 `resourcepacks/` 即可启用），以及支持自定义音频自动归类的一键规范化打包脚本。

## 一、动态配乐简介与使用指南

### 1. 设计思路与核心特性
1. **音频与主 Mod 解耦**：动态切歌逻辑位于黑光主 Mod / 附属 Mod 内，音频资源独立放置在外部资源包中，避免主 Mod 安装包体积膨胀。
2. **热加载与安全回退**：在 Minecraft **选项 → 资源包** 中随时启用、切换或关闭，无需重启游戏；未挂载配乐包时自动静音回退至原版音乐，无报错。
3. **8 种战局平滑切换与精准防误触发**：
   - 标题主菜单即可播放专属主题曲，进入存档后通过 Crossfade 平滑过渡至城市巡航；
   - 进入红区、伪装潜入军事基地、深入母巢、触发通缉追猎、开启尸潮大战/RTS 指挥或遭遇 Boss 决战时，按战局优先级自动升级配乐；
   - **精准防误触发过滤**：自动排除玩家驯化的活体九头蛇、友方收编巢群与未通缉巡逻军方，避免错误触发追猎或 Boss 曲；
   - **节奏控制与唱片机让路**：日常探索曲之间默认保留 5 秒间隔，战斗/追猎/Boss 保持 0 间隔连贯衔接；播放 Minecraft 唱片机时自动淡出让路，结束后平滑恢复。

### 2. 安装与启用（PCL 启动器适用）

1. **启用切歌引擎 Mod（`mods/`）**：从本仓库 **Releases**（或 `dist/`）下载 **`Blacklight-Dynamic-Music-Addon-1.0.0.jar`**（`51 KB`，纯客户端代码，兼容 Minecraft `1.21.1` / NeoForge `21.1.244+` 与黑光 `1.1-test.11` 至 `1.2.0` / 8.0），放入实例的 `mods/` 目录并在 PCL 的 Mod 管理中与黑光主 Mod **并排勾选**。
2. **启用音乐资源包（`resourcepacks/`）**：从 **Releases** 下载以下任一资源包（二选一，不要放进 `mods/`），直接放入实例的 `resourcepacks/` 目录：
   - **`Blacklight-Prototype1-OST-Pack.zip`**（`44 MB`，完整 21 首配乐，8/8 情境全覆盖，推荐）
   - **`Blacklight-DarkIndustrial-Placeholder-BGM.zip`**（`4.24 MiB`，8 首原创暗黑工业风，8/8 情境全覆盖）
3. 进游戏打开 **选项 → 资源包** 启用该资源包；输入 **`/blacklightmusic ui`** 打开可视化配乐控制台，确认顶部显示 **`8/8`**，即可一键试听 8 种情境、调节音量/淡入淡出/曲间间隔，或切回「自动动态切曲」。

### 3. 自定义本地音频打包指南
如需将个人原创配乐或本地已拥有的音频打包为同格式资源包（支持 `.mp3 / .flac / .wav / .ogg / .m4a / .opus / .mp4 / .webm`）：
1. 安装 Python 3.10+ 与 FFmpeg（确保 `ffmpeg`、`ffprobe` 在系统 `PATH` 中）。
2. 把你的本地音频放进仓库的 `input_ost/` 目录（可按 8 个槽位建子文件夹如 `input_ost/boss/`、`input_ost/city/`，脚本也支持按文件名智能归类）。
3. 运行：
   ```bash
   python build_ost_pack.py --input input_ost --output output/My-Blacklight-BGM.zip
   ```
   （Windows 用户也可直接双击 `pack_custom_bgm.bat`。）
4. 脚本会自动完成：跳过超长合集视频与重复曲目 → 多线程转码为 MC 原生流式立体声 Ogg Vorbis（`44.1 kHz`）→ 统一响度至广播级 `-15 LUFS`（避免切歌忽大忽小）→ 生成标准 `pack.mcmeta` 与 `sounds.json` → 用 `verify_pack.py` 逐轨校验。

## 二、动态配乐协议与技术规格（Technical Specification）

> **架构速览（Technical Summary）**：本仓库交付三类完全解耦的资产——(1) 独立客户端 NeoForge 1.21.1 附属 Mod（`addon/`，`modId="blacklight_music"`，包名 `io.blacklight.music`，与主 Mod `com.codex.blacklight.*` 零 JPMS 分裂包冲突）；(2) 标准外部音乐资源包（`pack_format: 34`，`supported_formats: [15, 48]`，命名空间 `blacklight`）；(3) 离线程序化合成器、自定义音频规范化打包器与自动化回归测试套件。附属 Mod 注册 `blacklight:music.*` 8 个空 `SoundEvent` 槽位并与外部资源包通过 `sounds.json` 协议契约对接。

### 1. 仓库结构

```text
blacklight-dynamic-bgm/
├── addon/                          # 独立动态切歌附属 Mod 源码（modId=blacklight_music，Java 21 + 16 项 JUnit 5 回归）
│   ├── src/main/java/io/blacklight/music/  # BlacklightMusicAddonMod / Director / State / Bridge / Commands / Screen / Config
│   ├── src/main/resources/         # neoforge.mods.toml、8 槽位空 sounds.json 桩、48 键中英双语 lang
│   ├── src/test/java/io/blacklight/music/  # BlacklightMusicDirectorTest（含黑光 8.0 反射绑定与命名空间校验）
│   └── build.py                    # 可移植 Java 21 编译、测试与打包脚本
├── dist/
│   ├── Blacklight-Dynamic-Music-Addon-1.0.0.jar        # 51 KB 客户端动态切歌附属 Mod（放 mods/，兼容黑光 8.0）
│   ├── Blacklight-DarkIndustrial-Placeholder-BGM.zip   # 4.24 MiB 100% 原创程序合成 8/8 槽位成品资源包（放 resourcepacks/）
│   └── SHA256SUMS.txt                                  # SHA-256 校验清单
├── generate_placeholder_pack.py    # 零版权纯 NumPy + FFmpeg 程序合成器（可完全离线复现 dist 成品）
├── build_ost_pack.py               # 本地自有音频一键规范化打包器（EBU R128 -15 LUFS / 44.1kHz Ogg）
├── prototype1_track_map.json       # 8 槽位自动分类规则与关键词映射表（纯 JSON 元数据，零音频）
├── verify_pack.py                  # 资源包成品全检器（ZIP/JSON/SoundEvent/Ogg 流头逐轨验证）
├── test_packer.py                  # 自动化回归测试（防误匹配 + 24 条分类映射 + 子目录共享 Boss 端到端测试）
├── pack_custom_bgm.bat             # Windows 本地快捷打包入口（默认读 input_ost/）
├── input_ost/.gitkeep              # 本地音频放置目录
└── LICENSE                         # 工具代码 GPL-3.0-only；程序合成占位音频 CC0-1.0
```

### 2. 8 槽位动态配乐协议契约（与主 Mod `MusicCue.java` 1:1 对齐）

主 Mod 侧通过 `ModMusicSounds` 注册 8 个空 `SoundEvent` 槽位（`assets/blacklight/sounds.json` 默认为空列表）；外部资源包只需以 `"replace": true` 和 `"stream": true` 填充任意子集或全部 8 个事件即可热重载生效：

| 槽位 ID (`commandName`) | `SoundEvent` (`blacklight:...`) | 优先级 (`priority`) | 最短驻留 (`minHoldTicks`) | 升级防抖 (`escalateDebounceTicks`) | 探索呼吸间隔 (`calmAmbient`) | 游戏内触发情境 |
| :--- | :--- | :---: | :---: | :---: | :---: | :--- |
| `menu` | `music.menu` | `25` | `40` (2.0s) | `4` (0.2s) | `true` | Minecraft 标题主菜单界面 |
| `city` | `music.explore.city` | `50` | `80` (4.0s) | `20` (1.0s) | `true` | 城市巡航 / 绿黄区探索与滑翔 |
| `red_zone` | `music.explore.red_zone` | `100` | `100` (5.0s) | `20` (1.0s) | `true` | 红区高危感染带探索 |
| `stealth` | `music.stealth` | `200` | `100` (5.0s) | `16` (0.8s) | `true` | 伪装潜行 / 军事基地渗透 |
| `hive` | `music.hive` | `300` | `120` (6.0s) | `16` (0.8s) | `true` | 母巢深渊 / 巢穴清剿（48 格内） |
| `alert_chase` | `music.alert_chase` | `400` | `120` (6.0s) | `8` (0.4s) | `false` | 黑守/军方通缉追猎与交火（56/64 格） |
| `horde_war` | `music.horde_war` | `500` | `140` (7.0s) | `14` (0.7s) | `false` | 尸潮全面战争 / RTS 高空指挥模式 |
| `boss` | `music.boss.greene` | `600` | `160` (8.0s) | `6` (0.3s) | `false` | 格林 / 至尊猎手 / 野生九头蛇决战（96/72 格） |

#### 资源包 `sounds.json` 最小契约示例
```json
{
  "music.boss.greene": {
    "replace": true,
    "sounds": [
      {
        "name": "blacklight:music/boss/boss_greene_01",
        "stream": true,
        "volume": 1.0
      }
    ]
  }
}
```
- **音频硬性规格**：必须为 `44100 Hz` 立体声 Ogg Vorbis（`.ogg`），`stream: true` 防止长音轨一次性解压撑爆客户端内存；推荐使用 `build_ost_pack.py` 的 EBU R128 `-15 LUFS` 响度统一确保跨槽位 Crossfade 无音量跳变。
- **防误触发与混音边界（主 Mod 侧 `BlacklightMusicDirector` 保证）**：
  - 扫描周期 `10 ticks`、战斗尾音保持 `120 ticks`、友方巢群名册静默同步 `200 ticks`；
  - 自动排除 `planted`/抵达/蜕皮捕获状态的九头蛇、友方收编巢群与 `alert == 0` 的和平巡逻单位；
  - 仅向流式唱片机（`SoundSource.RECORDS`）淡出让路，忽略音符盒；警笛触发时平滑同步 `duckGain` 防突跳；主音量或音乐音量归零再拉起时无损恢复。
- **客户端控制入口**：`/blacklightmusic ui`（可视化滑条与 8 槽位实时试听）、`/blacklightmusic status`、`/blacklightmusic force <auto|menu|city|red_zone|stealth|hive|alert_chase|horde_war|boss>`、`/blacklightmusic volume <0-100>`、`/blacklightmusic gap <0-30>`、`/blacklightmusic menu <on|off>`。

### 3. 本地校验与复现命令

```bash
# 1. 运行打包工具全套自动化回归测试（防误匹配 + 24 曲目映射 + 子目录端到端）
python test_packer.py

# 2. 逐轨校验内置 100% 原创暗黑工业风成品包
python verify_pack.py dist/Blacklight-DarkIndustrial-Placeholder-BGM.zip

# 3. (可选) 从零重新程序合成原创 8 槽位暗黑工业风资源包（需要 numpy + ffmpeg）
python generate_placeholder_pack.py --output output/Blacklight-DarkIndustrial-Placeholder-BGM.zip
```

### 4. 验证范围与已知边界
- **已验证**：
  - `Blacklight-Dynamic-Music-Addon-1.0.0.jar` 已针对最新封板《黑光进化 8.0》（`1.2.0.swarm.35`）+ NeoForge `21.1.268` 完成 Java 21 编译、全套 JUnit 5 回归 **`16/16 PASS`**（含 `DistrictZoneHud.currentZone()` / `ClientSwarmCommands.lastState()` 反射绑定与 `blacklight` 命名空间校验）及零 JPMS 分裂包校验；
  - `test_packer.py` 全部回归通过（6 项防误匹配 + 24 条曲目映射 + 子目录共享 Boss 端到端）；
  - `verify_pack.py` 对 `dist/Blacklight-DarkIndustrial-Placeholder-BGM.zip` 的 `pack.mcmeta`、`sounds.json`、8/8 槽位覆盖与 Vorbis 流头校验全部通过。
- **明确未覆盖 / 边界**：
  - 独立封装的 `Blacklight-Dynamic-Music-Addon-1.0.0.jar` 已完成 L1 单测/字节码链接与 L2 确定性打包校验，尚未在真机黑光 8.0 图形客户端中完成完整 8 情境实听（L4 实机听感验收待装入客户端核验）；
  - 若未来黑光主仓库本身直接合入了动态配乐引擎，则勿再同时勾选本独立附属 Mod，避免重复注册同命名空间 `SoundEvent`。

## 三、许可与版权声明

- 本仓库中的 Python 脚本、测试与 JSON 映射配置采用 **GPL-3.0-only** 许可，见 [LICENSE](LICENSE)。
- `dist/Blacklight-DarkIndustrial-Placeholder-BGM.zip` 中的 8 首原创程序合成暗黑工业曲目（由 `generate_placeholder_pack.py` 生成）采用 **CC0-1.0（公有领域贡献）** 发布，可随《黑光进化》自由分发、修改或二次混音。
- 本仓库的 `build_ost_pack.py` 与 `prototype1_track_map.json` 仅为**通用本地音频格式转换与自动归类工具**；任何用户使用该工具打包个人本地音频时，须自行确保拥有对应音频的合法使用权限。
