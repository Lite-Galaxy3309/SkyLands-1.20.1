# SkyLands

睡觉时有概率把你送进某个"梦境世界"(地形由 **DreamGenerator / OldGenerator** 生成),
死在梦境里或者掉出虚空就送回主世界。

> **月球不在这个插件里。** 月球由独立的 [MoonDream](https://github.com/Lite-Galaxy3309/MoonDream-1.20.1) 管理
> (主世界飞到 y=700 进入)。本插件的 `worlds` 段里不要再写 `moon`,
> 也不要把 `generator-id` 写成 `moon` —— DreamGenerator 已经没有这个 id 了,只会拿到 null。

---

## 依赖

| 插件 | 必需 | 说明 |
|---|---|---|
| **DreamGenerator**(`OldGenerator`) | 必需 | 提供 `sb173` / `b173` / `alpha` / `alpha_winter` / `infdev` 生成器 |
| Guide | 可选 | 登录提示,`softdepend` |

运行环境:Paper 1.20.1 + Java 17。

---

## 快速开始

1. 把 `SkyLands-1.20.1.jar` 和 `DreamGenerator-1.20.1.jar` 放进 `plugins/`
2. 启动一次,插件会生成 `plugins/SkyLands/config.yml`
3. 改 `worlds` 段(默认已经配了 6 个世界),重启
4. `/skylands status` 确认梦境世界都建好了

服务端根目录会自动出现与 `worlds` 的 key **同名**的世界文件夹
(`skylands/`、`alpha/`、`beta/`、`infdev/`、`winter/`、`alphanether/`)。

---

## 配置

### 全局

| 键 | 默认 | 说明 |
|---|---|---|
| `enabled` | `true` | 总开关 |
| `chance` | `15` | 睡觉被送走的总概率(0~100,支持小数) |
| `disable-mob-spawning` | `true` | 梦境世界禁止刷怪 |
| `sleep.require-overworld` | `true` | 只有主世界睡觉才算数 |
| `sleep.skip-if-in-dream` | `true` | 已经在梦境里的玩家不重复送 |

> `chance` 是"被送走"的**总**概率,**不是**每个世界各判一次。
> 命中后在所有梦境世界里**等概率随机**挑一个。

### `worlds` 每个世界

| 键 | 默认 | 说明 |
|---|---|---|
| `generator-id` | — | 交给 DreamGenerator:`sb173` / `b173` / `alpha` / `alpha_winter` / `infdev` |
| `environment` | `NORMAL` | `NORMAL` 或 `NETHER`(**不支持 `THE_END`**) |
| `spawn-y` | `0` | 出生平台高度;`0` = 自动取原点最高方块 |
| `fallback-y` | `100` | 自动探测失败时用这个高度铺平台 |
| `spawn-platform-radius` | `3` | 出生平台半径(方块);`0` = 不铺 |
| `void-y` | `0` | 掉到这个 Y 以下就送回主世界 |
| `winter-mode` | `false` | 仅 `winter` 世界用:常驻降雪 + 补雪/结冰 |

---

## 默认世界

| key | generator-id | 是什么 |
|---|---|---|
| `skylands` | `sb173` | **Beta 1.7.3 天域**(浮空岛) |
| `alpha` | `alpha` | Alpha 1.2.3_02 主世界 |
| `beta` | `b173` | Beta 1.7.3 主世界 |
| `infdev` | `infdev` | InfDev 227 高度图地形(海洋多、有砖块金字塔) |
| `winter` | `alpha_winter` | Alpha v1.0.4 冬天模式 |
| `alphanether` | `b173` + `environment: NETHER` | Alpha 1.2.0 下界(128 格高巨洞) |

细节:

- **alpha**:砂砾噪声的 X/Z 是交叉的(`var2*16, 109.0134, var1*16`),和 Beta 相反 ——
  地形起伏完全一样,但砂砾斑块沿对角线镜像
- **alphanether**:走 `NETHER` 分支,`generator-id` 只要合法即可;顶部封着基岩,
  所以 `spawn-y` 不要写死成"取最高方块",否则会拿到天花板
- **winter**:地形和 `alpha` 完全一样,只换表层

---

## 指令

| 指令 | 权限 | 说明 |
|---|---|---|
| `/skylands status` | `skylands.use` | 查看总开关、概率、世界列表 |
| `/skylands on` / `off` | `skylands.admin` | 总开关 |
| `/skylands chance <0-100>` | `skylands.admin` | 改睡觉概率(即时生效) |
| `/skylands warp [玩家] [世界]` | `skylands.admin` | 送进梦境(不给世界名就随机) |
| `/skylands leave [玩家]` | `skylands.admin` | 送回主世界 |
| `/skylands reload` | `skylands.admin` | 重载配置 |

别名:`/sky`、`/tianyu`。

## 权限

| 权限 | 默认 | 说明 |
|---|---|---|
| `skylands.use` | `true` | 允许睡觉时被送进梦境 |
| `skylands.admin` | `op` | 开关 / 概率 / 传送他人 / 重载 |

---

## 行为细节

- **睡觉只判定一次**:`chance%` 命中后,在所有梦境世界里等概率随机挑一个
- **只有主世界睡觉才算数**;已经在梦境世界里的玩家不会再被送
- **死在梦境** → 回主世界重生点(床/锚)
- **掉出虚空**(`y < void-y`)→ 回主世界重生点
- **出生平台**:`spawn-platform-radius` 半径的方台;`spawn-y: 0` 时自动找该列最高方块,
  找不到就用 `fallback-y`
- **冬天模式**(`winter-mode: true`):常驻降雪,并且每秒按
  "64 个区块 × 每区块 2 列" 的速度套 Alpha 1.0.4 的 `World.tick` 规则补雪 / 把水面冻成冰

---

## 构建

```bash
# 工作区根目录
scripts/build-skylands-1.20.1.cmd
```

产物:`target/SkyLands-1.20.1.jar`
(Maven 本地仓库用 `.m2repo`,JDK 17)

---

## 已知限制

- `environment: THE_END` 不支持 —— DreamGenerator 碰到末地会直接抛异常,该世界会被跳过
- 梦境世界的地形完全由 DreamGenerator 决定,本插件只负责"送人 / 送回 / 铺平台 / 冬季规则"
- 概率、虚空线改完即时生效;`worlds` 段的增删要重启才生效
