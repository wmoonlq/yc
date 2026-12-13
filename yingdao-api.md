# 影创模型 API 说明（精简版）

> 一页看完，够你把活干完：登录 → 建项目 → 调模型 → 拿结果。
> 能力清单：文本对话（流式）、生图、生视频、配音、模型列表、项目与文件、任务状态、积分账单。

---

## 1. 地址与账号

| 项 | 值 |
|---|---|
| 接口地址 | `https://yc.jh.6-78.com` |
| 账号 | `interview_demo` |
| 密码 | `<已移除，见本地 .env>` |
| 额度 | 1000 万积分（约 ¥10,000，随便试） |

健康检查：`GET /api/health` → `{"status":"ok",...}`

**积分单位**：接口里所有积分都是**毫积分字符串**，`1 积分 = 1000`。看到 `"320000"` 就是 320 积分。1000 积分 ≈ ¥1。

---

## 2. 登录与会话

```
POST /api/account/login   {"username":"interview_demo","password":"***"}
GET  /api/account/session
POST /api/account/logout
```

登录成功会通过 `Set-Cookie` 下发 `jh_user_session`，之后的请求都带上这个 Cookie。

**来源校验（容易踩）**：带 `Origin` 头时，`Origin` 的协议+域名必须和请求地址一致，否则 `403 请求来源不受信任`；不带 `Origin` 则不校验。所以从你本地页面直接 `fetch` 会被拦，**模型调用要走你的后端**。

---

## 3. 积分

```
GET /api/points?view=profile
GET /api/points?view=ledger&page=1&pageSize=20   // 明细
GET /api/points?view=usage&page=1&pageSize=20    // 用量
```

`balance` 余额、`available` 可用、`held` 任务预占、`spent` 已扣。任务失败，预占会释放。

---

## 4. 模型

```
GET /api/creator-models?available=1
```

每项关键字段：`providerId`、`modelName`、`capability`（`text`/`image`/`video`/`audio`）、`capabilities`、`generationModes`、`supportedResolutions`、`videoDurations`。调用模型时传的就是 `providerId` + `modelName`。

常用几个（能跑通再换好的）：

| 类型 | providerId | modelName | 价格参考 |
|---|---|---|---|
| 文本 | `provider_volc_ark` | `deepseek-v4-1-flash-261017` | 2.4 / 千加权 token |
| 文本 | `provider_volc_ark` | `doubao-seed-2-1-lite-260915` | 1.92 / 千加权 token |
| 生图 | `provider_6194861c008257e782c29af8981dc578` | `qwen-image-2512-v1` | 1K 50 / 2K 100 |
| 生图 | `provider_volc_ark` | `doubao-seedream-5-0-flash-260915` | 1K 320 / 2K 320 |
| 视频 | `provider_f3cde494d02f44d85f9c49249f0c9669` | `seedance-2-0-mini` | 480p 290 / 秒 |
| 配音 | `provider_volc_tts` | `doubao-seed-tts-3.0` | 600 / 次 |

视频模型 `seedance-2-0-mini` 支持 `text` / `singleImage` / `reference` 三种模式，分辨率 `480p`/`720p`，时长只能取 `4,5,8,10,12,15`。

---

## 5. 项目

所有生成都归属于一个项目。

```
POST   /api/projects        {"name":"demo","mode":"manual","ratio":"16:9","resolution":"720p","style":{}}
GET    /api/projects?summary=1
DELETE /api/projects/{projectId}
```

`style` 必填且必须是对象，不能省、不能传 `null`，默认给 `{}`。返回里的 `id` 就是后面的 `projectId`。

---

## 6. 项目文件（生图 / 生视频的前置）

```
PUT    /api/projects/{pid}/canvas-runtime?op=write&path=workspace.json     // 写文件、传参考图
GET    /api/projects/{pid}/canvas-runtime?op=read&path=...                 // 读文件、下载产物
GET    /api/projects/{pid}/canvas-runtime?op=list&path=
DELETE /api/projects/{pid}/canvas-runtime?op=remove&path=
```

路径是项目内相对路径：不能以 `/` 开头，不能有 `..`、`\`、`:`；单文件 ≤ 100 MB。

**生成前必须先有画布 JSON，且里面要有你要用的 `nodeId`**，否则提交任务会失败：

```json
{
  "toonflowCanvas": true,
  "nodes": [
    {"id":"img-node-1","type":"remote-imageGenerationNode","position":{"x":100,"y":100},"data":{}},
    {"id":"vid-node-1","type":"remote-videoGenerationNode","position":{"x":500,"y":100},"data":{}}
  ],
  "edges": [],
  "viewport": {"x":0,"y":0,"zoom":1}
}
```

> 同一个 `nodeId` 同时只能跑一个任务，并发提交会返回 `409 node_active`。要并发，就先用不同的 `nodeId` 在画布 JSON 里各注册一个节点。

---

## 7. 文本对话（流式）

```
POST /api/projects/{pid}/canvas-ai?op=text
Content-Type: application/json
Accept: text/event-stream
```

```json
{
  "requestId": "req-001",
  "providerId": "provider_volc_ark",
  "modelId": "deepseek-v4-1-flash-261017",
  "prompt": "把这句话扩写成画面描述：长治的秋天",
  "context": {
    "systemPrompt": "你是一名广告导演。",
    "messages": [{"role":"user","content":"你好"}]
  }
}
```

- `requestId` 必须唯一，重复提交返回 `409`。
- `prompt` 最长 128,000 字节。
- 返回是 SSE，每行 `data: {...}`，`event.type` 有四种：

| type | 含义 |
|---|---|
| `text` | 增量文本，`delta` 字段 |
| `reset` | 服务端换备用模型，清空已收到的内容重新拼 |
| `done` | 完成，`answer` 是完整回复 |
| `error` | 失败，`notice` 是原因 |

生成完，服务端会把结果写到项目内 `.agent/results/canvas-text-{requestId}.json`。

---

## 8. 生图

```
POST /api/projects/{pid}/canvas-ai?op=generate
```

```json
{
  "taskId": "img-001",
  "nodeId": "img-node-1",
  "canvasPath": "workspace.json",
  "outputDirectory": "assets/img-node-1",
  "mediaType": "image",
  "providerId": "provider_volc_ark",
  "modelId": "doubao-seedream-5-0-flash-260915",
  "prompt": "秋天的太行山，金色杨树林，清晨薄雾",
  "size": "1K",
  "ratio": "16:9"
}
```

- `taskId` 全局唯一；同 `taskId` 同内容重复提交是幂等的，返回 `200`。
- `outputDirectory` 必须严格等于 `"assets/" + nodeId`。
- `size`：`1K` / `2K` / `4K`（看模型支持）。`ratio`：`16:9`、`9:16`、`1:1`、`4:3`、`3:4`、`3:2`、`2:3`。
- 图生图：先用 `op=write` 把参考图传进项目，再在 `images` 里填 `{"path":"uploads/ref.png","mimeType":"image/png"}`。

返回：`{"code":200,"data":{"taskId":"img-001"},"message":""}`

---

## 9. 生视频

同一个提交接口，换 `mediaType`：

```json
{
  "taskId": "vid-001",
  "nodeId": "vid-node-1",
  "canvasPath": "workspace.json",
  "outputDirectory": "assets/vid-node-1",
  "mediaType": "video",
  "providerId": "provider_f3cde494d02f44d85f9c49249f0c9669",
  "modelId": "seedance-2-0-mini",
  "prompt": "镜头缓慢推近，秋风穿过杨树林",
  "resolution": "480p",
  "ratio": "16:9",
  "duration": 4,
  "mode": "text",
  "generateAudio": true
}
```

- `resolution` 必须在该模型的 `supportedResolutions` 里。
- `duration` 是整数秒，按模型的 `videoDurations` 取值；传了不支持的值会向上取到最近的时长（7 秒会按 8 秒算钱）。
- `mode`：`text` 文生视频、`singleImage` 首帧图生视频、`reference` 多参考图/音视频。
- `firstFrame` / `lastFrame` 结构是 `{"path":"uploads/a.png","mimeType":"image/png"}`。
- `images` / `videos` / `audios` 是参考素材，默认最多 9 张图、3 段音频（单段 ≤ 10 秒）、3 段视频。

---

## 10. 查状态、取消、下载

**查状态**（一次最多 100 个）：

```
POST /api/projects/{pid}/canvas-ai?op=status
{"taskIds":["img-001","vid-001"]}
```

`state` 有五种：

| state | 含义 |
|---|---|
| `running` | 排队 / 生成中 / 落盘中，继续轮询（图 2–3 秒一次，视频 3–5 秒一次） |
| `succeeded` | 完成，产物在 `result.data[i].path` |
| `failed` | 失败，原因在 `result.message`，积分自动退还 |
| `cancelled` | 已取消 |
| `interrupted` | 上游超时或服务重启，**结果待核对**。不要换新 `taskId` 重发，会重复扣费 |

**取消**：`POST /api/projects/{pid}/canvas-ai?op=cancel`，body `{"taskId":"vid-001"}`。

**下载**：产物路径取到后，URL 编码再读：

```
GET /api/projects/{pid}/canvas-runtime?op=read&path=assets%2Fimg-node-1%2Fimg-001-0.jpg
```

**先估个价**：

```
POST /api/projects/{pid}/canvas-ai?op=price
{"mediaType":"image","providerId":"...","modelId":"...","size":"1K","ratio":"16:9"}
```

---

## 11. 报错长什么样

普通接口：HTTP 4xx/5xx + `{"error":"中文原因"}`。
画布接口：HTTP 与 `code` 一致，结构是 `{"code":200,"data":{},"message":""}`。

---

## 12. 一条最小链路

**第一步：登录，拿 Cookie。**

```bash
BASE="https://yc.jh.6-78.com"
curl -sS -c c.txt -X POST "$BASE/api/account/login" \
  -H "Content-Type: application/json" \
  -d '{"username":"interview_demo","password":"<上面的密码>"}'
```

**第二步：建项目，返回里的 `id` 就是 `$PID`。**

```bash
curl -sS -b c.txt -X POST "$BASE/api/projects" \
  -H "Content-Type: application/json" \
  -d '{"name":"demo","mode":"manual","ratio":"16:9","resolution":"720p","style":{}}'
```

**第三步：写画布 JSON，注册一个生图节点。**

```bash
curl -sS -b c.txt -X PUT \
  "$BASE/api/projects/$PID/canvas-runtime?op=write&path=workspace.json" \
  -H "Content-Type: application/json" \
  -d '{"toonflowCanvas":true,
       "nodes":[{"id":"img-node-1","type":"remote-imageGenerationNode",
                 "position":{"x":100,"y":100},"data":{}}],
       "edges":[],"viewport":{"x":0,"y":0,"zoom":1}}'
```

**第四步：对话、生图、查状态。**

```bash
curl -N -sS -b c.txt -X POST "$BASE/api/projects/$PID/canvas-ai?op=text" \
  -H "Content-Type: application/json" -H "Accept: text/event-stream" \
  -d '{"requestId":"req-001","providerId":"provider_volc_ark",
       "modelId":"deepseek-v4-1-flash-261017","prompt":"你好"}'

curl -sS -b c.txt -X POST "$BASE/api/projects/$PID/canvas-ai?op=generate" \
  -H "Content-Type: application/json" \
  -d '{"taskId":"img-001","nodeId":"img-node-1","canvasPath":"workspace.json",
       "outputDirectory":"assets/img-node-1","mediaType":"image",
       "providerId":"provider_volc_ark",
       "modelId":"doubao-seedream-5-0-flash-260915",
       "prompt":"秋天的太行山","size":"1K","ratio":"16:9"}'

curl -sS -b c.txt -X POST "$BASE/api/projects/$PID/canvas-ai?op=status" \
  -H "Content-Type: application/json" -d '{"taskIds":["img-001"]}'
```

> Windows 用 `curl.exe`。PowerShell 会吃掉 JSON 里的引号，建议把 body 存成文件，用 `--data-binary "@body.json"`。

---

## 13. 几个容易踩的点

1. 浏览器直连会被同源校验拦，走后端。
2. 生成前没写画布 JSON、或 `nodeId` 不在里面，任务提交不了。
3. 同一节点并发提交会 `409 node_active`。
4. `interrupted` 不等于失败，别盲目重发。
5. 视频时长和分辨率直接决定花多少钱，先用 480p、4 秒跑通。
