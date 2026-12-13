# Tasks: 影创 AI 创作工作台

**Input**: `spec.md`、`plan.md`、`data-model.md`、`contracts/backend-api.md`

**Prerequisites**: plan.md ✅、spec.md ✅、research.md ✅、data-model.md ✅、contracts/ ✅

**Tests**: 计费与幂等相关逻辑按 Constitution 要求必须有测试（见 T033、T045、T065）。

**Organization**: 按用户故事分组，每个故事可独立完成与验收。

## Format

`- [ ] T001 [P] [US1] 描述（文件路径）`

- `[P]` = 可并行（不同文件、无依赖）
- `[USx]` = 归属的用户故事

---

## Phase 1: Setup（项目骨架）

- [ ] T001 创建 `backend/pom.xml`：Spring Boot 3.3.x、Web、Validation、Data JPA、Flyway、MySQL、Actuator、WireMock(test)
- [ ] T002 [P] 创建 `backend/src/main/java/com/yc/studio/YcStudioApplication.java` 与包结构（common/config/upstream/catalog/project/text/generation/task/points）
- [ ] T003 [P] 创建 `backend/src/main/resources/application.yml`（上游配置、SSE 超时、并发阈值、日志格式）
- [ ] T004 [P] 初始化 `frontend/`：Vite + Vue3 + TS + Pinia + Router + Element Plus
- [ ] T005 [P] 创建 `docker/docker-compose.yml`（`yc-mysql` 3313、`yc-api`、`yc-web`）与 `docker/.env.example`
- [ ] T006 [P] 创建 `docker/mysql/init/01-schema.sql`（仅建库与账号）
- [ ] T007 [P] 创建 `.gitignore`（`.env`、`target/`、`node_modules/`、`dist/`）
- [ ] T008 [P] `git init` 并首次提交骨架

---

## Phase 2: Foundational（所有故事的前置）

**⚠️ 必须完成后才能开始任何用户故事**

### 数据层

> **编号说明**：任务编号是稳定标识，**不代表执行顺序**。真正顺序见文末 `Dependencies`（US8 多用户排在 Foundational 之后、其余业务故事之前）。

- [ ] T009 编写 `backend/src/main/resources/db/migration/V1__init.sql`：10 张表 + 索引（含 `active_node_key` 唯一索引、`usage_daily` 唯一键、各表 `owner_id` 索引）
- [ ] T010 [P] 实体类：`ProjectEntity`、`CanvasNodeEntity`、`GenerationTaskEntity`、`TextRequestEntity`、`AssetEntity`、`PointsSnapshotEntity`、`ApiCallLogEntity`（`backend/src/main/java/com/yc/studio/**/entity/`）
- [ ] T011 [P] Repository 接口（Spring Data JPA）

### 上游接入

- [ ] T012 `UpstreamProperties` + `UpstreamClient`：封装 18 个上游端点，统一 `traceId` 透传（`upstream/`）
- [ ] T013 `SessionManager`：登录、Cookie 持有、401 重登一次、连续失败熔断 30s（`upstream/SessionManager.java`）
- [ ] T014 [P] `UpstreamErrorMapper`：`{error}` 与 `{code,data,message}` 双格式归一（`upstream/UpstreamErrorMapper.java`）
- [ ] T015 [P] `ApiError` / `ApiException` / `GlobalExceptionHandler`（`common/`）
- [ ] T016 [P] `TraceFilter`：生成 `traceId` 写入 MDC 与响应头（`common/TraceFilter.java`）

### 目录与基础能力

- [ ] T017 `ModelCatalogService`：拉取 `creator-models`，TTL 10 分钟缓存，提供 `findModel` / `supports`（`catalog/`）
- [ ] T018 [P] `JsonUtil`：规范化 JSON（键排序）用于 `request_hash`
- [ ] T019 [P] `SseRelay`：`HttpClient` 行流 + `SseEmitter` 发布 + 客户端断开取消（`upstream/SseRelay.java`）
- [ ] T020 [P] `GET /api/system/status` 与 `POST/GET /api/auth/*`（`common/SystemController.java`、`common/AuthController.java`）

**Checkpoint**：登录 + 状态接口可用，模型目录可拉取（或 Mock）。

---

## Phase 3: US1 —— 安全接入上游（P1）

**Goal**：浏览器零直连，凭据只在服务端。
**Independent Test**：登录后访问任意页面，浏览器网络面板无上游域名请求。

- [ ] T021 [US1] `workspace` 会话（`yc_session`）签发与校验（`common/SessionCookieService.java`）
- [ ] T022 [US1] 上游重登重放逻辑：仅对幂等请求重放一次（`upstream/SessionManager.java`）
- [ ] T023 [P] [US1] 日志脱敏：Cookie/密码过滤（`common/LogSanitizer.java`）
- [ ] T024 [P] [US1] 熔断状态暴露到 `/api/system/status`（`common/SystemController.java`）
- [ ] T025 [US1] 前端登录页 + 路由守卫（`frontend/src/views/LoginView.vue`、`src/router/index.ts`）
- [ ] T026 [P] [US1] 前端 `http.ts`：统一错误解析、401 跳登录（`frontend/src/api/http.ts`）
- [ ] T027 [P] [US1] 顶部健康横幅（`frontend/src/components/StatusBanner.vue`）
- [ ] T028 [US1] 后端测试：会话失效后重登并重放一次成功（`backend/src/test/java/.../upstream/SessionRetryTest.java`）

**Checkpoint**：US1 独立可演示。

---

## Phase 4: US2 —— 项目与画布节点（P1）

**Goal**：建项目、维护画布、登记节点。
**Independent Test**：建项目 → 加节点 → 刷新仍在 → 上游画布含该节点。

- [ ] T029 [US2] `ProjectService` + `ProjectController`（`project/`）
- [ ] T030 [US2] `CanvasService`：节点增删 + 同步 `workspace.json`（`project/CanvasService.java`）
- [ ] T031 [P] [US2] 节点 ID 生成规则（`img-node-N` / `vid-node-N`，冲突时自增）（`project/NodeIdGenerator.java`）
- [ ] T032 [P] [US2] `FileService`：上传/列表/下载 + 路径校验（`project/FileService.java`）
- [ ] T033 [US2] 单据：路径非法与 >100MB 的拒绝测试（`.../project/FileValidationTest.java`）
- [ ] T034 [US2] 删项目：检测进行中任务并返回 `PROJECT_HAS_ACTIVE_TASKS`（`project/ProjectController.java`）
- [ ] T035 [P] [US2] 前端项目列表 + 新建对话框（`frontend/src/views/StudioView.vue`、`components/ProjectList.vue`）
- [ ] T036 [P] [US2] 前端节点列表项与新增节点（`frontend/src/views/StudioView.vue`）

**Checkpoint**：US1 + US2 可演示"建项目 + 画节点"。

---

## Phase 5: US3 —— 流式文本（P1）

**Goal**：边生成边显示，正确处理 `reset`。
**Independent Test**：输入提示词，文本逐字出现并定稿；模拟 `reset` 时旧内容清空。

- [ ] T037 [US3] `TextStreamService`：调 `op=text`，转发 4 类事件（`text/TextStreamService.java`）
- [ ] T038 [US3] `TextController`：SSE 端点 + `X-Request-Id` 响应头（`text/TextController.java`）
- [ ] T039 [US3] `text_request` 落库与状态更新（`text/TextRequestRepository` 使用）
- [ ] T040 [P] [US3] 前端 `sse.ts`：`fetch` + `ReadableStream` 行解析（`frontend/src/api/sse.ts`）
- [ ] T041 [P] [US3] 前端 `StreamTextPanel.vue`：`reset` 清空逻辑（`components/StreamTextPanel.vue`）
- [ ] T042 [P] [US3] 前端发送防抖 + 进行中禁用（`components/StreamTextPanel.vue`）
- [ ] T043 [US3] 测试：WireMock 回放 `text/reset/text/done` 序列，断言最终文本正确（`.../text/SseSequenceTest.java`）

**Checkpoint**：US3 独立可演示。

---

## Phase 6: US4 —— 图片生成（P1）

**Goal**：提交 → 轮询 → 展示 → 下载。
**Independent Test**：1K 图片生成成功并可下载。

- [ ] T044 [US4] `ParamValidator`：模型能力 + 尺寸/比例校验（`generation/ParamValidator.java`）
- [ ] T045 [US4] 幂等键生成与 `request_hash` 去重（`generation/IdempotencyService.java`）
- [ ] T046 [US4] `GenerateService`：先落库 `SUBMITTING` 再提交上游（`generation/GenerateService.java`）
- [ ] T047 [US4] `PriceService`：调 `op=price` + 阈值判断（`generation/PriceService.java`）
- [ ] T048 [US4] `GenerateController`：`POST /api/projects/{id}/generations`（`generation/`）
- [ ] T049 [US4] `TaskPoller`：按 `next_poll_at` 批量查询并推进状态（`task/TaskPoller.java`）
- [ ] T050 [P] [US4] 产物落 `asset` 表并生成下载地址（`task/AssetService.java`）
- [ ] T051 [P] [US4] 前端生成面板：参数选择 + 预估价 + 确认弹窗（`components/ParamPanel.vue`、`CostConfirmDialog.vue`）
- [ ] T052 [P] [US4] 前端任务列表项：轮询、预览、下载（`frontend/src/views/TasksView.vue`）
- [ ] T053 [US4] 测试：同 taskId 重复提交只发一次上游（`.../generation/IdempotencyTest.java`）

**Checkpoint**：核心链路跑通，US4 独立可演示。

---

## Phase 7: US5 —— 视频生成（P2）

**Goal**：三种模式、时长/分辨率校验、成本确认。
**Independent Test**：480p/4s 生成成功；7s 被拦并提示按 8s 计费。

- [ ] T054 [US5] 扩展 `ParamValidator`：分辨率、时长、模式、素材数量（`generation/ParamValidator.java`）
- [ ] T055 [US5] 时长归一化与确认机制（`DURATION_NOT_ALLOWED` + `confirmedDuration`）
- [ ] T056 [US5] `GenerateService` 支持 `mediaType=video` 与首帧/参考素材（`generation/GenerateService.java`）
- [ ] T057 [P] [US5] 轮询节奏按媒体类型区分（3–5s）（`task/TaskPoller.java`）
- [ ] T058 [P] [US5] 前端视频参数面板（模式切换联动字段）（`components/VideoParamPanel.vue`）
- [ ] T059 [P] [US5] 前端视频预览与下载（`frontend/src/views/TasksView.vue`）
- [ ] T060 [US5] 测试：时长非法值的归一化与提示（`.../generation/DurationNormalizeTest.java`）
- [ ] T061 [US5] 测试：素材超限被拦截（`.../generation/AssetLimitTest.java`）

**Checkpoint**：US4 + US5 覆盖全部生成能力。

---

## Phase 8: US6 —— 任务中心与可靠性（P2）

**Goal**：可见、可取消、可恢复，`interrupted` 不误重提。
**Independent Test**：制造失败/取消/中断三种任务，展示与操作各不相同。

- [ ] T062 [US6] `TaskController`：列表筛选、详情（`task/TaskController.java`）
- [ ] T063 [US6] `TaskRecovery`：启动时重置 `RUNNING` 的 `next_poll_at`（`task/TaskRecovery.java`）
- [ ] T064 [US6] 取消：`op=cancel` 并置 `CANCELLED`（`task/TaskService.java`）
- [ ] T065 [US6] `INTERRUPTED` 处理：禁止重提，仅 `recheck`（`task/TaskService.java`）
- [ ] T066 [US6] 状态迁移留痕写入 `api_call_log`（`task/TaskAuditService.java`）
- [ ] T067 [P] [US6] 前端任务中心页：筛选/分页/详情抽屉（`frontend/src/views/TaskCenterView.vue`）
- [ ] T068 [P] [US6] 前端"结果待核对"显著提示与二次确认（`components/InterruptedNotice.vue`）
- [ ] T069 [US6] 测试：重启后 1s 内恢复轮询（`.../task/RecoveryTest.java`）
- [ ] T070 [US6] 测试：`interrupted` 任务调用提交接口被拒绝（`.../task/InterruptedGuardTest.java`）

**Checkpoint**：可靠性闭环。

---

## Phase 9: US7 —— 积分看板（P3）

- [ ] T071 [US7] `PointsService` + `PointsController`：profile/ledger/usage（`points/`）
- [ ] T072 [US7] 毫积分 ↔ 积分的展示转换（整数运算）（`common/MoneyFormat.java`）
- [ ] T073 [P] [US7] 前端积分页 + 顶部余额条（`frontend/src/views/PointsView.vue`）
- [ ] T074 [US7] 定时快照 `points_snapshot`（每 60s）（`points/PointsSnapshotJob.java`）

**Checkpoint**：成本可见。

---

## Phase 9.5: US8 —— 多用户与配额分摊（P1）

**Goal**：数据按用户隔离、消耗按用户记账、额度软性分摊。
**Independent Test**：两个用户彼此看不到对方项目；A 用尽配额后 B 仍可正常生成；管理员能看到两人占比。

- [ ] T083 [US8] `app_user` 实体 + Repository + BCrypt 密码（`auth/UserService.java`）
- [ ] T084 [US8] 注册/登录/登出 + `yc_session` 绑定用户与角色（`auth/AuthController.java`、`auth/SessionCookieService.java`）
- [ ] T085 [US8] `OwnershipGuard`：所有业务查询强制带 `owner_id`；越权返回 404（`common/OwnershipGuard.java`）
- [ ] T086 [US8] Repository 从第一版定义即带 `owner_id`：`findByPublicIdAndOwnerId`，不提供裸 `findByPublicId`（`project/`、`task/`、`text/`）
- [ ] T087 [US8] 存量表补 `owner_id` 并加索引（`V1__init.sql` 内一次性到位）
- [ ] T088 [US8] `UsageRecorder`：任务终态原子 UPSERT 到 `usage_daily`（`billing/UsageRecorder.java`）
- [ ] T089 [US8] `QuotaGuard`：用户日/月配额 + 平台余额阈值 + 分级并发（`billing/QuotaGuard.java`）
- [ ] T090 [US8] `GET /api/usage/me` 个人用量（`billing/UsageController.java`）
- [ ] T091 [US8] 管理端：用户列表、配额调整、停用；`GET /api/admin/usage` 按用户聚合（`billing/AdminUsageController.java`）
- [ ] T092 [US8] 停用用户时使其会话失效（`auth/SessionCookieService.java`）
- [ ] T093 [P] [US8] 前端注册/登录页 + 角色路由守卫（`frontend/src/views/LoginView.vue`、`RegisterView.vue`、`router/index.ts`）
- [ ] T094 [P] [US8] 前端配额条与个人用量页（`components/QuotaBar.vue`、`views/PointsView.vue`）
- [ ] T095 [P] [US8] 前端管理端两页：用户与用量（`views/AdminUsersView.vue`、`AdminUsageView.vue`）
- [ ] T096 [US8] 测试：A 访问 B 的项目返回 404（`.../auth/OwnershipTest.java`）
- [ ] T097 [US8] 测试：A 配额耗尽不影响 B 提交（`.../billing/QuotaIsolationTest.java`）
- [ ] T098 [US8] 测试：`usage_daily` 累加与上游 `spent` 增量对账（`.../billing/UsageReconcileTest.java`）

**Checkpoint**：多用户闭环，后续所有故事都在"带归属"的前提下开发。

---

## Phase 10: Polish（收尾）

- [ ] T075 [P] 统一错误文案（中文、面向用户），逐条对照 `contracts/backend-api.md` 错误码表
- [ ] T076 [P] 结构化日志 + `traceId` 全链路检索验证
- [ ] T077 [P] `api_call_log` 30 天清理任务
- [ ] T078 前端空态/加载态/错误态统一（三个视图）
- [ ] T079 更新 `quickstart.md` 的联调清单（K-01~K-10 实测结果）
- [ ] T080 补充 `docs/api-analysis.md` 中被实测推翻的假设
- [ ] T081 跑 `/speckit.analyze` 做 spec ↔ plan ↔ tasks 一致性检查
- [ ] T082 端到端演示脚本（`scripts/demo.ps1`）
- [ ] T099 [P] `README.md` 显式声明「逻辑隔离 ≠ 资金隔离」，并说明全局余额耗尽的平台级影响（FR-090）

---

## Dependencies

```
Setup(Phase1)
   └─► Foundational(Phase2)
         └─► US8 多用户与配额   ← 所有表带 owner_id，必须先于业务故事
               └─► US1 安全接入
                     └─► US2 项目与画布
                           ├─► US3 文本  ∥  US4 图片
                           │                  └─► US5 视频
                           └────────────────────┴─► US6 任务中心
                                                     └─► US7 积分
                                                           └─► Polish
```

- **US8 必须最先**：它决定所有表的 `owner_id` 与所有查询的过滤方式，晚做等于全表改造；
- US3 与 US4 可并行（不同模块，仅共享只读的 `SseRelay` 与 `ParamValidator`）；
- US5 依赖 US4 的任务表与轮询器；
- US6 依赖 US4/US5 产生真实状态。

## Parallel Execution 示例

```text
# 骨架阶段（T002-T008 可同时）
T002 包结构 ∥ T004 前端初始化 ∥ T005 compose ∥ T006 init.sql ∥ T007 .gitignore

# US2 前端（同一页面 StudioView.vue，项目列表与节点列表项按区块拆分）
T035 项目列表 ∥ T036 节点列表项

# US6 前端
T067 TaskCenterView.vue ∥ T068 InterruptedNotice.vue ∥ T066 后端留痕（不同文件）
```

## Implementation Strategy

**MVP 优先**：US8（多用户）→ US1 → US2 → US4（图片）即可交付"多用户能各自生成一张图"的最小闭环。
**增量交付**：US3（文本）与 US5（视频）在 MVP 之后并行推进；US6/US7 收尾。
**风险前置**：T012~T014（上游客户端）、T045（幂等）、T085~T089（越权与配额）是最容易返工的地方，先写测试再写实现。
