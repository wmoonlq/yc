# Implementation Plan: 影创 AI 创作工作台

**Branch**: `001-ai-creation-studio` | **Date**: 2026-12-13 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `specs/001-ai-creation-studio/spec.md`

## Summary

构建一个前后端分离的多用户工作台：**Vue 3 单页应用** + **Spring Boot 3 服务端**。
服务端承担四件事——① 代替浏览器与上游通信（凭据托管、Cookie 会话、Origin 合规）；② 把上游"异步任务 + 节点占用 + 毫积分计价"的复杂度收敛成本地状态机；③ 在提交前完成全部参数与成本校验，避免"提交后才被上游拒绝"造成无效扣费；④ 在"上游单钱包"的前提下，通过本地记账与配额准入实现**逻辑多租户**。

前端只与本地后端通信，提供项目/节点、流式文本、图片/视频生成、任务中心、积分看板五个视图。

## Technical Context

**Language/Version**: Java 17（后端）、TypeScript 5.x（前端）

**Primary Dependencies**:
- 后端：Spring Boot 3.3.x（Web MVC、Validation、Actuator）、Spring Data JPA、Flyway、MySQL Connector/J、JDK `java.net.http.HttpClient`、Micrometer
- 前端：Vue 3.4、Vite 5、Pinia、Vue Router 4、Element Plus、TypeScript

**Storage**: MySQL 8（业务表 + 任务状态），上游项目空间（产物文件，不落本地盘）

**Testing**: JUnit 5 + Mockito + MockMvc + WireMock（模拟上游）；前端 Vitest（可选）

**Target Platform**: Linux 容器（Docker Compose），开发机 Windows

**Project Type**: Web application（backend + frontend）

**Performance Goals**:
- 非生成类接口 p95 < 300ms（不含上游往返）
- SSE 首字节延迟 ≈ 上游首 token 延迟 + < 200ms
- 任务轮询：单实例支持 50 个并发任务，单次批量查询 ≤ 100 个任务

**Constraints**:
- **多用户 + 共享上游额度**：数据逻辑隔离，资金无法隔离（上游单账号单钱包）
- 上游不可用时必须优雅降级，不能阻塞页面渲染
- 凭据只从环境变量注入，日志脱敏
- 时间统一 UTC 存储、本地时区展示

**Scale/Scope**: 1 个上游账号、≤ 20 个工作台用户；≤ 200 个项目；≤ 20000 条任务记录；≤ 5 个前端视图 + 2 个管理页

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则 | 设计如何满足 | 结论 |
|---|---|---|
| I. 凭据不出后端 | 上游账号密码仅从环境变量读取；Cookie 保存在服务端内存；前端接口只返回业务字段 | ✅ |
| II. 幂等与不重复计费 | `taskId` 由后端生成并先落库再提交；`submit_state` 区分"未发出/已发出"；`interrupted` 仅查询 | ✅ |
| III. 能力来自模型目录 | 启动时拉取 `creator-models` 并缓存（TTL 10 分钟），参数校验全部基于缓存的能力集合 | ✅ |
| IV. 成本可见 | 提交前调用 `op=price`，超过阈值要求 `confirmed=true` | ✅ |
| V. 全链路可追溯 | 每个请求带 `traceId`（MDC），任务表存 `trace_id` 与上游 `taskId` | ✅ |
| VI. 规格先行 | 本计划每条决策均可回溯到 `FR-xxx` | ✅ |

无违反项，`Complexity Tracking` 留空。

> 多用户共享额度不违反既有原则，但它带来一个必须在文档与界面中显式声明的事实：**逻辑隔离 ≠ 资金隔离**（见 8.1 / FR-090）。

## Project Structure

### Documentation (this feature)

```text
specs/001-ai-creation-studio/
├── spec.md                    # 需求
├── plan.md                    # 本文件
├── clarify-open-questions.md  # 上游缺口清单
├── research.md                # Phase 0：关键技术决策
├── data-model.md              # Phase 1：数据模型
├── quickstart.md              # Phase 1：本地运行与联调
├── contracts/
│   └── backend-api.md         # Phase 1：本服务对外契约
└── tasks.md                   # Phase 2
```

### Source Code (repository root)

```text
backend/
├── pom.xml
└── src/
    ├── main/
    │   ├── java/com/yc/studio/
    │   │   ├── YcStudioApplication.java
    │   │   ├── common/            # ApiError, GlobalExceptionHandler, TraceFilter, JsonUtil, OwnershipGuard
    │   │   ├── config/            # UpstreamProperties, AsyncConfig, WebConfig, SchedulingConfig, QuotaProperties
    │   │   ├── auth/              # AuthController, UserService, PasswordHasher, SessionCookieService
    │   │   ├── upstream/          # UpstreamClient, SessionManager, ErrorMapper, SseRelay
    │   │   ├── catalog/           # ModelCatalogService（缓存 + 能力查询）
    │   │   ├── project/           # ProjectService, ProjectController, CanvasService, FileService
    │   │   ├── text/              # TextStreamService, TextController
    │   │   ├── generation/        # GenerateService, ParamValidator, PriceService, GenerateController
    │   │   ├── task/              # TaskEntity/Repo, TaskPoller, TaskRecovery, TaskController
    │   │   ├── billing/           # UsageRecorder, UsageDailyRepo, QuotaGuard, AdminUsageController
    │   │   └── points/            # PointsService, PointsController
    │   └── resources/
    │       ├── application.yml
    │       └── db/migration/V1__init.sql
    └── test/java/com/yc/studio/
        ├── upstream/              # WireMock：登录、错误映射、SSE
        ├── generation/            # 参数校验、幂等键
        └── task/                  # 轮询与恢复
frontend/
├── package.json
├── vite.config.ts
└── src/
    ├── api/                       # http.ts, sse.ts, project.ts, generation.ts, task.ts, points.ts, admin.ts
    ├── stores/                    # session.ts, project.ts, task.ts, points.ts
    ├── views/                     # LoginView, RegisterView, StudioView, TaskCenterView, PointsView, AdminUsageView, AdminUsersView
    ├── components/                # NodeCard, ParamPanel, CostConfirmDialog, StreamTextPanel, TaskTable, QuotaBar
    └── router/
docker/
├── docker-compose.yml             # yc-mysql + yc-api + yc-web
├── .env.example
└── mysql/init/01-schema.sql       # 仅创建库与账号（表由 Flyway 建）
docs/
└── api-analysis.md
```

**Structure Decision**: 采用 Web application 布局（`backend/` + `frontend/`）。理由：前后端技术栈与构建产物完全不同，且后端承担独立的编排职责（轮询、幂等、恢复），不是纯 BFF 转发。

## 关键设计

### 1. 上游会话（SessionManager）

- 内存持有 `jh_user_session`，`ReentrantLock` 保证只登录一次；
- 命中 401/403 且判定为会话失效时，**重新登录一次并重放本次请求**（仅限幂等请求：GET、`op=status`、`op=price`）；
- 重放过一次仍失败则抛出 `AUTH_EXPIRED`，前端提示重新登录工作台；
- 登录失败率连续 3 次触发熔断 30 秒，期间所有上游调用直接快速失败（避免把上游打挂）。

### 2. 流式透传（SseRelay）

- 用 JDK `HttpClient.sendAsync(..., BodyHandlers.ofLines())` 读取上游 SSE；
- 通过 Spring MVC `SseEmitter` 推给浏览器，逐行解析 `data:` 后**重新编码**（不直接透传字节，便于注入 traceId 与错误归一）；
- 事件契约：`{type: "text"|"reset"|"done"|"error", ...}`；
- 客户端断开（`onCompletion/onTimeout`）时取消上游订阅，避免"用户走了还在烧 token"；
- 超时：单次流最长 10 分钟，`spring.mvc.async.request-timeout` 同步设置；
- 部署层要求：反向代理必须 `proxy_buffering off`。

### 3. 任务编排（TaskPoller）

状态机（本地）：

```
CREATED ──submit──► SUBMITTING ──ok──► RUNNING ──poll──► SUCCEEDED
                        │                 │  │  └──────► FAILED
                        │                 │  └─────────► CANCELLED
                        └─net error──► SUBMIT_UNKNOWN    └─► INTERRUPTED（只查不重提）
```

- `submitting` 先落库再发请求：网络异常后靠轮询确认是否已提交，**不靠重发**；
- 轮询由 `@Scheduled(fixedDelay=1000)` 驱动，从表中取 `next_poll_at <= now` 的行，按项目分组批量 `op=status`（≤100/批）；
- 自适应间隔：图片 2–3s、视频 3–5s，连续 3 次失败后指数退避（上限 60s）；
- 恢复：启动时把所有 `RUNNING` 任务的 `next_poll_at` 置为 now，1 秒内恢复轮询（对应 FR-051）。

### 4. 节点占用（无数据库部分索引的替代方案）

- `canvas_node` 表存节点；`generation_task` 表加列 `active_node_key`（活跃时 = `nodeId`，结束时置 NULL），对该列建**唯一索引**；
- 插入活跃任务时若触发唯一冲突 → 转成业务错误 `NODE_BUSY`，前端提示"该节点正在生成"；
- 这样在数据库层就保证了"同一节点只有一个活跃任务"（对应 C-10），不依赖应用层检查。

### 5. 参数校验（ParamValidator）

校验顺序固定，**全部在本地完成**：

1. 模型存在性与能力匹配（类型/模式）→ 查 `ModelCatalogService`；
2. 尺寸/比例 ∈ 模型能力；
3. 视频分辨率 ∈ `supportedResolutions`；
4. 时长 ∈ `{4,5,8,10,12,15}`，否则返回"将被向上取整到 X 秒"的**确认型错误**（前端二次确认后带 `confirmedDuration=true` 重提）；
5. 素材数量/单段时长上限；
6. 提示词字节数 ≤ 128,000；
7. 候选余额 ≥ 预估预占。

任一步失败：**不发上游请求**，返回带字段定位的错误。

### 6. 错误模型

```json
{
  "code": "NODE_BUSY",
  "category": "UPSTREAM_BUSINESS | VALIDATION | AUTH | QUOTA | NETWORK | INTERNAL",
  "message": "该节点正在生成中，请等待或换一个节点",
  "field": "nodeId",
  "traceId": "0f3c...",
  "detail": { "upstreamCode": 409, "upstreamMessage": "node_active" }
}
```

映射规则：`409 node_active → NODE_BUSY`；`401/403 → AUTH`；`网络异常 → NETWORK(可重试)`；画布接口非 200 → `UPSTREAM_BUSINESS`。

### 7. 部署拓扑

```
yc-web (nginx: static + /api proxy, proxy_buffering off)
   └── yc-api (Spring Boot, 8081)
          └── yc-mysql (MySQL 8, 3313:3306)
```

端口避让说明：本机已占用 3306/3307/3308/3309/3311/3312，故本项目 MySQL 用 **3313**；前端 5174（Vite 默认 5173 可能被占用时自动顺延）。

### 8. 多用户与配额分摊（软隔离）

**前提**：上游只有 `interview_demo` 一个账号、一个钱包，**资金不可切分**。因此本系统的隔离是"准入隔离 + 数据隔离"，不是"资金隔离"，这一点必须写在 README 与积分页说明里（FR-090）。

#### 8.1 归属：让越权在编译期就不可能

- 所有业务表带 `owner_id`；Repository **不提供** `findByPublicId`，只提供 `findByPublicIdAndOwnerId`；
- 管理员查询走独立方法 `findByPublicIdForAdmin`，调用点显式传入角色；
- 统一由 `OwnershipGuard` 做最后一道校验，越权统一返回 404（FR-083），不区分"无权"与"不存在"。

#### 8.2 记账：上游账单拆不开，只能本地记

```
任务终态（succeeded / failed / cancelled）
   └─► UsageRecorder.record(userId, taskId, costMp, occurredAt)
         ├─ generation_task.cost_mp       （单笔明细）
         └─ usage_daily(user_id, day)     （原子 UPSERT 累加）
```

- 明细以任务为单位，聚合以"用户 + 天"为单位；
- 对账口径：`SUM(usage_daily.spent_mp)` 应等于 `上游 spent` 的增量（允许在途任务造成的时间差，SC-013）；
- **不落本地 ledger 的完整流水**，明细与用量仍透传上游，避免两套账。

#### 8.3 配额：三层闸门，从紧到松

| 层 | 判断 | 失败语义 |
|---|---|---|
| 1. 用户配额 | `usage_daily` 汇总 + 本次预估价 ≤ 用户日/月上限 | `USER_QUOTA_EXCEEDED`，只影响本人（SC-012） |
| 2. 平台余额 | 上游 `available` − 在途预占 ≥ 全局安全阈值 | `PLATFORM_LOW_BALANCE`，影响所有人 |
| 3. 并发 | 全局信号量 + 每用户信号量 | `TOO_MANY_INFLIGHT`，排队或拒绝 |

> 设计要点：**第 1 层用本地记账，第 2 层用上游余额**。本地记账快、可按人拆；上游余额准、但慢且是全局的。两层各司其职，不混用。

#### 8.4 认证与会话

- 工作台会话 `yc_session`（HttpOnly + SameSite=Lax），绑定 `user_id` 与角色；
- 密码 BCrypt；停用用户时把 `status=DISABLED` 并让该用户会话在下次校验时失效（FR-089）；
- **上游会话与用户会话解耦**：所有用户共享同一个 `UpstreamSession`，登录上游只发生一次。这是"共享额度"的必然结果，也简化了会话管理。

#### 8.5 管理视角

- `/admin/users`：列表、配额调整、停用；
- `/admin/usage`：按用户/时间聚合，展示占比（用于回答"谁在烧钱"）；
- 管理员自身也是普通用户，只是多了查看与配置权限，不做数据代操作（v1 不支持"以他人身份提交"）。

## Phase 0 / Phase 1 产物

- `research.md`：SSE 实现选型、DB 选型、唯一索引方案、幂等键设计等 7 项决策
- `data-model.md`：10 张表与字段
- `contracts/backend-api.md`：本服务对外 16 个接口
- `quickstart.md`：从 0 到"生成第一张图"的操作步骤

## Complexity Tracking

无 Constitution 违反项，本节留空。
