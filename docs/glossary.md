# 术语表（Glossary）

> **作用**：项目的领域词以本文为准。UI 文案（按钮、空态、状态标签、提示）、文档（`docs/`、`specs/`、README）和提交信息统一使用「唯一合法表达」。
> **背景**：项目出现过一次文档漂移——`spec.md` 一直用「节点」，界面文案与 `docs/development-plan.md` 一度写成「卡片」，导致规格与实现术语不一致。
> **自动检查**：`scripts/check-terms.ps1`（CI 的 Terminology check 步骤）扫描 `frontend/src/**/*.{vue,ts}`，命中禁用词即失败。

---

## 1. 领域词

| 领域词 | 定义 | 代码对应物 | 允许同义词 |
|---|---|---|---|
| **项目 Project** | 用户创建的工作单元，包含一块画布和若干生成任务；对外只暴露 26 位 ULID（`public_id`），不暴露数据库自增 ID。 | `project` 表、`Project.java`、`ProjectService` / `ProjectController`（`/api/projects`） | 无 |
| **画布 Canvas** | 项目内一块二维平面，承载节点及其坐标和当前视口；画布状态 = 节点集合 + 视口。 | `CanvasService` / `CanvasController`（`/api/projects/{id}/canvas`）、`CanvasService.CanvasView`、`canvas_node` 表 + `project.viewport_json` | 无 |
| **节点 Node** | 画布上的一个生成单元（图片 / 视频 / 文本）。一个节点可以有多条历史任务，但同一时刻只允许一条活跃任务。 | `CanvasNode.java`、`canvas_node` 表（`node_id` / `node_type`）、`CanvasService`；节点 ID 规则 `img-node-N` / `vid-node-N`；前端 `StudioView.vue` 的 `nodes` 与 `.node-card` 区块 | 无 |
| **任务 Task** | 一次生成请求的执行记录：提交 → 轮询 → 终态；`task_id` 同时是幂等键。文本流请求不落 `generation_task`，而是落 `text_request`。 | `GenerationTask.java`、`generation_task` 表、`TaskController` / `TaskService` / `TaskPoller`、`TaskView`（对外 DTO）；文本：`TextRequest.java`、`text_request` 表；前端 `TasksView.vue`、`TextView.vue` | 无 |
| **产物 Asset** | 生成结果或上传文件落盘后的实体，按项目内相对路径存放，可下载、可预览。 | `asset` 表（见 `specs/001-ai-creation-studio/data-model.md` 第 7 节，随 P3 迁移落地）；当前实现把生成结果写在 `generation_task.result_path`，经 `FileController` 下载；前端 `fileUrl()` | 无 |
| **视口 Viewport** | 画布的平移与缩放状态（`x` / `y` / `zoom`）；缩放限制在 0.2–3.0。 | `CanvasService.Viewport`（record）、`project.viewport_json`、`PUT /api/projects/{id}/canvas/viewport`；前端 `StudioView.vue` 的平移 / 缩放逻辑 | 无 |

> 「允许同义词」保持为空是刻意的：多一个叫法就多一条漂移路径。

---

## 2. 禁用词

| 禁用词 | 应写作 | 说明 |
|---|---|---|
| **卡片** | **节点** | 历史界面用语（`docs/development-plan.md` 曾写「卡片化」，`tasks.md` 曾写「节点卡片」），不得再出现在文案和文档中 |
| **画布卡片** | **节点** | 「卡片」的衍生写法 |
| **图片卡片** | **图片节点** | 「卡片」的衍生写法 |
| **视频卡片** | **视频节点** | 「卡片」的衍生写法 |
| **任务卡片** | **任务** / **任务列表项** | 「卡片」的衍生写法；指呈现形式时写「任务列表项」 |
| **节点卡片** | **节点** / **节点列表项** | 「卡片」的衍生写法；指呈现形式时写「节点列表项」 |

需要描述呈现形式时，用「节点列表项」「任务列表项」，不要退回「卡片」。

---

## 3. 使用规则

1. **UI 文案、文档、提交信息**统一用第 1 节的领域词；提交信息里的范围词也用领域词（如 `fix(studio): 节点拖拽后落库`）。
2. **代码标识符不改名**：类名、表名、字段名、CSS 类、常量沿用既有英文命名（`CanvasNode`、`node-card`、`CARD_W` 等）。本次治理只约束中文文案与文档措辞。
3. **上游专名照抄**：上游 API 自带的名称（如 `workspace.json`、`remote-imageGenerationNode`）属于协议层专名，按原样引用，不算同义词。
4. **「素材」只指输入**：「素材」专指上传的参考图 / 首帧；生成出来的文件一律叫「产物」。
5. **豁免**：确需在注释或文案里讨论「卡片」这个词本身时，在该行或上一行加 `term-ok` 注释（`<!-- term-ok -->` 或 `// term-ok`），检查脚本会跳过。

---

## 4. 历史命名登记

组件文件名属于历史命名。**如保留需在此登记**；未登记的「卡片」类命名不得新增。

| 名称 | 位置 | 类型 | 状态 |
|---|---|---|---|
| `NodeCard.vue` | 原 `tasks.md` T036 计划组件 | 组件文件名 | **未落地**：`frontend/src` 中不存在，已从任务清单移除，不再创建 |
| `TaskCard.vue` | 原 `tasks.md` T052 / T059 计划组件 | 组件文件名 | **未落地**：`frontend/src` 中不存在，已从任务清单移除，不再创建 |
| `.node-card` | `frontend/src/views/StudioView.vue` | CSS 类名 | 保留（代码标识符，不是文案） |
| `CARD_W` / `CARD_H` | `frontend/src/views/StudioView.vue` | 常量名 | 保留（代码标识符，不是文案） |
| `TaskView` | `backend/.../generation/TaskView.java` | 对外 DTO 类名 | 保留（代码标识符，不是文案） |
