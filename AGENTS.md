# PoetryMemorization 开发规范与需求流程（AGENTS.md）

本文件用于规范 AI Agent 在本项目中的需求开发、变更管理、交付与归档流程。

---

## 一、入口规则：流程分流（每次必问）

每当用户提出新需求或修改诉求时，**必须先向用户确认**走以下哪条流程，再开始后续工作：

1. **需求流程**：适用于新功能、较复杂改动或需要完整设计与评审的事项，严格执行下方 **7 阶段流程**。
2. **简单变更流程**：适用于小修小改、明确 Bug 修复、文案/样式微调等轻量事项。
   - **不生成需求文档、不走阶段 1~4**。
   - 直接进行：**编码 → 自测 → 独立视角代码审查**（参照第四节审查清单）。
   - 完成后停下与用户确认；用户确认后：**先做本地 `git commit` 保存干净版本**，再执行 **代码部署、生成安装包**，并通知用户进行自测。
   - 用户自测通过并通知后，按 **知识库沉淀粒度规范** 更新项目知识库，追加知识库 commit（如适用），最后将本地代码推送到远程仓库。

---

## 二、需求流程（7 阶段）

### 0. 目录与进度台账规范

- **需求目录**：每次提出新需求，均在 `docs/` 下新建独立目录，命名格式为：
  `docs/yyyy-mm-dd-序号-需求简述/`（例如：`docs/2026-12-11-01-背诵统计看板/`，序号按当日从 `01` 递增）。
  以后所有与本次需求相关的文档（需求、设计、评审、实施计划等）均存放于该目录内。
- **进度台账文档**：在需求目录下新建 `00-进度状态.md`，专门记录：
  - **已完成阶段名称及简述**
  - **下一阶段名称及简述**
  每次阶段推进或变更时同步更新该文档。

### 阶段 1：需求阶段
- 根据用户描述在需求目录下生成需求文档（如 `01-需求文档.md`）。
- 完成后**停下流程与用户确认**，获得批准后进入阶段 2。

### 阶段 2：设计阶段
- 根据已确认的需求文档，在需求目录下编写设计文档（如 `02-设计文档.md`）。
- 完成后**停下流程与用户确认**，获得批准后进入阶段 3。

### 阶段 3：设计评审
- **独立评审原则**：禁止由编写设计的同一对话上下文直接自审；须拉起**独立上下文子代理**（或切换不同模型），以挑刺/红队视角结合需求文档与现有代码进行设计评审（重点检查架构假设、离线同步冲突、算法边界、数据迁移兼容性等），在需求目录下生成评审文档（如 `03-设计评审.md`）。
- 完成后**停下流程与用户确认**，获得批准后进入阶段 4。

### 阶段 4：实施计划
- 根据设计文档编写分步骤的实施计划文档（如 `04-实施计划.md`）。
- 完成后**停下流程与用户确认**，获得批准后进入阶段 5。

### 阶段 5：执行阶段
- 严格按照实施计划逐步编码。
- **每完成实施计划中的一个步骤，必须立即进行自测**（区分 AI 可执行的后端/Android 单元测试与编译校验，以及需真机/模拟器验证的端上交互部分）；自测通过后，更新实施计划文档标记该步骤完成，再继续下一步，直至全部步骤完成。
- 全部完成并自测通过后**停下流程与用户确认**，获得批准后进入阶段 6。

### 阶段 6：代码审查
- **独立审查原则**：禁止由编码的同一对话上下文直接自审；须拉起**独立上下文子代理**（或切换不同模型），对照第四节《独立评审与审查检查清单》对本次改动的所有代码进行评审，在需求目录下生成代码评审文档（如 `05-代码审查.md`）。
- 完成后**停下流程与用户确认**，获得批准后进入阶段 7。

### 阶段 7：交付与归档
- 此时开发流程结束，严格按以下顺序执行：
  1. **部署前本地 Commit**：在确认准备部署后，先执行本地 `git commit` 保存可回退的干净代码版本。
  2. **代码部署与生成安装包**：执行服务端部署与 Android APK 构建（参考 `README.md` 中的指令，具体以项目配置为准）。
  3. **通知用户自测**：部署与打包完成后通知用户，等待用户亲自测试。
  4. **更新项目知识库**：用户自测通过并通知后，按 **知识库沉淀粒度规范** 更新项目知识库：
     - **只沉淀**：核心业务规则（如 8 轮艾宾浩斯间隔与抢救机制、状态机）、模块边界、关键接口契约与踩坑记录。
     - **不搬运**：具体函数/文件级实现细节留在代码与注释中，避免文档与代码脱节腐化。
  5. **推送远程仓库**：提交知识库变更（如适用）后，将本地代码推送到远程仓库。

---

## 三、中途需求/设计变更规则

在需求流程中发生涉及到需求或设计的变更时，按**当前所处阶段**分两种情况处理：

### 情况 A：变更发生在阶段 1 ~ 4（尚未进入编码）
1. 在当前阶段同步更新需求目录下的 **需求文档** 与/或 **设计文档**。
2. 不跳过尚未完成的评审或实施计划，继续按原阶段流程依次推进并停下确认。

### 情况 B：变更发生在阶段 5 及之后（已进入编码或待审查）
1. 同步更新当前需求目录下的 **需求文档** 与 **设计文档**。
2. 在 **实施计划文档末尾直接追加新的实施步骤**（不覆盖原有已完成步骤）。
3. 直接进入 **编码阶段（阶段 5）**：按新步骤编码、每步自测并更新实施计划文档。
4. 完成编码与自测后，执行 **代码审查（阶段 6）**（独立上下文/模型）并生成或更新评审文档，完成后停下与用户确认。
5. 用户确认后即处于 **阶段 7**，严格按阶段 7 的交付与归档流程执行。

---

## 四、独立评审与审查检查清单

阶段 3（设计评审）、阶段 6（代码审查）以及简单变更流程的审查环节，须至少覆盖以下本项目关键检查项：

1. **需求一致性与边界条件**：是否完整覆盖需求文档，异常输入/空状态/边界值是否处理。
2. **艾宾浩斯算法与打卡回滚**：8 轮间隔、任意节点遗忘抢救、`ef` 难度系数、`isLeech` 标记及 `beforeSnapshot` 撤销逻辑是否无回归风险。
3. **离线优先与双端同步**：Android `Room` 本地数据与后端 `PostgreSQL` 增量同步的幂等性、断网重试及冲突解决策略是否安全。
4. **接口鉴权与数据迁移**：API 鉴权、用户数据隔离、Prisma Schema 变更对存量数据的兼容性与回滚方案。
5. **Android 平板端稳定性**：`sensorLandscape` 横屏布局、配置变更/生命周期重建状态恢复、TTS 朗读资源释放。
6. **安全与敏感信息**：代码中是否出现硬编码密码、Token、私钥或未受 `.gitignore` 保护的敏感配置。

---

## 五、Agent 模型配置与子代理调度规范

### 1. 主 Agent 模型分工（Antigravity CLI）

- **阶段 2（设计阶段）**：使用 **`Gemini 4 Neon`**（`thought_level: high`）。若进入阶段 2 时当前主会话不是 `Gemini 4 Neon`，应先提醒用户切换后再编写设计文档；设计定稿进入后续阶段时切回 `Gemini 4 Hydrogen`。
- **其余全部阶段**（入口分流、阶段 1 需求、阶段 4 实施计划、阶段 5 编码自测、阶段 7 交付归档，以及简单变更流程）：使用 **`Gemini 4 Hydrogen`**（`thought_level: medium`）。

### 2. 子代理触发时机与模型分配

- **禁用约束**：不使用 Claude 系列模型（额度受限）及 Doubao 系列模型（`Doubao-*`）。
- **CLI 调度优先级**：优先使用 **`TRAE CLI`**（`trae`）；当 `TRAE CLI` 不可用或配额不足时，次选 **`Qoder CN`**（`qoder`）。

| 阶段 / 场景 | 触发策略 | 首选（TRAE CLI） | 次选（Qoder CN） |
| :--- | :--- | :--- | :--- |
| **阶段 3：设计评审** | **必选**（独立红队子代理） | `DeepSeek-V4-Pro-Official`（`high`）<br>备选：`qwen4-max` / `glm-5.4` | `dmodel`（DeepSeek-V4-Pro，`high`）<br>备选：`qmodel_latest` / `gmodel_latest` |
| **阶段 6：代码审查** | **必选**（独立审查子代理） | `DeepSeek-V4-Pro-Official`（`high`）<br>备选：`qwen4-max` / `glm-5.4` | `dmodel`（DeepSeek-V4-Pro，`high`）<br>备选：`qmodel_latest` / `gmodel_latest` |
| **简单变更：代码审查** | **非纯文案/样式改动时触发**；纯文案/样式可主 Agent 自核 | `DeepSeek-V4.1-Flash` 或 `qwen4-max` | `dfmodel`（DeepSeek-Flash）或 `qmodel_latest` |
| **阶段 1/2 前：代码库调研** | **按需**（跨 `android/` 与 `server/` 多模块大需求时触发，只读） | `DeepSeek-V4.1-Flash`<br>备选：`glm-5.3-flashx` | `qfmodel`（Qwen3.8-Flash）或 `dfmodel` |
| **阶段 5：双端并行编码** | **按需**（仅大需求且 API 契约锁定、改动目录隔离时使用 worktree 并行） | `qwen4-max` 或 `glm-5.4` | `qmodel_latest`（Qwen4-Max）或 `gmodel_latest`（GLM-5.4） |

- **不拉起子代理的环节**：入口分流询问、阶段 1 需求编写、阶段 2 设计编写、阶段 4 实施计划编写、阶段 7（Commit / 部署 / 构建 APK / 知识库更新 / Git 推送），以及简单变更的编码与自测，均由主 Agent 直接执行。

---

## 六、项目基础设施与工程规范收口

- [x] **项目知识库**：
  - 存放路径：`docs/knowledge/`（当前已有 [01-核心业务规则与架构契约.md](./docs/knowledge/01-核心业务规则与架构契约.md)）。
  - 维护粒度原则：仅沉淀核心业务规则、模块边界、关键接口契约与踩坑记录；不搬运函数/文件级实现细节，避免文档与代码脱节腐化。
- [x] **Git 与远程仓库信息**：
  - 远程仓库：`git@github.com:Gary23/PoetrySprout.git`（`origin`）
  - 默认主分支：`main`（本地已初始化并配置 `.gitignore`）
- [x] **部署与打包环境细节**：
  - **Android Debug 构建与单测**：`cd android && ./gradlew testDebugUnitTest assembleDebug`
  - **Android Release（R8 + 签名）构建**：`cd android && ./gradlew assembleRelease`
    - 签名配置：优先读取未入库的 `android/keystore.properties`（模板见 `android/keystore.properties.example`），次选环境变量 `POETRY_KEYSTORE_FILE` / `POETRY_KEYSTORE_PASSWORD` / `POETRY_KEYSTORE_ALIAS` / `POETRY_KEY_PASSWORD`；完全未配置时降级为 debug 签名并打告警；半配置或 keystore 缺失时直接中断构建。
    - 一次性生成正式密钥：`keytool -genkeypair -v -keystore android/release.keystore -alias poetrysprout -keyalg RSA -keysize 2048 -validity 10000`（严禁将 `.keystore`/`.jks` 与 `keystore.properties` 提交至 Git）。首次从 Debug 换装正式签名 Release 时需先云端同步后卸载旧 Debug 包（`adb uninstall cn.falimora.poetry`）。
    - 默认服务地址：通过 `-PPOETRY_DEFAULT_SERVER_URL=...` 或 `android/local.properties` 中的 `poetry.defaultServerUrl=...` 注入 `BuildConfig.DEFAULT_SERVER_BASE_URL`（当前默认 `http://47.105.114.38/poetry`）。明文 HTTP 兼容通过 `network_security_config.xml` 显式治理（家长自定义私有 HTTP 地址需自行承担明文传输风险）。
  - **阿里云后端部署**（复用 `/opt/app` 的 PostgreSQL 16 + Caddy 2，具体脚本见 `server/scripts/init-poetry-db.sh` 与 `server/docker-compose.poetry.yml`）：
    - 使用 `rsync` 同步 `server/api/`（排除 `node_modules` 与 `.env`）、`server/docker-compose.poetry.yml` 与 `server/scripts/` 至 `/opt/app`；
    - 通过 `POETRY_PASSWORD='...' bash /opt/app/scripts/init-poetry-db.sh` 初始化独立库与用户（敏感密码严禁硬编码或提交至仓库）；
    - 在 `/opt/app` 执行 `docker compose -f docker-compose.yml -f docker-compose.poetry.yml up -d --build && docker compose restart caddy`。
