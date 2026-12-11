# 诗芽 · PoetrySprout（小学低年级古诗背诵 App）

面向小学低年级学生（6~9 岁）与辅导家长的 **Android 平板锁定横屏** 古诗背诵系统，内置 **斗半匠《小学生必背古诗词 75+80 首》（155 首，100% 覆盖小学语文课本 113 首）** 校对词库，采用 **纯自然日 8 轮艾宾浩斯记忆曲线 + 任意节点分级遗忘抢救算法**，后端完全对齐阿里云 `Docker Compose + Caddy 2 + Fastify 5 + Prisma 5 + PostgreSQL 16` 私有化架构。

---

## 目录结构

```text
PoetryMemorization/
├── docs/                                # 需求文档、架构与算法设计文档、UI规范、高保真原型
│   ├── 01-需求文档.md
│   ├── 02-设计文档.md
│   ├── 03-UI设计稿.md
│   └── ui-prototype.html
├── data/
│   └── poems-dbj-75-80.json             # 155首（75+80，含课内113首）带校对拼音与译文词库
├── server/                              # 阿里云私有后端（共用现有 postgres + caddy，独立 poetry 库与容器）
│   ├── docker-compose.poetry.yml
│   ├── Caddyfile.snippet
│   ├── scripts/
│   │   ├── init-poetry-db.sh            # 在现有 postgres 容器初始化独立 poetry 数据库
│   │   └── backup-postgres.sh           # 多库循环备份脚本（保留 14 天）
│   └── api/                             # Fastify 5 + Prisma 5 + 艾宾浩斯引擎与单元测试
└── android/                             # Android 平板锁定横屏 Jetpack Compose App（Offline-First）
```

---

## 核心特性

1. **纯自然日 8 轮艾宾浩斯算法（约 105 天毕业）**：
   - 节点序列：`+1天(连背第2天) → +1天(连背第3天) → +2天 → +4天 → +7天 → +15天 → +30天 → +45天`（次日 07:00 解锁）；毕业后首抽 `+120 天`，后续 `+180 天`。
   - **任意节点遗忘抢救**：基于“重学节省效应”，早期重打连背地基，中后期不打回原点——轻度模糊走 `[+1d]`/`[+1d,+3d]` 回退 1~2 档，重度忘记当场唤醒 1 遍后走纯天级 `[+1d,+3d]`/`[+1d,+3d,+7d]` 抢救并回归目标轮次，配 `ef` 难度系数与钉子户（`isLeech`）保护。
   - **逾期动态顺延 + 无损撤销**：始终以真实打卡日推算下一次复习，且每次打卡保存 `beforeSnapshot` 支持一键回滚。
2. **Android 平板锁定横屏（`sensorLandscape`）**：
   - 护眼宣纸主题、左侧 96dp 常驻导航轨 + 双栏布局；
   - 沉浸背诵舞台支持 **全文跟读 / 首字提示 / 易错挖空 / 全遮盲背**、带声调拼音开关、Android 原生中文慢速朗读；
   - 内置 155 首预置词库一键加入初学 + 自由录入新古诗（点击多音字一键校正读音）；
   - Room 本地离线优先存储，断网可用，联网一键增量同步至阿里云。

---

## 快速开发与部署

### 1. 后端本地测试与预置词库重生成
```bash
cd server/api
npm install
npm run build:presets   # 重新生成并校验 155 首（含课内 113 首）JSON 词库
npm test                # 运行艾宾浩斯算法与 Fastify API 单元测试
```

### 2. 部署到阿里云服务器（复用 `/opt/app` 的 PostgreSQL 16 + Caddy 2）
```bash
# 1. 同步后端代码与编排文件到阿里云 /opt/app
rsync -avz --exclude 'node_modules' --exclude '.env' server/api/ root@47.105.114.38:/opt/app/poetry-api/
rsync -avz server/docker-compose.poetry.yml root@47.105.114.38:/opt/app/
rsync -avz server/scripts/ root@47.105.114.38:/opt/app/scripts/

# 2. 在服务器初始化独立 poetry 数据库与 .env.poetry（chmod 600）
ssh root@47.105.114.38 "POETRY_PASSWORD='你的强密码' bash /opt/app/scripts/init-poetry-db.sh"

# 3. 按 server/Caddyfile.snippet 更新 /opt/app/Caddyfile 并叠加启动
ssh root@47.105.114.38 "cd /opt/app && docker compose -f docker-compose.yml -f docker-compose.poetry.yml up -d --build && docker compose restart caddy"
```

### 3. 编译并安装 Android 平板 APK
```bash
cd android
./gradlew testDebugUnitTest assembleDebug
# 安装到已连接 USB 调试的安卓平板：
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
