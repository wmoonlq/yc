# Phase 1 Contracts: 工作台对外 API

**Base**: `/api` | **Content-Type**: `application/json`（SSE 除外） | **Auth**: 工作台会话 Cookie（`yc_session`）

所有错误统一结构：

```json
{ "code": "NODE_BUSY", "category": "UPSTREAM_BUSINESS", "message": "该节点正在生成中，请等待或换一个节点", "field": "nodeId", "traceId": "8f2c1d", "detail": {} }
```

`category ∈ {VALIDATION, AUTH, QUOTA, UPSTREAM_BUSINESS, NETWORK, INTERNAL}`

> **越权约定**：访问他人资源一律返回 `404 RESOURCE_NOT_FOUND`，不使用 403，避免通过状态码推断"这个 ID 是否存在"（FR-083）。

---

## 1. 系统与登录

### `GET /api/system/status`

```json
{ "app": "UP", "upstream": "UP", "upstreamCheckedAt": "2026-12-13T10:00:00Z", "modelCount": 12, "sessionExpiresAt": null }
```

`upstream ∈ {UP, DOWN, DEGRADED}`

### `POST /api/auth/register`

```json
{ "username": "zhangsan", "password": "******", "displayName": "张三" }
```
→ `201`，默认 `role=USER`，配额取平台默认值。

> 是否开放注册由配置 `yc.auth.allow-register` 控制；关闭时仅管理员可建号。

### `POST /api/auth/login`

```json
{ "username": "zhangsan", "password": "******" }
```
→ `204` + `Set-Cookie: yc_session=...`

### `POST /api/auth/logout` → `204`

### `GET /api/auth/me`

```json
{ "username": "zhangsan", "displayName": "张三", "role": "USER", "upstreamReady": true }
```

---

## 2. 模型与估价

### `GET /api/catalog/models?capability=image`

```json
[
  {
    "providerId": "provider_volc_ark",
    "modelId": "doubao-seedream-5-0-flash-260915",
    "capability": "image",
    "sizes": ["1K", "2K"],
    "ratios": ["16:9", "9:16", "1:1", "4:3", "3:4", "3:2", "2:3"],
    "videoDurations": [],
    "generationModes": []
  }
]
```

### `POST /api/catalog/price`

```json
{ "mediaType": "video", "providerId": "...", "modelId": "seedance-2-0-mini", "resolution": "480p", "ratio": "16:9", "duration": 7 }
```

```json
{
  "estimateMp": "2400000",
  "estimatePoints": "2400.000",
  "normalizedDuration": 8,
  "durationAdjusted": true,
  "note": "该模型不支持 7 秒，将按 8 秒计费"
}
```

> `estimateMp` 为毫积分字符串（C-04）。

---

## 3. 项目

### `POST /api/projects`

```json
{ "name": "长治秋天", "ratio": "16:9", "resolution": "720p" }
```
→ `201`

```json
{ "publicId": "01JGF...", "name": "长治秋天", "ratio": "16:9", "resolution": "720p", "nodeCount": 0, "createdAt": "..." }
```

### `GET /api/projects?page=1&pageSize=20` → 分页列表

### `DELETE /api/projects/{publicId}`

- `409 PROJECT_HAS_ACTIVE_TASKS` + `detail.activeTasks[]`（需 `?force=true` 才强制）

---

## 4. 画布与文件

### `GET /api/projects/{publicId}/canvas`

```json
{ "nodes": [ { "nodeId": "img-node-1", "type": "remote-imageGenerationNode", "position": {"x":100,"y":100}, "data": {} } ], "edges": [], "viewport": {"x":0,"y":0,"zoom":1}, "version": 3 }
```

### `POST /api/projects/{publicId}/canvas/nodes`

```json
{ "type": "image" }
```
→ `201`

```json
{ "nodeId": "img-node-3", "type": "remote-imageGenerationNode", "outputDirectory": "assets/img-node-3" }
```

服务端自动生成唯一 `nodeId` 并同步写入上游画布文档。

### `DELETE /api/projects/{publicId}/canvas/nodes/{nodeId}`

- `409 NODE_BUSY`（节点有活跃任务）

### `POST /api/projects/{publicId}/files`（multipart）

字段：`file`、可选 `path`。
→ `201 { "path": "uploads/ref-01.png", "sizeBytes": 81234 }`

错误：`413 FILE_TOO_LARGE`、`400 INVALID_PATH`

### `GET /api/projects/{publicId}/files?path=assets/img-node-1`

```json
{ "items": [ { "path": "assets/img-node-1/img-001-0.jpg", "sizeBytes": 512000, "mimeType": "image/jpeg" } ] }
```

### `GET /api/projects/{publicId}/files/download?path=...`

流式返回二进制，`Content-Disposition: attachment; filename="..."`。

---

## 5. 文本流

### `POST /api/projects/{publicId}/text/stream`

请求：

```json
{
  "providerId": "provider_volc_ark",
  "modelId": "deepseek-v4-1-flash-261017",
  "prompt": "把这句话扩写成画面描述：长治的秋天",
  "systemPrompt": "你是一名广告导演。",
  "history": [ { "role": "user", "content": "你好" } ]
}
```

响应：`text/event-stream`

```
data: {"type":"text","delta":"长治"}
data: {"type":"reset"}
data: {"type":"text","delta":"秋天的长治"}
data: {"type":"done","answer":"秋天的长治……","requestId":"01JGG..."}
data: {"type":"error","notice":"上游生成失败"}
```

- `requestId` 由服务端生成并在 `done` 事件中返回，同时通过响应头 `X-Request-Id` 提前给出；
- 客户端断开 → 服务端中止上游流。

---

## 6. 生成任务

### `POST /api/projects/{publicId}/generations`

```json
{
  "nodeId": "img-node-1",
  "mediaType": "image",
  "providerId": "provider_volc_ark",
  "modelId": "doubao-seedream-5-0-flash-260915",
  "prompt": "秋天的太行山，金色杨树林，清晨薄雾",
  "size": "1K",
  "ratio": "16:9",
  "images": [],
  "confirmed": true
}
```

视频额外字段：

```json
{
  "mediaType": "video",
  "resolution": "480p",
  "ratio": "16:9",
  "duration": 4,
  "mode": "text",
  "generateAudio": true,
  "firstFrame": null,
  "lastFrame": null,
  "videos": [],
  "audios": [],
  "confirmedDuration": true
}
```

→ `202 Accepted`

```json
{ "taskId": "01JGH...", "state": "SUBMITTING", "priceEstimateMp": "320000" }
```

错误：
- `400 DURATION_NOT_ALLOWED` + `detail.allowedDurations` + `detail.normalizedDuration`
- `400 QUOTA_EXCEEDED`（预估超出阈值且 `confirmed=false`）+ `detail.estimateMp`
- `409 NODE_BUSY`
- `404 NODE_NOT_FOUND`

### `GET /api/generations?status=&mediaType=&projectId=&page=&pageSize=`

```json
{
  "items": [
    { "taskId": "01JGH...", "nodeId": "img-node-1", "mediaType": "image", "state": "RUNNING", "progressHint": "生成中", "costMp": null, "createdAt": "..." }
  ],
  "page": 1, "pageSize": 20, "total": 1
}
```

### `GET /api/generations/{taskId}`

```json
{
  "taskId": "01JGH...",
  "state": "SUCCEEDED",
  "upstreamState": "succeeded",
  "resultPath": "assets/img-node-1/img-001-0.jpg",
  "costMp": "320000",
  "errorMessage": null,
  "createdAt": "...", "finishedAt": "..."
}
```

### `POST /api/generations/{taskId}/cancel` → `202`

- `409 TASK_NOT_CANCELLABLE`（已终态）

### `POST /api/generations/{taskId}/recheck`

仅对 `INTERRUPTED` 有效：主动查一次上游状态与产物，**不重提**。

- `409 TASK_NOT_INTERRUPTED`

---

## 7. 积分

### `GET /api/points/profile`

```json
{ "balanceMp": "10000000000", "availableMp": "9999680000", "heldMp": "320000", "spentMp": "320000", "points": { "balance": "10000000.000", "available": "9999680.000", "held": "320.000", "spent": "320.000" } }
```

### `GET /api/points/ledger?page=1&pageSize=20` → 透传上游明细（字段原样 + `page`）

### `GET /api/points/usage?page=1&pageSize=20` → 透传上游用量

> 注意：以上三者均为**账号级**数据（平台总账）。要看"我花了多少"，用下面的 `/api/usage/me`。

---

## 7.5 个人用量 / 管理端

### `GET /api/usage/me?from=2026-12-01&to=2026-12-13`

```json
{
  "from": "2026-12-01", "to": "2026-12-13",
  "spentMp": "4820000", "spentPoints": "4820.000",
  "taskCount": 27, "failedCount": 3,
  "dailyQuotaMp": "20000000", "monthlyQuotaMp": "200000000",
  "dailyUsedPct": 24.1, "monthlyUsedPct": 2.41,
  "items": [ { "day": "2026-12-13", "spentMp": "960000", "taskCount": 4, "failedCount": 0 } ]
}
```

### `GET /api/admin/users?page=1&pageSize=20`（管理员）

```json
{ "items": [ { "username": "zhangsan", "role": "USER", "status": "ACTIVE", "dailyQuotaMp": "20000000", "monthlyQuotaMp": "200000000", "spentTodayMp": "960000" } ], "total": 1 }
```

### `PATCH /api/admin/users/{username}`（管理员）

```json
{ "dailyQuotaMp": "50000000", "monthlyQuotaMp": "500000000", "status": "ACTIVE" }
```

### `GET /api/admin/usage?from=&to=`（管理员）

```json
{
  "totals": { "spentMp": "12400000", "taskCount": 63 },
  "byUser": [
    { "username": "zhangsan", "spentMp": "4820000", "taskCount": 27, "sharePct": 38.9 },
    { "username": "lisi", "spentMp": "7580000", "taskCount": 36, "sharePct": 61.1 }
  ]
}
```

---

## 8. 错误码表（本服务）

| code | category | HTTP | 触发条件 |
|---|---|---|---|
| `UNAUTHORIZED` | AUTH | 401 | 未登录工作台 |
| `AUTH_EXPIRED` | AUTH | 401 | 上游会话重建失败 |
| `UPSTREAM_UNAVAILABLE` | NETWORK | 503 | 熔断中或探测失败 |
| `MODEL_NOT_FOUND` | VALIDATION | 400 | 模型不在目录 |
| `PARAM_NOT_SUPPORTED` | VALIDATION | 400 | 尺寸/比例/分辨率不被模型支持 |
| `DURATION_NOT_ALLOWED` | VALIDATION | 400 | 时长不在允许集合 |
| `ASSET_LIMIT_EXCEEDED` | VALIDATION | 400 | 素材超限 |
| `PROMPT_TOO_LONG` | VALIDATION | 413 | >128,000 字节 |
| `INVALID_PATH` | VALIDATION | 400 | 路径非法（C-07） |
| `FILE_TOO_LARGE` | VALIDATION | 413 | >100MB |
| `QUOTA_EXCEEDED` | QUOTA | 400 | 单次预估价超阈值未确认 |
| `USER_QUOTA_EXCEEDED` | QUOTA | 429 | 本人日/月配额用尽（不影响他人） |
| `PLATFORM_LOW_BALANCE` | QUOTA | 503 | 平台余额低于安全阈值（影响所有人） |
| `TOO_MANY_INFLIGHT` | QUOTA | 429 | 全局或本人并发已满 |
| `USER_DISABLED` | AUTH | 403 | 账号被停用 |
| `FORBIDDEN` | AUTH | 403 | 角色不足（非管理员访问管理端） |
| `NODE_BUSY` | UPSTREAM_BUSINESS | 409 | `node_active` |
| `PROJECT_HAS_ACTIVE_TASKS` | UPSTREAM_BUSINESS | 409 | 删项目 |
| `TASK_NOT_CANCELLABLE` | UPSTREAM_BUSINESS | 409 | 已终态 |
| `TASK_NOT_INTERRUPTED` | UPSTREAM_BUSINESS | 409 | 非中断态 |
| `INTERNAL` | INTERNAL | 500 | 兜底 |
