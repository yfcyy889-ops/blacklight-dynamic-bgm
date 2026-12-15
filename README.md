# Blacklight: Dynamic BGM & Soundtrack Pack Toolkit（《黑光进化》动态配乐资源包与打包工具）

> **一句话看懂这是什么**：专为《黑光进化（Blacklight: Ascension）》**8 情境动态配乐引擎（`BlacklightMusicDirector`）**打造的独立音乐资源包仓库——内含**100% 原创/免版权暗黑工业风 8 槽位现成配乐包**（解压都不用，放进 `resourcepacks/` 立刻能听），同时提供一键脚本，方便玩家把**自己合法拥有的本地音乐**自动规范化打包成同格式动态配乐包。

> ⚠️ **严格版权声明**：本仓库**绝对不包含、也不分发任何第三方商业游戏原声（OST）音频文件**。仓库内附带的 `Blacklight-DarkIndustrial-Placeholder-BGM.zip`（4.24 MiB / 4,450,654 B）全部由仓库内的开源 Python 合成器（`generate_placeholder_pack.py`）从零程序合成，无任何版权风险。

---

## 一、给玩家与主创的简明说明（人话版）

### 1. 为什么要把 BGM 拆成独立资源包，而不是直接塞进黑光 Mod？
1. **保持 Mod 本身轻快**：黑光主 Mod 的安装包体积有严格上限；把动态切歌程序留在 Mod 里、把音频留在外部资源包，主 Mod 不会因为塞几十 MB 音乐而臃肿。
2. **热插拔零重启、卸载零报错**：在 Minecraft **选项 → 资源包** 里随时启用、换包或关闭，**不用重启游戏**；不装任何配乐包时自动静音退回 MC 原版音乐，绝不刷红字报错。
3. **8 种战局自动丝滑切换，不乱吵人**：
   - 标题主菜单就能响起专属主题曲，进存档后平滑淡入淡出切进城市巡航；
   - 进入红区、伪装潜入军事基地、钻进母巢、触发黑守通缉、拉响万级尸潮大战/RTS 指挥、开打格林或至尊猎手 Boss，音乐会自动按紧张程度无缝升级；
   - **聪明防误触**：不会因为你家驯化的活体九头蛇、自己收编的友方尸潮、或和平路过的巡逻兵就乱响追猎/Boss 曲；
   - **自然呼吸感**：平时探索曲之间默认留 5 秒安静呼吸间隔，打仗/追猎/Boss 保持 0 间隔紧咬；你放 MC 唱片机时配乐自动淡出让路，唱片停了再平滑回来。

### 2. 两步体验现成原创配乐包

> **前置说明**：游戏内自动切歌依赖黑光 Mod 的动态配乐引擎（`feat/blacklight-music-director`，将作为独立小 PR 合并进主仓库；已搭载该引擎的试玩版/后续正式版可直接开箱使用）。

1. 从本仓库 `dist/`（或 Releases）下载 **`Blacklight-DarkIndustrial-Placeholder-BGM.zip`**（4.24 MiB，100% 原创暗黑工业风，8/8 情境全覆盖），放进游戏目录的 `resourcepacks/`。
2. 在游戏内 **选项 → 资源包** 启用它；输入 **`/blacklightmusic ui`** 打开可视化配乐控制台，确认顶部显示 **`8/8`**，可以一键试听 8 种情境、调音量/淡入淡出/曲间间隔，或切回「自动动态切曲」。

### 3. 想换上你自己合法拥有的本地音乐？（一键打包）
如果你本地有自己创作的配乐或个人合法购买的本地音频（支持 `.mp3 / .flac / .wav / .ogg / .m4a / .opus / .mp4 / .webm`）：
1. 安装 Python 3.10+ 与 FFmpeg（确保 `ffmpeg`、`ffprobe` 在系统 `PATH` 中）。
2. 把你的本地音频放进仓库的 `input_ost/` 目录（可按 8 个槽位建子文件夹如 `input_ost/boss/`、`input_ost/city/`，脚本也支持按文件名智能归类）。
3. 运行：
   ```bash
   python build_ost_pack.py --input input_ost --output output/My-Blacklight-BGM.zip
   ```
   （Windows 用户也可直接双击 `pack_custom_bgm.bat`。）
4. 脚本会自动完成：跳过超长合集视频与重复曲目 → 多线程转码为 MC 原生流式立体声 Ogg Vorbis（`44.1 kHz`）→ 统一响度至广播级 `-15 LUFS`（避免切歌忽大忽小）→ 生成标准 `pack.mcmeta` 与 `sounds.json` → 用 `verify_pack.py` 逐轨校验。

---

## 二、给开发者与 AI 审阅助手的技术规格（Technical Specification）

> **AI Agent Quick Context**：本仓库交付两类完全解耦的资产——(1) 面向 `BlacklightMusicDirector` 的标准外部音乐资源包（`pack_format: 34`，`supported_formats: [15, 48]`，命名空间 `blacklight`）；(2) 离线程序化合成器、自定义音频规范化打包器与自动化回归测试套件。**Mod 侧的 Java 播放状态机（13 文件，位于黑光主仓独立分支 `feat/blacklight-music-director`）不放入本仓库**，二者仅通过下方的 8 槽位 `SoundEvent` 协议契约对接。

### 1. 仓库结构

```text
blacklight-dynamic-bgm/
├── dist/
│   ├── Blacklight-DarkIndustrial-Placeholder-BGM.zip   # 4.24 MiB 100% 原创程序合成 8/8 槽位成品资源包
│   └── SHA256SUMS.txt                                  # SHA-256 校验清单
├── generate_placeholder_pack.py    # 零版权纯 NumPy + FFmpeg 程序合成器（可完全离线复现 dist 成品）
├── build_ost_pack.py               # 本地自有音频一键规范化打包器（EBU R128 -15 LUFS / 44.1kHz Ogg）
├── prototype1_track_map.json       # 8 槽位自动分类规则与关键词映射表（纯 JSON 元数据，零音频）
├── verify_pack.py                  # 资源包成品全检器（ZIP/JSON/SoundEvent/Ogg 流头逐轨验证）
├── test_packer.py                  # 自动化回归测试（防误匹配 + 24 条分类映射 + 子目录共享 Boss 端到端测试）
├── pack_custom_bgm.bat             # Windows 本地快捷打包入口（默认读 input_ost/）
├── input_ost/.gitkeep              # 本地音频放置目录（已被 .gitignore 屏蔽，防误提交版权文件）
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

### 4. 已验证范围与已知边界（诚实披露）
- **已验证**：
  - `test_packer.py` 全部回归通过（6 项防误匹配 + 24 条曲目映射 + 子目录共享 Boss 端到端）；
  - `verify_pack.py` 对 `dist/Blacklight-DarkIndustrial-Placeholder-BGM.zip` 的 `pack.mcmeta`、`sounds.json`、8/8 槽位覆盖与 Vorbis 流头校验全部通过；
  - 主 Mod `feat/blacklight-music-director` 离线单测（15/15 + 14/14）已通过。
- **明确未覆盖 / 边界**：
  - 本资源包需配合包含 `BlacklightMusicDirector` 的黑光客户端版本才能自动切歌（在未合入动态配乐 PR 的旧版黑光里启用不会报错，但不会触发自动情境切曲）；
  - 与最新《黑光 8.0》（`1.2.0`）正式合流后的 L3/L4 实机长时切歌听感验收，将在主仓提交独立「动态配乐引擎 PR」时补齐实测回执。

---

## 三、许可与版权声明

- 本仓库中的 Python 脚本、测试与 JSON 映射配置采用 **GPL-3.0-only** 许可，见 [LICENSE](LICENSE)。
- `dist/Blacklight-DarkIndustrial-Placeholder-BGM.zip` 中的 8 首原创程序合成暗黑工业曲目（由 `generate_placeholder_pack.py` 生成）采用 **CC0-1.0（公有领域贡献）** 发布，可随《黑光进化》自由分发、修改或二次混音。
- 本仓库的 `build_ost_pack.py` 与 `prototype1_track_map.json` 仅为**通用本地音频格式转换与自动归类工具**；任何用户使用该工具打包个人本地音频时，须自行确保拥有对应音频的合法使用权限，且不得将受商业版权保护的音频上传至公开仓库或对外分发。
