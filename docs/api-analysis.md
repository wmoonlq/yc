# 影创模型 API —— 解析报告

> 输入：`影创模型 API 说明（精简版）.md`（13 节，约 300 行）
> 输出：能力面 / 领域模型 / 状态机 / 硬约束 / 文档缺口 / 落地建议
> 说明：本文是 **Spec-Driven Development 的输入基线**，后续 `spec.md` 的需求与验收标准应能追溯到本文的 `C-xx` 约束与 `G-xx` 缺口。

---

## 0. 一句话概括

这不是一个"生成接口"，而是一个**多模态内容创作平台的服务端 API**：
`登录(会话 Cookie) → 建项目 → 画布 JSON 注册节点 → 提交生成任务 → 轮询/取消 → 读文件下载`，
所有调用**计积分**（毫积分字符串），且**必须由后端代理**（Origin 同源校验）。

---

## 1. 接入信息

| 项 | 值 |
|---|---|
| Base URL | `https://yc.jh.6-78.com` |
| 账号 | `interview_demo` |
| 密码 | `<已移除，见本地 .env>` |
| 额度 | 1000 万积分（≈ ¥10,000） |
| 鉴权 | `POST /api/account/login` → `Set-Cookie: jh_user_session`，后续请求携带该 Cookie |
| 健康检查 | `GET /api/health` → `{"status":"ok",...}` |

### 可达性实测（2026-12-13）

| 检查 | 结果 |
|---|---|
| DNS | `yc.jh.6-78.com` → `192.168.112.208`（**内网地址**） |
| 本机网段 | `192.168.12.100/24`（WLAN） |
| TCP 80 / 443 | 均连接超时 |
| 本机代理 | IE 代理已关闭（`ProxyEnable=0`），`127.0.0.1:7897` 无监听 |

**结论**：当前机器不在目标内网，接口暂时调不通。要联调，需要 VPN / 内网环境 / 端口映射之一。
→ 该问题记为 `G-00`，是**阻塞项**，不解决则 `implement` 阶段无法验证任何接口。

---

## 2. 接口清单（18 个）

| # | 方法 | 路径 | 用途 | 计费 |
|---|---|---|---|---|
| 1 | GET | `/api/health` | 健康检查 | 否 |
| 2 | POST | `/api/account/login` | 登录，下发 Cookie | 否 |
| 3 | GET | `/api/account/session` | 当前会话 | 否 |
| 4 | POST | `/api/account/logout` | 登出 | 否 |
| 5 | GET | `/api/points?view=profile` | 积分概览 | 否 |
| 6 | GET | `/api/points?view=ledger&page&pageSize` | 积分明细 | 否 |
| 7 | GET | `/api/points?view=usage&page&pageSize` | 用量统计 | 否 |
| 8 | GET | `/api/creator-models?available=1` | 可用模型目录 | 否 |
| 9 | POST | `/api/projects` | 建项目 | 否 |
| 10 | GET | `/api/projects?summary=1` | 项目列表 | 否 |
| 11 | DELETE | `/api/projects/{projectId}` | 删项目 | 否 |
| 12 | PUT | `/api/projects/{pid}/canvas-runtime?op=write&path=` | 写文件（含参考图、画布 JSON） | 否 |
| 13 | GET | `/api/projects/{pid}/canvas-runtime?op=read&path=` | 读文件（下载产物） | 否 |
| 14 | GET | `/api/projects/{pid}/canvas-runtime?op=list&path=` | 列目录 | 否 |
| 15 | DELETE | `/api/projects/{pid}/canvas-runtime?op=remove&path=` | 删文件 | 否 |
| 16 | POST | `/api/projects/{pid}/canvas-ai?op=text` | 文本对话（**SSE 流式**） | 是 |
| 17 | POST | `/api/projects/{pid}/canvas-ai?op=generate` | 生图 / 生视频（异步任务） | 是 |
| 18 | POST | `/api/projects/{pid}/canvas-ai?op=status` | 批量查任务状态（≤100） | 否 |
| 19 | POST | `/api/projects/{pid}/canvas-ai?op=cancel` | 取消任务 | 否 |
| 20 | POST | `/api/projects/{pid}/canvas-ai?op=price` | 预估价格 | 否 |

> 注：`canvas-ai` 是一个**靠 query 参数 `op` 分派**的复合端点（text / generate / status / cancel / price），不是 REST 风格。实现时建议封装单一 client 方法 + op 枚举，别写成 5 个独立 URL 常量散落各处。

---

## 3. 领域模型

```
Account(interview_demo)
  │  session cookie: jh_user_session
  ├── Points  balance / available / held / spent   (毫积分字符串, 1 积分 = 1000)
  └── Project(id, name, mode, ratio, resolution, style{})
        ├── FileSystem  (相对路径; 单文件 ≤100MB)
        │     ├── workspace.json   画布文档（生成前置条件）
        │     ├── uploads/*        参考素材（图/视频/音频）
        │     └── assets/<nodeId>/ 产物目录（outputDirectory 必须等于它）
        ├── Canvas(nodes[], edges[], viewport)
        │     └── Node(id=nodeId, type, position, data)
        └── Task(taskId, nodeId, mediaType, state, result)
              └── result.data[i].path → 产物相对路径
```

### 3.1 模型（调用时传 `providerId` + `modelName`）

| 能力 | providerId | modelName | 参考价 |
|---|---|---|---|
| text | `provider_volc_ark` | `deepseek-v4-1-flash-261017` | 2.4 / 千加权 token |
| text | `provider_volc_ark` | `doubao-seed-2-1-lite-260915` | 1.92 / 千加权 token |
| image | `provider_6194861c008257e782c29af8981dc578` | `qwen-image-2512-v1` | 1K 50 / 2K 100 |
| image | `provider_volc_ark` | `doubao-seedream-5-0-flash-260915` | 1K 320 / 2K 320 |
| video | `provider_f3cde494d02f44d85f9c49249f0c9669` | `seedance-2-0-mini` | 480p 290 / 秒 |
| audio | `provider_volc_tts` | `doubao-seed-tts-3.0` | 600 / 次 |

模型对象字段：`providerId`、`modelName`、`capability`、`capabilities`、`generationModes`、`supportedResolutions`、`videoDurations`。
**能力参数必须来自模型目录，不能硬编码**（不同模型支持面不同）。

---

## 4. 状态机

### 4.1 生成任务（op=generate）

```
            ┌──────────────► succeeded  (result.data[i].path)
提交 ──► running
            ├──────────────► failed     (result.message; 积分自动退还)
            ├──────────────► cancelled  (op=cancel)
            └──────────────► interrupted (上游超时/服务重启; 结果待核对)
```

- `interrupted` **不是** `failed`：不得换新 `taskId` 重发，否则重复扣费 → 只能查/核对。
- 轮询节奏：图片 2–3s/次，视频 3–5s/次。

### 4.2 文本流（op=text, SSE）

```
data: {"event":{"type":"text","delta":"..."}}     增量
data: {"event":{"type":"reset"}}                  服务端切备用模型 → 清空已收内容
data: {"event":{"type":"done","answer":"..."}}    完整回复
data: {"event":{"type":"error","notice":"..."}}   失败
```

完事后服务端落盘 `.agent/results/canvas-text-{requestId}.json`。

> `reset` 是最容易写错的地方：**前端已渲染的 token 必须回滚清空**，否则会拼出重复/错乱文本。

---

## 5. 硬约束（可直接转成验收标准）

| ID | 约束 | 违反后果 |
|---|---|---|
| C-01 | 带 `Origin` 时其 scheme+host 必须与请求地址一致 | `403 请求来源不受信任` |
| C-02 | 浏览器直连会被 C-01 拦；调用必须走后端 | 前端 403 |
| C-03 | 所有接口需携带 `jh_user_session` Cookie | 401/未登录 |
| C-04 | 积分是**毫积分字符串**，1 积分 = 1000；`"320000"` = 320 积分 | 展示/计算差 1000 倍 |
| C-05 | 积分四态：`balance` / `available` / `held` / `spent`；失败释放 `held` | 余额显示错误 |
| C-06 | 建项目 `style` **必填且为对象**，不可 `null`/省略，默认 `{}` | 400 |
| C-07 | 文件路径为项目内相对路径：不能 `/` 开头，不能含 `..`、`\`、`:` | 400 |
| C-08 | 单文件 ≤ 100 MB | 413/400 |
| C-09 | 生图/生视频前 `canvasPath` 必须存在，且其中**必须包含目标 `nodeId`** | 任务提交失败 |
| C-10 | 同一 `nodeId` 同时只能有一个活跃任务，并发 → `409 node_active` | 409 |
| C-11 | `outputDirectory` 必须严格等于 `assets/` + `nodeId` | 400 |
| C-12 | `taskId` 全局唯一；同 `taskId` 同内容重复提交幂等（200） | 非幂等行为未定义 |
| C-13 | 文本 `requestId` 必须唯一，重复 → 409 | 409 |
| C-14 | `prompt` ≤ 128,000 字节 | 413/400 |
| C-15 | 生图 `size ∈ {1K,2K,4K}`（按模型支持）；`ratio ∈ {16:9,9:16,1:1,4:3,3:4,3:2,2:3}` | 400 |
| C-16 | 生视频 `resolution` 必须属于 `model.supportedResolutions`（480p/720p） | 400 |
| C-17 | 生视频 `duration ∈ {4,5,8,10,12,15}`；非法值**向上取整计费**（7→8） | 多扣费 |
| C-18 | `mode ∈ {text, singleImage, reference}`；`firstFrame`/`lastFrame` 形如 `{"path","mimeType"}` | 400 |
| C-19 | 参考素材上限：images ≤ 9，audios ≤ 3（单段 ≤ 10s），videos ≤ 3 | 400 |
| C-20 | `op=status` 一次最多 100 个 `taskIds` | 400 |
| C-21 | `interrupted` 禁止盲目换 `taskId` 重发 | 重复扣费 |
| C-22 | 错误格式两套：普通接口 `{error}`；canvas 接口 `{code,data,message}` | 解析失败 |
| C-23 | OCR 无关：文本结果同时落盘 `.agent/results/canvas-text-{requestId}.json` | 断线后无法取回 |

---

## 6. 文档缺口（实现前必须问清楚 / 必须实测）

| ID | 缺口 | 影响 |
|---|---|---|
| G-00 | **接口当前网络不可达**（内网 192.168.112.208） | 阻塞联调 |
| G-01 | 各接口响应体只给了极简示例，字段名/嵌套未完整定义（login / projects / status.result / list） | 客户端结构无法定型 |
| G-02 | **配音（audio）没有提交示例**：文档说有 `provider_volc_tts` 与"配音"能力，但 op=generate 的 body 只示例了 image/video；参数（`voiceId`? `text`? `mediaType:"audio"`?）未知 | 配音功能无法实现 |
| G-03 | `op=list` 的返回结构未定义（是数组？是否含 size/mtime？） | 文件管理页无法实现 |
| G-04 | 会话过期/续期策略未知（Cookie TTL、是否可刷新、过期返回什么） | 长时间任务会掉线 |
| G-05 | 幂等判定中"同内容"如何比较（body 全等？prompt 等关键字段？） | 重试策略不敢写 |
| G-06 | 不同内容复用同一 `taskId` 返回什么（409？覆盖？） | 幂等键生成策略 |
| G-07 | `canvasPath` 与 `nodeId` 的校验关系：是否读取该 JSON 判断节点类型、`remote-imageGenerationNode` 与 `mediaType=image` 是否强绑定 | 画布文档结构不能随意设计 |
| G-08 | `op=text` 中 `prompt` 与 `context.messages` 的关系（都传？谁优先？systemPrompt 是否独立） | 对话多轮实现方式 |
| G-09 | `reset` 事件的完整语义（同一 `requestId` 内？是否重发全部内容？） | 流式渲染正确性 |
| G-10 | SSE 是否支持 `Last-Event-ID` / 断线重连；`prompt` 中断后是否已扣费 | 断线恢复策略 |
| G-11 | 全局/账号级限流（QPS、并发任务数上限）未知 | 并发控制设计 |
| G-12 | `size=4K` 实际有哪个模型支持（示例模型只到 2K） | 高价档位可行性 |
| G-13 | 积分 `held` 的预占时机与释放时机（提交即占？何时退还？） | 余额展示与对账 |
| G-14 | 下载接口是否支持 `Range`、是否需要 Cookie、是否有防盗链 | 大视频播放方案 |
| G-15 | 删除项目后任务/产物/Cookie 会话如何处理 | 清理策略 |
| G-16 | 导出/分享机制（文档完全未提） | 若产品需要导出视频文件，需自建下载中转 |

---

## 7. 对开发方案的直接影响（这是文档最有价值的部分）

1. **必须有后端**：C-01/C-02 直接否掉了前端直连方案。后端要负责：持有会话 Cookie、代理所有请求、透传 SSE。
2. **必须有"任务编排层"**：提交是异步的，状态要轮询、要能取消、要能处理 `interrupted`，还要保证 `nodeId` 不撞车。这是一套本地任务表（`taskId ↔ nodeId ↔ state ↔ 产物`），不能只做转发。
3. **必须有"画布文档"的概念**：`workspace.json` 不是可选的装饰，而是生成的前置条件（C-09/C-10/C-11），所以产品层必须有节点注册/管理的抽象。
4. **成本控制是功能而非优化**：C-04/C-17 让"选错参数"直接等于多花钱。`op=price` 预估价 + 480p/4s 试跑 + `held` 监控应该进 MVP。
5. **幂等是必须的**：C-12/C-13 + 网络抖动，没有幂等键就会重复扣费。
6. **流式渲染要处理 `reset`**：这不是普通 SSE，有"换模型重来"的事件。

---

## 8. 建议的 SDD 拆分（供 spec-kit 使用）

### 8.1 用户故事（按优先级）

| ID | 故事 | 价值 | 依赖 |
|---|---|---|---|
| US1 | 后端网关与凭据托管（登录、Cookie 池、Origin 合规、统一错误映射） | 一切的前提 | — |
| US2 | 模型目录 + 价格预估（`creator-models` / `op=price`） | 让用户"不花冤枉钱" | US1 |
| US3 | 项目与画布管理（建项目、workspace.json 读写、节点注册） | 生成前置 | US1 |
| US4 | 文本对话流式（SSE 透传 + reset/done/error 处理） | 最快出效果 | US1 |
| US5 | 生图 / 生视频任务（提交、轮询、取消、下载） | 核心价值 | US3 |
| US6 | 积分与用量（profile/ledger/usage、held 监控、成本提示） | 风控 | US1 |
| US7 | 任务编排与恢复（本地任务表、interrupted 对账、幂等） | 可靠性 | US5 |
| US8 | 多用户与配额分摊（逻辑隔离 + 本地记账 + 软配额 + 管理端） | 多人共享一个上游钱包 | US1 |

### 8.2 建议的 constitution 原则

1. **凭据不出后端**：密码/Cookie 永不进前端产物、永不进日志。
2. **一次任务一个幂等键**：所有写操作必须可从断点安全重试。
3. **不重复扣费**：`interrupted` 只查不重发；重试必须换语义而非换 taskId。
4. **能力来自模型目录**：任何参数校验都以 `creator-models` 返回为准，不硬编码。
5. **成本可见**：每次生成前给预估积分，超过阈值需二次确认。
6. **可观测**：每个 `taskId`/`requestId` 全链路可追踪。
7. **逻辑隔离 ≠ 资金隔离**：上游只有一个钱包，多用户的隔离只能是"数据可见性 + 配额准入"，不能宣称"各花各的"。

### 8.3 spec-kit 流程（本机已装 `specify 1.0.4`，支持 `opencode` integration）

```powershell
cd E:\yc
specify init . --integration opencode --force --non-interactive
# 生成 .specify/ 与 .opencode/command/speckit.*.md 后，按顺序：
#   /speckit.constitution  → 写入 8.2 的原则
#   /speckit.specify       → 输入：本文件 + 产品目标 → spec.md（只写 What/Why，不写技术栈）
#   /speckit.clarify       → 逐条消解第 6 节的 G-xx 缺口
#   /speckit.plan          → 技术方案（技术栈、目录、数据模型）
#   /speckit.tasks         → 可执行任务清单
#   /speckit.analyze       → 一致性检查（spec ↔ plan ↔ tasks）
#   /speckit.implement     → 按任务实现
```

> 关键动作：**`clarify` 阶段把 G-01~G-16 变成"待确认问题清单"**，能实测的实测、实测不了的必须让业务方回答，否则 plan 阶段会靠猜。
