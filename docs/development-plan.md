# 开发计划：补全剩余功能

**基线**：`f5de4f4` + 棘轮（19 测试 / 54.7% 行覆盖）
**约束**：上游内网不可达（G-00），除 P4 外全部以 mock 验收

---

## 现状

| 能力 | 状态 |
|---|---|
| 多用户 / 角色 / 数据隔离 | ✅ |
| 项目 / 画布节点 | ✅ |
| 图片 / 视频生成 + 轮询 + 取消 | ✅ |
| 配额 / 记账 / 管理端 | ✅ |
| 测试 + 棘轮 + CI | ✅ |
| **文本流式（SSE）** | ✅（P1） |
| **文件上传 / 产物下载 / 预览** | ✅（P2-4、P2-5） |
| **任务详情 / 失败重试引导** | 🚧 部分（P5） |
| **Flyway + MySQL** | ✅ 已准备（V1__init.sql + mysql profile + compose），容器需手动启动 |
| **真实上游联调** | ⛔ 阻塞 |
| **调用留痕（api_call_log）** | 🚧 进行中（另一分支在写） |

**阶段状态**

| 阶段 | 范围 | 状态 |
|---|---|---|
| P1 | 文本流式（SSE） | ✅ 完成 |
| P2 | 文件与产物（P2-1..P2-5） | ✅ 完成 |
| P3 | 数据层（Flyway + MySQL） | ✅ 迁移已落地并通过 H2 校验，容器待你启动 |
| P4 | 真实上游联调 | ⛔ 阻塞（等网络打通） |
| P5 | 可观测与体验 | 🚧 进行中（`api_call_log` 由另一分支实现，其余待做） |

---

## P1 文本流式（✅ 完成）

**目标**：输入提示词 → 增量渲染 → 正确处理 `reset` → 定稿。

| 任务 | 内容 |
|---|---|
| P1-1 | `UpstreamPort.textStream` 抽象 + mock 实现（含 `[reset]` 触发词） |
| P1-2 | `text_request` 表与生命周期（STREAMING/DONE/ERROR/ABORTED） |
| P1-3 | `SseRelay`：上游行流 → `SseEmitter`，客户端断开即取消 |
| P1-4 | `POST /api/projects/{id}/text/stream` |
| P1-5 | 前端 `sse.ts`（fetch + ReadableStream）+ 文本视图 |
| P1-6 | 测试：mock 流序列断言（text/reset/text/done） |

**验收**
- 逐字出现，约 1.5 秒完成
- 含 `[reset]` 时，已渲染内容被清空后继续
- 断线 → 标记"可能不完整"，可重新生成（新 requestId）

---

## P2 文件与产物（✅ 完成）

| 任务 | 内容 | 状态 |
|---|---|---|
| P2-1 | 节点视图：节点显示状态、产物路径，按节点聚合历史 | ✅ 完成 |
| P2-2 | 状态文案中文化 + 模型显示名 + 中断可核对 | ✅ 完成 |
| P2-3 | 估价前置：获取估价 → 确认生成 | ✅ 完成 |
| P2-4 | 参考图上传与槽位（1/4） | ✅ 完成 |
| P2-5 | 产物真实预览（mock 生成真实 PNG/JPEG 占位图 + 下载接口） | ✅ 完成 |

**验收（已通过）**
- 节点显示 `已完成/生成中/需平台核对` 等中文状态
- 点击「历史」看到该节点的所有任务与花费
- 模型显示为 `Seedream 5.0 Flash` 而非原始 ID
- 未估价时「确认生成」不可点，估价后出现金额与确认按钮

---

## P3 数据层（⏳ 待做，独立可并行）

| 任务 | 内容 |
|---|---|
| P3-1 | `V1__init.sql`（10 张表 + 索引） |
| P3-2 | Flyway 启用，`ddl-auto=validate` |
| P3-3 | `application-mysql.yml` + `docker/docker-compose.yml`（`yc-mysql` 3313） |
| P3-4 | 迁移验证：空库启动 → 表结构比对 |

**验收**：`--spring.profiles.active=mysql` 启动成功，表由 Flyway 创建。
**注意**：容器启动由用户手动执行。

---

## P4 真实上游联调（⛔ 阻塞）

| 任务 | 内容 |
|---|---|
| P4-1 | 网络打通（VPN / 内网） |
| P4-2 | `yc.upstream.mode=http`，跑 quickstart 的 K-01~K-10 |
| P4-3 | 校准 DTO（login/projects/status/list） |
| P4-4 | 校准错误映射与限流 |

**验收**：真实生成一张图 + 一段文本，产物路径可下载。

---

## P5 可观测与体验（🚧 进行中）

| 任务 | 内容 | 状态 |
|---|---|---|
| P5-1 | `api_call_log` 落库（traceId/端点/耗时/状态） | 🚧 另一分支实现中 |
| P5-2 | 任务详情抽屉：时间线、参数快照、失败原因 | ⏳ 待做 |
| P5-3 | 失败任务"按原参数再提交"（新 taskId，不违反幂等） | ⏳ 待做 |
| P5-4 | 空态/加载态/错误态统一 | ⏳ 待做 |

---

## 执行顺序

```
P1（文本流） ──► P2（文件与产物） ──► P5（体验）
        └────────► P3（Flyway/MySQL，可并行）
                              P4（等网络）
```

**棘轮规则**：每完成一个 Phase，测试数与覆盖率不得下降；新增代码必须带测试。

---

## P3 落地说明

迁移脚本：`backend/src/main/resources/db/migration/V1__init.sql`（7 张表 + 索引）。
默认 H2 仍走 `ddl-auto=update`；启用 `--spring.profiles.active=mysql` 后由 Flyway 接管。

```powershell
cd docker
copy .env.example .env    # 改密码
docker compose up -d yc-mysql

cd ..\backend
$env:YC_MYSQL_PASSWORD="<.env 里的密码>"
mvn spring-boot:run -Dspring-boot.run.profiles=mysql
```

容器：`yc-mysql`（3313→3306）、卷 `yc-mysql-data`、网络 `yc_default`——按本机 Docker 登记规范命名。
`FlywayMigrationTest` 会在 H2 的 MySQL 兼容模式下执行同一份迁移并让 JPA 直接读写，
所以 SQL 与实体的一致性在本地就能验证；真实 MySQL 首次启动仍需人工确认一次。
