# Blacklight: Dynamic BGM（《黑光进化》动态配乐整合 Mod）

> 面向《黑光进化（Blacklight: Ascension）》的一体化动态配乐附属 Mod：**内置动态切歌引擎与完整 8 槽位全套配乐（`Blacklight-BGM-1.0.0.jar`）**，放入 `mods/` 即可开箱即用，无需额外挂载资源包；兼容 Minecraft `1.21.1` / NeoForge `21.1.244+` 与黑光 `1.1-test.11` 至 `1.2.0` / 8.0。

## 一、下载与安装（PCL 启动器适用）

前往本仓库 [Releases 页面](https://github.com/yfcyy889-ops/blacklight-dynamic-bgm/releases) 下载（两种方式二选一即可）：

### 方式一：单文件整合版（推荐，最省事）
1. 下载 **`Blacklight-BGM-1.0.0.jar`**（`47.3 MB`，纯客户端 Mod，已内嵌切歌引擎与全部配乐）。
2. 将 `.jar` 放入实例的 **`mods/`** 目录，在 PCL 的 Mod 管理中与《黑光进化》主 Mod **并排勾选**（无需再放任何资源包）。
3. 进游戏输入 **`/blacklightmusic ui`** 打开可视化配乐控制台，确认顶部显示 **`8/8`**，即可试听 8 种情境、调节音量/淡入淡出/曲间间隔，或保持「自动动态切曲」。

### 方式二：纯音乐资源包（可选）
如果你只需要纯音乐资源包（例如主 Mod 已内置切歌引擎，或只想单独挂载音效包）：
1. 下载 **`Blacklight-BGM.zip`**（`47.3 MB`）。
2. 放入实例的 **`resourcepacks/`** 目录（不要放进 `mods/`），进游戏在 **选项 → 资源包** 中启用即可。

## 二、核心特性

1. **8 种战局平滑切换（Crossfade）**：
   - 标题主菜单播放专属主题曲，进入存档后平滑过渡至城市巡航；
   - 进入红区、伪装潜入军事基地、深入母巢、触发通缉追猎、开启尸潮大战/RTS 指挥或遭遇 Boss 决战时，按战局优先级自动升级配乐。
2. **精准防误触发过滤**：自动排除玩家驯化的活体九头蛇、友方收编巢群与未通缉巡逻军方，避免误切追猎或 Boss 曲。
3. **节奏控制与唱片机让路**：日常探索曲之间默认保留 5 秒间隔，战斗/追猎/Boss 保持 0 间隔连贯衔接；播放 Minecraft 唱片机时自动淡出让路，结束后平滑恢复。

## 三、8 槽位动态配乐与客户端指令

| 槽位 ID (`commandName`) | `SoundEvent` (`blacklight:...`) | 优先级 | 最短驻留 | 升级防抖 | 探索间隔 | 游戏内触发情境 |
| :--- | :--- | :---: | :---: | :---: | :---: | :--- |
| `menu` | `music.menu` | `25` | `40` (2.0s) | `4` (0.2s) | `true` | Minecraft 标题主菜单界面 |
| `city` | `music.explore.city` | `50` | `80` (4.0s) | `20` (1.0s) | `true` | 城市巡航 / 绿黄区探索与滑翔 |
| `red_zone` | `music.explore.red_zone` | `100` | `100` (5.0s) | `20` (1.0s) | `true` | 红区高危感染带探索 |
| `stealth` | `music.stealth` | `200` | `100` (5.0s) | `16` (0.8s) | `true` | 伪装潜行 / 军事基地渗透 |
| `hive` | `music.hive` | `300` | `120` (6.0s) | `16` (0.8s) | `true` | 母巢深渊 / 巢穴清剿（48 格内） |
| `alert_chase` | `music.alert_chase` | `400` | `120` (6.0s) | `8` (0.4s) | `false` | 黑守/军方通缉追猎与交火（56/64 格） |
| `horde_war` | `music.horde_war` | `500` | `140` (7.0s) | `14` (0.7s) | `false` | 尸潮全面战争 / RTS 高空指挥模式 |
| `boss` | `music.boss.greene` | `600` | `160` (8.0s) | `6` (0.3s) | `false` | 格林 / 至尊猎手 / 野生九头蛇决战（96/72 格） |

**常用客户端指令**：
- `/blacklightmusic ui`：打开可视化控制面板（音量滑条与 8 槽位实时试听）
- `/blacklightmusic status`：查看当前音乐状态与槽位
- `/blacklightmusic force <auto|menu|city|red_zone|stealth|hive|alert_chase|horde_war|boss>`：手动切曲或恢复自动模式
- `/blacklightmusic volume <0-100>` / `/blacklightmusic gap <0-30>` / `/blacklightmusic menu <on|off>`

## 四、仓库说明与许可

- `addon/` 为客户端动态切歌附属 Mod 的 Java 21 源码与构建测试文件；成品下载统一位于 [Releases](https://github.com/yfcyy889-ops/blacklight-dynamic-bgm/releases)。
- 若未来《黑光进化》主 Mod 本体直接内置了同命名空间动态配乐引擎，请勿同时勾选本附属 Mod，避免重复注册 `SoundEvent`。
- 本仓库代码采用 **GPL-3.0-only** 许可，见 [LICENSE](LICENSE)。
