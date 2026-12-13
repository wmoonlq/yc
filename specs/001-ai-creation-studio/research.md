# Phase 0 Research: 关键技术决策

**Feature**: 001-ai-creation-studio | **Date**: 2026-12-13

> 每条决策给出「问题 → 选项 → 选择 → 理由」，实现时不再重新论证。

## D1. SSE 透传用哪种技术栈？

| 选项 | 评价 |
|---|---|
| 全站 WebFlux + Reactor | 流式天然契合，但与 JPA/阻塞式事务混用成本高，团队栈不匹配 |
| MVC + `SseEmitter` + `RestTemplate` | 阻塞式读流会占线程，长流下线程池易耗尽 |
| **MVC + `HttpClient.sendAsync` + `BodyHandlers.ofLines` + `SseEmitter`** | **选中**：非阻塞读取、代码量小、与现有 MVC 架构共存 |

**决策**：MVC + JDK HttpClient 异步行流 + `SseEmitter`。为流式单独配置 `sseExecutor`（core 4 / max 16 / queue 32），并设置 10 分钟超时。客户端断开时通过 `AtomicBoolean` 取消发布并 `cancel(true)`。

**对应需求**：FR-020、FR-021、FR-025。

## D2. 前端如何消费 SSE（POST + 自定义头）

| 选项 | 评价 |
|---|---|
| `EventSource` | 只支持 GET，无法带自定义头/JSON body |
| **`fetch` + `ReadableStream` + 手写行解析** | **选中**：支持 POST、可带 traceId、可中断（AbortController） |
| 第三方库（如 `@microsoft/fetch-event-source`） | 可用，但多一个依赖且行为需额外校验 |

**决策**：`src/api/sse.ts` 封装 `fetch` 流解析，按 `\n\n` 切事件块，逐行取 `data:`。`reset` 事件清空当前 buffer 后重拼。

**对应需求**：FR-021、FR-022。

## D3. 任务状态存哪里？

| 选项 | 评价 |
|---|---|
| 内存 Map | 重启即失，无法满足 FR-051 |
| **MySQL（Flyway 管理）** | **选中**：可查询、可恢复、与其余业务表同源 |
| Redis | v1 单实例无必要，增加部署复杂度 |

**决策**：MySQL 8，表结构由 Flyway 迁移。轮询调度用数据库作为"分布式队列"（`next_poll_at` 索引），单实例下无并发争抢问题。

## D4. 如何保证"同一节点只有一个活跃任务"？

MySQL 不支持部分索引（`WHERE state IN (...)`）。

| 选项 | 评价 |
|---|---|
| 应用层 `synchronized` / 分布式锁 | 跨实例失效，且重启后状态不明 |
| 查询后再插入 | 存在竞态 |
| **可空唯一列 `active_node_key`** | **选中**：数据库层强约束，天然防并发 |

**决策**：活跃任务写入 `active_node_key = node_id`，任务终结时置 NULL；对该列建唯一索引。冲突时捕获 `DuplicateKeyException` 转 `NODE_BUSY`。

**对应需求**：FR-016、C-10。

## D5. 幂等键怎么生成，重试怎么保证不重复扣费？

- `taskId` **由后端生成**（`ULID`，天然可按时间排序），在**发请求前**落库（`submit_state = SUBMITTING`）；
- 网络异常 → `submit_state = SUBMIT_UNKNOWN`，进入"确认流程"：先用 `op=status` 查该 taskId 是否存在，再决定标记成功或失败；
- 文本请求 `requestId` 同理，但文本不落任务表，用 `text_request` 表记录状态；
- 本地同时以 `(taskId, bodyHash)` 做二次去重，防止前端重复点击换新 taskId（前端在请求未结束时禁用按钮，后端仍兜底）。

**对应需求**：FR-035、FR-023、C-12/C-13。

## D6. 金额与积分用什么类型？

上游返回**毫积分字符串**（`"320000"` = 320 积分）。

**决策**：全链路 `long`（毫积分），JSON 传输时用字符串（避免 JS 精度问题），展示时 `value / 1000`，保留 3 位小数。禁止 `double`。

**对应需求**：FR-060、C-04。

## D7. 上游不可达时前端如何降级？

**决策**：
- 后端 `GET /api/system/status` 返回 `{upstream: "UP|DOWN|DEGRADED", checkedAt}`，前端每 30s 轮询；
- `DOWN` 时：项目/任务列表走本地库（只读可用），生成相关按钮禁用并显示原因；
- 启动时做一次探测，失败不阻止应用启动（否则开发期完全无法启动）。

**对应需求**：FR-005、FR-071、SC-006。

## D8. 测试策略

| 层次 | 工具 | 覆盖重点 |
|---|---|---|
| 上游契约 | WireMock | 登录、`creator-models`、`op=generate`、`op=status`、SSE 四种事件、两套错误格式 |
| 参数校验 | JUnit 参数化 | 时长非法值向上取整确认、尺寸越界、素材超限、提示词超长 |
| 幂等 | JUnit + 内存 DB | 同 taskId 重复提交只发一次上游 |
| 轮询恢复 | `@SpringBootTest` | 重启后 RUNNING 任务在 1s 内被重新调度 |
| 前端 | Vitest（可选） | SSE 行解析与 `reset` 清空逻辑 |

**为什么不用契约测试生成代码**：上游文档字段不完整（`G-01`），过早生成会返工；先用 WireMock 固化"我们期望的样子"。

## 待验证（依赖真实上游）

- `G-01`/`G-03` 的真实响应结构；
- `G-04` 会话 TTL；
- `G-09` `reset` 是否携带序号；
- `G-13` `held` 生效时机。

这些在 `quickstart.md` 的"联调清单"里逐条核对。
