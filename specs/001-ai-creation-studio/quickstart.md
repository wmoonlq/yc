# Quickstart: 从零到生成第一张图

**Feature**: 001-ai-creation-studio

> ⚠️ 前置：上游 `https://yc.jh.6-78.com` 当前从本机不可达（`G-00`，DNS 指向内网 `192.168.112.208`）。不打通网络时，第 6 步只能用 Mock 模式验证。

## 1. 环境要求

| 组件 | 版本 |
|---|---|
| JDK | 17+ |
| Maven | 3.9+ |
| Node.js | 20+ |
| MySQL | 8（或用 `docker/` 启动） |
| Docker Desktop | 已启动（可选） |

## 2. 配置

复制 `docker/.env.example` → `docker/.env`：

```dotenv
YC_MYSQL_ROOT_PASSWORD=change-me
YC_MYSQL_DATABASE=yc_studio
YC_MYSQL_USER=yc
YC_MYSQL_PASSWORD=change-me

YC_UPSTREAM_BASE_URL=https://yc.jh.6-78.com
YC_UPSTREAM_USERNAME=interview_demo
YC_UPSTREAM_PASSWORD=<已移除，见本地 .env>

YC_SESSION_SECRET=<32字节随机串>
YC_COST_CONFIRM_THRESHOLD_MP=1000000
YC_CONCURRENCY_IMAGE=2
YC_CONCURRENCY_VIDEO=1

# 多用户
YC_ADMIN_USERNAME=admin
YC_ADMIN_PASSWORD=change-me-please
YC_ALLOW_REGISTER=false
YC_DEFAULT_DAILY_QUOTA_MP=20000000
YC_DEFAULT_MONTHLY_QUOTA_MP=200000000
YC_PLATFORM_BALANCE_FLOOR_MP=50000000
YC_CONCURRENCY_PER_USER_IMAGE=1
YC_CONCURRENCY_PER_USER_VIDEO=1
```

> `.env` 必须进 `.gitignore`；不要提交。

## 3. 启动中间件

```powershell
cd docker
docker compose up -d yc-mysql
```

端口 **3313**（避开本机已占用的 3306/3307/3308/3309/3311/3312）。容器 `yc-mysql`，卷 `yc-mysql-data`，网络 `yc_default`。

## 4. 启动后端

```powershell
cd backend
mvn spring-boot:run
```

启动后：

```powershell
curl.exe http://localhost:8081/api/system/status
```

期望：`{"app":"UP","upstream":"UP|DOWN",...}`。`upstream=DOWN` 也属正常（网络未通），应用不应启动失败。

## 5. 启动前端

```powershell
cd frontend
npm install
npm run dev
```

打开 `http://localhost:5174`，用 `YC_ADMIN_USERNAME` / `YC_ADMIN_PASSWORD` 登录（首个管理员由 `V1__init.sql` 播种）。注册默认关闭（`YC_ALLOW_REGISTER=false`）：要么由管理员建号，要么临时打开注册。

## 6. 五步验证主链路

```powershell
$B = "http://localhost:8081/api"
# 1) 登录
curl.exe -c c.txt -X POST "$B/auth/login" -H "Content-Type: application/json" -d '{\"username\":\"admin\",\"password\":\"<YC_ADMIN_PASSWORD>\"}'
# 2) 模型目录
curl.exe -b c.txt "$B/catalog/models?capability=image"
# 3) 建项目
curl.exe -b c.txt -X POST "$B/projects" -H "Content-Type: application/json" -d '{\"name\":\"smoke\",\"ratio\":\"16:9\",\"resolution\":\"720p\"}'
# 4) 建节点（返回 nodeId）
curl.exe -b c.txt -X POST "$B/projects/$PID/canvas/nodes" -H "Content-Type: application/json" -d '{\"type\":\"image\"}'
# 5) 提交生成 → 轮询
curl.exe -b c.txt -X POST "$B/projects/$PID/generations" -H "Content-Type: application/json" -d '{\"nodeId\":\"img-node-1\",\"mediaType\":\"image\",\"providerId\":\"provider_volc_ark\",\"modelId\":\"doubao-seedream-5-0-flash-260915\",\"prompt\":\"秋天的太行山\",\"size\":\"1K\",\"ratio\":\"16:9\",\"confirmed\":true}'
curl.exe -b c.txt "$B/generations?page=1&pageSize=10"
```

## 7. 联调清单（上游可达后逐条核对）

| 编号 | 核对项 | 方法 | 期望 |
|---|---|---|---|
| K-01 | 登录响应与 Cookie 名 | 抓 `Set-Cookie` | 名为 `jh_user_session` |
| K-02 | 项目创建响应结构 | `POST /api/projects` 原始响应 | 拿到 `id` |
| K-03 | `op=status` 的 `result.data[i]` 结构 | 提交一次小图后查 | 确认 `path` 字段层级 |
| K-04 | `op=list` 返回结构 | 调 `canvas-runtime?op=list` | 确认是否 `{items:[]}` |
| K-05 | `reset` 事件是否带序号 | 触发上游换模型（难复现，可查日志） | 决定是否改为按序号回滚 |
| K-06 | 会话 TTL | 长时间挂起后调用 | 决定是否需要定时续期 |
| K-07 | `held` 生效时机 | 提交后立即查积分 | 确认是否即时预占 |
| K-08 | 下载是否支持 Range | `curl -H "Range: bytes=0-1023"` | 决定视频是否可拖拽 |
| K-09 | 配音接口参数 | 尝试 `mediaType:"audio"` | 决定是否纳入 v1.1 |
| K-10 | 错误格式一致性 | 故意传非法 `size` | 确认走 `{code,message}` |

## 8. 常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| `upstream=DOWN` | 内网不可达 | 连 VPN / 改 `YC_UPSTREAM_BASE_URL` |
| 生成返回 `NODE_BUSY` | 同节点有活跃任务 | 换节点或等完成 |
| 文本流卡住不动 | 反向代理缓冲 | 确认 `proxy_buffering off` |
| 积分显示差 1000 倍 | 把毫积分当积分 | 检查是否做了 `/1000` |
| 视频扣费比预期高 | 时长被向上取整 | 用 `POST /catalog/price` 先看 `durationAdjusted` |
