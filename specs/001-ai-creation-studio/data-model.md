# Phase 1 Data Model

**Feature**: 001-ai-creation-studio | **Storage**: MySQL 8 | **Migration**: Flyway `V1__init.sql`

> 约定：主键统一 `BIGINT AUTO_INCREMENT`（对外暴露用业务 ID）；金额一律 `BIGINT`（毫积分）；时间 `DATETIME(3)` 存 UTC；JSON 字段用 `JSON` 类型。

## 1. `app_user` — 工作台用户

| 列 | 类型 | 说明 |
|---|---|---|
| id | BIGINT PK | |
| username | VARCHAR(64) UNIQUE | 登录名 |
| password_hash | VARCHAR(100) | BCrypt |
| display_name | VARCHAR(64) | 展示名 |
| role | VARCHAR(16) | `ADMIN` / `USER` |
| daily_quota_mp | BIGINT | 日配额（毫积分），NULL = 不限 |
| monthly_quota_mp | BIGINT | 月配额（毫积分），NULL = 不限 |
| status | VARCHAR(16) | `ACTIVE` / `DISABLED` |
| created_at / updated_at | DATETIME(3) | |

> 首个管理员由 `V1__init.sql` 播种（用户名/密码来自环境变量，首次启动写入）。**上游会话不按用户拆分**：所有用户共享同一个上游会话（8.4）。

## 2. `upstream_session` — 上游会话

| 列 | 类型 | 说明 |
|---|---|---|
| id | BIGINT PK | |
| cookie_cipher | VARBINARY(1024) | AES-GCM 加密后的 `jh_user_session` |
| status | VARCHAR(16) | `VALID` / `EXPIRED` / `UNKNOWN` |
| created_at | DATETIME(3) | |
| last_ok_at | DATETIME(3) | 最近一次成功调用时间 |
| last_check_at | DATETIME(3) | 最近一次校验时间 |

> 单行表（`id=1`），内存中另有一份热副本。

## 3. `project` — 项目

| 列 | 类型 | 说明 |
|---|---|---|
| id | BIGINT PK | 本地 ID |
| public_id | CHAR(26) UNIQUE | ULID，对外暴露 |
| **owner_id** | BIGINT FK → app_user.id | 归属用户（越权隔离依据） |
| upstream_id | VARCHAR(64) | 上游 `projectId` |
| name | VARCHAR(120) | |
| mode | VARCHAR(16) | 默认 `manual` |
| ratio | VARCHAR(8) | `16:9` 等 |
| resolution | VARCHAR(8) | `720p` 等 |
| style_json | JSON NOT NULL | 默认 `{}`（对应 C-06） |
| status | VARCHAR(16) | `ACTIVE` / `DELETING` / `DELETED` |
| created_at / updated_at | DATETIME(3) | |

索引：`uk_project_upstream (upstream_id)`、`idx_project_status (status)`。

## 4. `canvas_node` — 画布节点

| 列 | 类型 | 说明 |
|---|---|---|
| id | BIGINT PK | |
| project_id | BIGINT FK → project.id | |
| node_id | VARCHAR(64) | 上游 `nodeId`，项目内唯一 |
| node_type | VARCHAR(48) | `remote-imageGenerationNode` / `remote-videoGenerationNode` / `text` |
| position_x / position_y | INT | 画布坐标 |
| data_json | JSON | 节点附加数据 |
| created_at | DATETIME(3) | |

索引：`uk_node_project_node (project_id, node_id)`。

## 5. `generation_task` — 生成任务（核心表）

| 列 | 类型 | 说明 |
|---|---|---|
| id | BIGINT PK | |
| task_id | VARCHAR(40) UNIQUE | **幂等键 / 上游 taskId**（ULID） |
| **owner_id** | BIGINT FK → app_user.id | 归属用户（记账与过滤依据） |
| project_id | BIGINT FK | |
| node_id | VARCHAR(64) | |
| **active_node_key** | VARCHAR(64) NULL | 活跃时 = node_id，终结置 NULL；**UNIQUE**（D4） |
| media_type | VARCHAR(8) | `image` / `video` |
| provider_id | VARCHAR(80) | |
| model_id | VARCHAR(80) | |
| request_json | JSON | 规范化后的请求体（用于 hash 比对） |
| request_hash | CHAR(64) | `sha256(canonicalJson)` |
| state | VARCHAR(20) | 见状态机 |
| submit_state | VARCHAR(20) | `CREATED` / `SUBMITTING` / `SUBMITTED` / `SUBMIT_UNKNOWN` / `SUBMIT_FAILED` |
| upstream_state | VARCHAR(20) | 上游原始 state（`running`/`succeeded`/...） |
| price_estimate_mp | BIGINT | 提交前估价（毫积分） |
| cost_mp | BIGINT | 实际扣费（结算后回填） |
| result_path | VARCHAR(512) | 产物相对路径 |
| error_code | VARCHAR(64) | |
| error_message | VARCHAR(1024) | |
| attempts | INT | 轮询次数 |
| fail_streak | INT | 连续轮询失败次数（用于退避） |
| next_poll_at | DATETIME(3) | 调度时间 |
| last_poll_at | DATETIME(3) | |
| trace_id | CHAR(32) | |
| created_at / submitted_at / finished_at | DATETIME(3) | |

索引：`uk_task_task_id (task_id)`、`uk_task_active_node (active_node_key)`、`idx_task_poll (state, next_poll_at)`、`idx_task_project (project_id, created_at)`。

### 状态枚举

```
state:        CREATED → SUBMITTING → RUNNING → SUCCEEDED
                                        ├→ FAILED
                                        ├→ CANCELLED
                                        └→ INTERRUPTED
              SUBMIT_UNKNOWN（提交结果未知，待确认）
```

- `SUCCEEDED` / `FAILED` / `CANCELLED` 为终态；
- `INTERRUPTED` 为**准终态**：不再自动轮询，只能人工触发查询（FR-040）。

## 6. `text_request` — 文本流请求

| 列 | 类型 | 说明 |
|---|---|---|
| id | BIGINT PK | |
| request_id | VARCHAR(40) UNIQUE | 幂等键 |
| **owner_id** | BIGINT FK → app_user.id | 归属用户 |
| project_id | BIGINT FK | |
| provider_id / model_id | VARCHAR(80) | |
| prompt_bytes | INT | 字节长度校验留痕 |
| status | VARCHAR(16) | `STREAMING` / `DONE` / `ERROR` / `ABORTED` |
| answer_text | MEDIUMTEXT | 最终完整文本 |
| error_message | VARCHAR(512) | |
| trace_id | CHAR(32) | |
| started_at / finished_at | DATETIME(3) | |

## 7. `asset` — 产物/素材

| 列 | 类型 | 说明 |
|---|---|---|
| id | BIGINT PK | |
| **owner_id** | BIGINT FK → app_user.id | 归属用户 |
| project_id | BIGINT FK | |
| relative_path | VARCHAR(512) | 项目内相对路径（C-07） |
| node_id | VARCHAR(64) NULL | 生成产物归属节点 |
| media_type | VARCHAR(8) | `image` / `video` / `audio` / `file` |
| mime_type | VARCHAR(80) | |
| size_bytes | BIGINT | ≤ 100MB（C-08） |
| source_task_id | VARCHAR(40) NULL | 由哪个任务产生 |
| created_at | DATETIME(3) | |

索引：`uk_asset_path (project_id, relative_path)`、`idx_asset_task (source_task_id)`。

## 8. `points_snapshot` — 积分快照（本地对账）

| 列 | 类型 | 说明 |
|---|---|---|
| id | BIGINT PK | |
| balance_mp / available_mp / held_mp / spent_mp | BIGINT | 毫积分（C-04） |
| captured_at | DATETIME(3) | |

> 上游的 `ledger/usage` 是**账号级**的，只能用于"平台总账"；**按用户拆分必须靠本地记账**（见下表）。

## 9. `usage_daily` — 按用户按天的用量（本地记账）

| 列 | 类型 | 说明 |
|---|---|---|
| id | BIGINT PK | |
| user_id | BIGINT FK → app_user.id | |
| day | DATE | UTC 日期 |
| spent_mp | BIGINT | 当日已消耗（毫积分） |
| task_count | INT | 当日任务数 |
| failed_count | INT | 其中失败数 |
| updated_at | DATETIME(3) | |

索引：`uk_usage_day (user_id, day)`、`idx_usage_day (day)`。

> 写入方式：任务进入终态时 `UPSERT ... ON DUPLICATE KEY UPDATE spent_mp = spent_mp + ?`，单条 SQL 原子累加。
> 对账口径：`SUM(usage_daily.spent_mp)` ≈ 上游 `spent` 增量（差额仅来自在途任务，SC-013）。

## 10. `api_call_log` — 上游调用留痕

| 列 | 类型 | 说明 |
|---|---|---|
| id | BIGINT PK | |
| trace_id | CHAR(32) | |
| endpoint | VARCHAR(120) | 如 `canvas-ai:generate` |
| http_status | INT | |
| duration_ms | INT | |
| error_code | VARCHAR(64) NULL | |
| created_at | DATETIME(3) | |

索引：`idx_call_trace (trace_id)`、`idx_call_created (created_at)`。

## 关系图

```
app_user 1──N project
app_user 1──N generation_task
app_user 1──N text_request
app_user 1──N asset
app_user 1──N usage_daily
app_user 1──1 upstream_session(平台级单行，不按用户拆分)

project 1──N canvas_node
project 1──N generation_task ──N:1 canvas_node(node_id)
project 1──N text_request
project 1──N asset
generation_task 1──1 asset(source_task_id)
```

## 数据保留策略

- `api_call_log` 保留 30 天，定时清理；
- `generation_task` 永久保留（对账依据）；
- 删除项目为软删除（`status=DELETED`），产物随上游删除，本地仅留记录。
