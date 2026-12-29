---
name: poem-illustrations
description: >-
  Generate borderless, text-free 16:9 picture-book illustrations for specified
  poems in PoetrySprout using the project's prompt specification and a
  delegated codex gpt-6.1-terra (high) subagent. Use when the user invokes
  poem-illustrations or asks to generate illustrations for one or more poems
  by poem name or presetCode.
---

# 古诗绘本配图生成技能（poem-illustrations）

当用户传入一首或多首古诗名称（或 `presetCode`，如 `江南`、`静夜思`、`DBJ-005`）要求生成配图时，按以下流程执行。

## 执行步骤

### 1. 定位目标古诗
1. 读取词库 [poems-dbj-75-80.json](../../../server/api/src/data/poems-dbj-75-80.json)，按用户传入的诗名或 `presetCode` 匹配目标条目，提取 `presetCode`、`title`、`dynasty`、`author`、`contentLines` 与 `translation`。
2. 若存在同名多首（例如两首《绝句》），先列出候选的 `presetCode`、作者与首句向用户确认后再继续；若词库中未找到，立即向用户说明并停止。

### 2. 引用项目生图提示词规范
必须读取并严格遵循项目内保存的规范文档（不得自行改写或脱离该规范）：
- [古诗绘本生图提示词规范.md](../../../docs/prompts/古诗绘本生图提示词规范.md)

### 3. 拉起 `codex` / `gpt-6.1-terra`（`high`）子 Agent 生图
1. 若本会话尚未调用过 `orchestrator_capabilities`，先调用一次确认 `codex` 与 `gpt-6.1-terra` 可用。
2. 调用 `delegate_task`（`mode: "async"`、`role: "implementation"`）：
   - `target`:
     ```json
     {
       "providerInstanceId": "codex",
       "model": "gpt-6.1-terra",
       "options": { "reasoningEffort": "high" }
     }
     ```
   - `task` 必须自包含，明确要求子 Agent：
     1. 读取 `/Users/yupengjun/PoetryMemorization/docs/prompts/古诗绘本生图提示词规范.md` 与 `/Users/yupengjun/PoetryMemorization/server/api/src/data/poems-dbj-75-80.json` 中对应古诗条目。
     2. 严格遵守规范中的四条铁律：
        - **一句一图**：张数严格等于 `contentLines.length`，按 `01..NN` 顺序命名（如 `01_xxx.jpg`）。
        - **图内纯无字**：严禁任何汉字、题字、落款、红印章、拼音、数字、水印或边框。
        - **16:9 横屏 JPG**：推荐 `1536×864`（宽高比 `1.45~2.10`），单张控制 `<= 1.5 MB`（建议 `150 KB ~ 450 KB`）。
        - **对齐 `translation` 意象**：不得望文生义。
     3. 按两步法 SOP 执行：先写内部《诗意分镜表》锁定全局画风（中国传统淡彩水墨儿童绘本、温润宣纸质感）与角色/环境锚点；先生成第 `01` 帧定基调，生成第 `02..NN` 帧时传入第 `01` 帧（及必要时前一帧）作为参考图（Reference Image Chain），确保相邻镜头在景别、机位、朝向或光影上明显区分。
     4. 输出目录固定为 `/Users/yupengjun/PoetryMemorization/illustrations-no-text/<presetCode>/`。
     5. 逐张检查无字与无边框合规（发现违规立即重绘），并运行本地 `--dry-run` 预检。
3. 提交 `delegate_task` 后按其 `next` 指示结束当前回合等待唤醒，不要轮询 `task_status`。

### 4. 本地验收与输出展示
子 Agent 完成后：
1. 在 `/Users/yupengjun/PoetryMemorization/server/api` 下使用 Node >= 18（例如 `/Users/yupengjun/.nvm/versions/node/v22.22.2/bin/node`）对每首诗执行本地预检：
   ```bash
   node scripts/upload-illustrations.mjs \
     --dir /Users/yupengjun/PoetryMemorization/illustrations-no-text \
     --poem <presetCode> \
     --dry-run
   ```
2. 读取生成的图片目检确认无汉字、无印章、无边框且画风连贯。
3. 在最终回复中：
   - 按规范使用子线程 `link` 提及委托任务；
   - 给出 `--dry-run` 校验结果与全部图片绝对路径及文件大小；
   - 使用 Markdown 图片语法 `![描述](/绝对路径/xxx.jpg)` 直接把图片展示给用户。
4. **默认不自动上传服务端**；仅当用户明确要求上传时，再读取 `server/api/.env` 中的 `ILLUSTRATION_ADMIN_TOKEN` 执行上传。
