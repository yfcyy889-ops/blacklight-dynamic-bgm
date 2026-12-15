# Blacklight: Dynamic Music Addon（《黑光进化》一体化动态配乐附属 Mod）

> 面向《黑光进化（Blacklight: Ascension）》的独立客户端动态配乐附属 Mod（Minecraft `1.21.1` / NeoForge `21.1.244+`）：单文件 `.jar` 内置 **8 情境动态切歌引擎（`BlacklightMusicDirector`）** 与内置默认 8 槽位暗黑工业风配乐，直接放入 `mods/` 与黑光 8.0 并排勾选即可生效，同时支持任意外挂音乐资源包无缝覆盖。

---

## 一、动态配乐简介与使用指南

### 1. 核心特性
1. **单文件开箱即用**：动态切歌引擎与默认 8 槽位配乐整合在同一个客户端 `.jar` 中，无需再额外手动配置资源包，也不会增大黑光主 Mod 包体。
2. **8 种战局平滑切换与精准防误触发**：
   - 标题主菜单即可播放专属主题曲，进入存档后通过 Crossfade 平滑过渡至城市巡航；
   - 进入红区、伪装潜入军事基地、深入母巢、触发通缉追猎、开启尸潮大战/RTS 指挥或遭遇 Boss 决战时，按战局优先级自动升级配乐；
   - 自动排除玩家驯化的活体九头蛇、友方收编巢群与未通缉巡逻军方，避免误触发追猎或 Boss 曲；
   - 探索曲之间默认保留 5 秒呼吸间隔，战斗/追猎/Boss 保持 0 间隔连贯衔接；播放 Minecraft 唱片机时自动淡出让路，结束后平滑恢复。
3. **支持外部资源包无缝覆盖**：如需替换为自己的歌单，将符合 8 槽位 `sounds.json` 规范的音乐 `.zip` 放入 `resourcepacks/` 并在 **选项 → 资源包** 启用，即可热重载覆盖内置默认配乐，无需修改 `.jar`。

### 2. 安装与启用（PCL 启动器适用）

1. 前往本仓库右侧 **Releases** 下载 **`Blacklight-Dynamic-Music-Addon-1.0.0.jar`**（兼容 Minecraft `1.21.1` / NeoForge `21.1.244+` 与《黑光进化》`1.1-test.11` 至 `1.2.0` / 8.0）。
2. 将 `.jar` 放入实例的 `mods/` 目录，在 PCL 的 Mod 管理中与黑光主 Mod **并排勾选**即可。
3. 进游戏后输入 **`/blacklightmusic ui`** 打开可视化控制面板，可查看已加载槽位（`8/8`）、一键试听 8 种情境、调节音量/淡入淡出时长/探索曲间间隔，或随时切换自动切曲。

---

## 二、动态配乐协议与技术规格（Technical Specification）

> **架构速览（Technical Summary）**：独立客户端 NeoForge 1.21.1 附属 Mod（`modId = "blacklight_music"`，包名 `io.blacklight.music`，与主 Mod `com.codex.blacklight.*` 零 JPMS 分裂包冲突）。通过 `DeferredRegister` 在 `blacklight` 命名空间下注册 8 个情境 `SoundEvent`，默认由 JAR 内 `assets/blacklight/sounds.json` 与内置流式 Ogg 曲目提供播放源，外部资源包以 `"replace": true` 覆盖即可热生效。

### 1. 仓库结构

```text
blacklight-dynamic-bgm/
├── addon/                          # 独立动态切歌附属 Mod 源码与测试（Java 21）
│   ├── src/main/java/io/blacklight/music/  # BlacklightMusicAddonMod / Director / State / Bridge / Commands / Screen / Config
│   ├── src/main/resources/         # neoforge.mods.toml、8 槽位 sounds.json 与默认音轨、48 键中英双语 lang
│   ├── src/test/java/io/blacklight/music/  # BlacklightMusicDirectorTest（含黑光 8.0 反射绑定与命名空间校验）
│   └── build.py                    # 可移植 Java 21 编译与打包脚本
├── .gitignore
├── LICENSE
└── README.md
```

### 2. 8 槽位动态配乐协议契约（`MusicCue.java`）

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

#### 外挂资源包覆盖 `sounds.json` 契约示例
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
- **音频规格**：`44100 Hz` 立体声 Ogg Vorbis（`.ogg`），`stream: true` 避免长音轨占用内存；推荐统一响度至 EBU R128 `-15 LUFS`。
- **防误触发与混音不变量（`BlacklightMusicDirector`）**：
  - 扫描周期 `10 ticks`、战斗尾音保持 `120 ticks`、友方巢群名册同步 `200 ticks`；
  - 排除 `planted`/抵达/蜕皮捕获状态九头蛇、友方收编巢群与 `alert == 0` 和平巡逻单位；
  - 仅向流式唱片机（`SoundSource.RECORDS`）淡出让路，忽略音符盒；警笛触发时同步 `duckGain` 平滑压低；主音量/音乐音量归零再拉起时自动恢复。
- **客户端指令**：`/blacklightmusic ui`、`/blacklightmusic status`、`/blacklightmusic force <auto|menu|city|red_zone|stealth|hive|alert_chase|horde_war|boss>`、`/blacklightmusic volume <0-100>`、`/blacklightmusic gap <0-30>`、`/blacklightmusic menu <on|off>`。

### 3. 本地构建命令

```bash
python addon/build.py --blacklight <Blacklight-Ascension.jar> --libs-dir <NeoForge-21.1.244+-libs>
```

### 4. 验证范围与已知边界
- **已验证**：针对封板《黑光进化 8.0》（`1.2.0.swarm.35`）+ NeoForge `21.1.268` 完成 Java 21 编译、JUnit 5 全套回归 **`16/16 PASS`**（含 `DistrictZoneHud.currentZone()` / `ClientSwarmCommands.lastState()` 反射绑定、`"blacklight"` 命名空间与 48/48 中英词条同步）及零 JPMS 分裂包校验。
- **边界**：独立附属 Mod 尚未在图形化 MC 客户端完成完整 8 情境实机听感验收；若后续黑光主 Mod 本体合入同类动态配乐引擎，请勿同时勾选本附属 Mod 以免重复注册同命名空间 `SoundEvent`。

---

## 三、许可

源码采用 **GPL-3.0-only** 许可，见 [LICENSE](LICENSE)。
