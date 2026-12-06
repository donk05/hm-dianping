# 城隅 · CORNER — 城市好店、限时好价与探店社区全栈项目

> **发现城市角落里的好店、好价与好故事。**  
> 基于 **Spring Boot + MyBatis-Plus + MySQL + Redis / Redisson + RocketMQ 5.5.1** 与 **Vue 3 + TypeScript + Tailwind CSS v4 + Reka UI + TanStack Vue Query v5** 打造的商业级城市生活美学与高并发秒杀社区全栈工程。

---

## 核心亮点一览

### 1. 商业级视觉与交互体验（`web/`）
- **杂志编辑美学 + 动静双张力**：主站采用 Kinfolk / Monocle 克制留白与暖纸浅色 / 微醺暗夜双模式语义化令牌（`@theme` + 首屏前防闪烁脚本）；「限时好价 Drops」专区引入 SNKRS 式等宽服务端校时倒计时与实时库存进度条。
- **零 CLS 最短列瀑布流 & 左图右文路由同步弹层**：`tb_blog` 持久化真实首图宽高比（F6 前端测宽高原生兼容 WebP），点击笔记卡片通过 View Transitions 弹出左图右文详情并同步 `/blog/:id` URL，刷新直达独立页。
- **双模城市探索地图**：内置 `<CityExploreMap>` 适配器——配置 `VITE_AMAP_KEY` 时启用高德 JS API 2.0（联动暗色皮肤），未配置或离线时无缝回退交互式杭州 SVG 街区坐标雷达，支持商圈跳转、视口矩形检索与列表双向高亮。
- **全本地免版权 WebP 图库**：内置 71 个本地素材（36 张 WebP 实拍图总计仅 4.8MB + 25 个达人 SVG 头像 + 10 个分类图标），0 外链、0 裂图；Vite `manualChunks` 精细分包将首屏入口压至 **~20 kB gzip**。

### 2. 高并发分布式后端架构（`com.hmdp`）
- **两级限流 + RocketMQ 5.5.1 + Outbox + Redis Lua 秒杀闭环**：
  - 入口全局 `RRateLimiter` 令牌桶 + 用户维度 Lua 固定窗口限流（F8）+ 时间窗/状态校验。
  - Redis Lua 原子扣库存与一人一单资格校验 → MySQL 本地 Outbox 持久化 → RocketMQ 同步投递 `hmdp-seckill-order-topic` → 独立事务幂等落单 + 失败自动补偿与定时扫表恢复。
  - **三级结果轮询**（订单表 → Outbox → Redis 预占态）、**普通券限购 1 张同步直购**（F2）、**8 位 HMAC-SHA256 动态核销码**与仿真打孔电子票根、**15 分钟定时消息（`setDeliverTimeMs`）+ 每分钟扫表兜底关单回补**（F1/F3：取消/超时只回补库存，不恢复抢购资格）。
- **O5 互动消息通知中心（RocketMQ 异步解耦）**：
  - 点赞、评论回复、关注通过独立 Topic `hmdp-interaction-topic` 异步写入 `tb_notification`（Fail-Open 不阻塞主链路），配合 Redis 未读计数缓存与顶栏铃铛通知抽屉，支持按类型筛选、单条已读跳转与一键全读。
- **多级防击穿缓存与 GEO 地理检索**：
  - 商户详情整合布隆过滤器防穿透（Fail-Open）、空值随机抖动 TTL、冷启动互斥锁回源与逻辑过期异步重建（有界线程池）；`GET /home` 采用逻辑过期公共骨架 + `MGET` 实时库存/Pipeline 点赞态动态叠加。
  - `GET /shop/within` 支持 `GEOSEARCH BYBOX` → `GEORADIUS` 降级 → DB 兜底三级容错；写操作 `afterCommit` 自动同步 `shop:geo:*` 与 `shop:geo:all`。
- **高含金量社区、搜索与个人体系**：
  - **时间衰减热榜 ZSet**（`blog:hot`）、**HyperLogLog UV**（全站/商户/笔记维度）、**写扩散 `afterCommit` + Pipeline 分批推送 Feed 流**（修复跨页同时间戳滚动分页）、**两级扁平化零 N+1 评论树**（`UNION ALL` 预取 + CAS 级联软删）、**BitMap `BITFIELD` 月度签到热力图与首签幂等积分**、**`BootstrapWarmupRunner` 启动期幂等预热全部 Redis 派生缓存**。

---

## 系统架构图

```mermaid
flowchart LR
  Browser["浏览器 (PC / 移动端)"] --> Nginx["Nginx :8080\n/ -> SPA (html/app)\n/imgs/ -> 本地 WebP 图库\n/api/ -> 反向代理"]
  Nginx --> App["Spring Boot :8081\n(Java 8 / MyBatis-Plus)"]
  App --> MySQL[("MySQL 5.7/8.0\nhmdp 业务库 + Outbox")]
  App --> Redis[("Redis + Redisson\n缓存/布隆/Lua/GEO/HLL/BitMap/ZSet")]
  App -- "秒杀下单 / 15m定时关单 / 互动通知" --> RMQ["RocketMQ 5.5.1\nNameServer :9876 / Broker :10911"]
  RMQ -- "异步落单 / 超时回补 / 写入通知" --> App
```

---

## 快速启动（Windows PowerShell）

### 环境要求
- JDK 8、Maven 3.6+
- Node.js 20+（推荐 v24）与 npm
- MySQL 5.7 / 8.0、Redis 6.2+、RocketMQ 5.5.1（NameServer `:9876` + Broker `:10911`）

### 1. 初始化数据库与完整版种子数据
按顺序在 MySQL `hmdp` 库中执行以下脚本（均支持安全重复执行）：
1. `src/main/resources/db/hmdp.sql`（基础表结构）
2. `src/main/resources/db/rocketmq-seckill-migration.sql`（秒杀 Outbox 与一人一单索引）
3. `src/main/resources/db/fullstack-v2-migration.sql`（全栈扩列、`tb_banner` / `tb_favorite` / `tb_notification` 及高频复合索引）
4. `src/main/resources/db/seed-corner-demo.sql`（完整杭州演示数据集：10 类目、45 家好店、72 篇笔记、16 张多状态券、25 位达人、评论/关注/收藏/通知图谱）

> 启动后端后，`BootstrapWarmupRunner` 会自动幂等重建 Redis 中的 GEO 坐标、秒杀库存与元数据、`blog:hot` 热榜、点赞集合与粉丝 Feed 收件箱。

### 2. 启动后端服务（`:8081`）
```powershell
$env:MYSQL_PASSWORD = "<your-mysql-password>"
$env:REDIS_PASSWORD = "<your-redis-password>"

mvn '-Dmaven.repo.local=.m2repo' spring-boot:run
```

### 3. 启动前端开发或 Nginx 生产演示站点

**方式 A：开发期双进程热更新（`http://127.0.0.1:5173`）**
```powershell
Set-Location .\web
npm install
npm run dev
```

**方式 B：Nginx 生产构建演示（`http://127.0.0.1:8080`）**
```powershell
Set-Location .\web
npm install
npm run build

Set-Location ..
New-Item -ItemType Directory -Force -Path ".\nginx-1.18.0-hmdp\logs", ".\nginx-1.18.0-hmdp\temp" | Out-Null
Start-Process -FilePath ".\nginx-1.18.0-hmdp\nginx.exe" -WorkingDirectory ".\nginx-1.18.0-hmdp"
```

> 可选：如需在 `/nearby` 启用真实高德地图，可在 `web/.env.local` 配置 `VITE_AMAP_KEY` 与 `VITE_AMAP_SECURITY_JS_CODE`；未配置时自动以内置 SVG 街区坐标雷达运行。

### 4. 内置演示账号
- **手机号**：`13686869696`（昵称：**林知夏**，登录抽屉提供「一键填入账号密码」按钮）
- **默认密码**：`123456`（全部 25 位种子创作者均支持密码 `123456` 登录）

---

## 质量门禁与自动化测试

```powershell
# 1. 后端 124 项纯 Mockito 单元测试（零外部中间件依赖）
mvn '-Dmaven.repo.local=.m2repo' test '-Dtest=!HmDianPingApplicationTests'

# 2. 前端 ESLint + vue-tsc 类型检查 + Vite 生产打包
Set-Location .\web
npm run lint
if ($LASTEXITCODE -eq 0) { npm run typecheck }
if ($LASTEXITCODE -eq 0) { npm run build }

# 3. Playwright PC(1440×900) & 移动端(390×844) 双视口冒烟测试（需启动 Nginx :8080）
npm run test:e2e
# 如本地后端 :8081 已启动，可执行真实联调模式：
# $env:E2E_LIVE = "1"; npm run test:e2e
```

---

## 目录导航

```text
hm-dianping/
├─ src/main/java/com/hmdp/           # Spring Boot 后端（交易秒杀/缓存GEO/社区Feed/O5互动通知/鉴权）
├─ src/main/resources/
│  ├─ db/                            # 基础建表、幂等迁移与完整版杭州演示种子 SQL
│  └─ *.lua                          # 秒杀原子预占、补偿、库存回补、用户限流与解锁 Lua 脚本
├─ src/test/java/com/hmdp/           # 124 项纯 Mockito 单元测试与并发验证
├─ web/                              # Vue 3 + TS + Tailwind v4 现代前端工程与 Playwright 冒烟测试
└─ nginx-1.18.0-hmdp/
   ├─ conf/nginx.conf                # 生产 SPA 回退、强缓存、Gzip 与 /imgs/、/api/ 代理配置
   └─ html/
      ├─ app/                        # Vite 生产构建产物
      └─ hmdp/imgs/                  # 静态图片目录（seed/ 71 个本地 WebP/SVG 素材 + 用户上传）
```
