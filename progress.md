# MVP 实施进度

**目标**：跑通「多用户 → 建项目 → 建节点 → 生图/生视频 → 轮询 → 查看」最小闭环

**工作目录**：`E:\yc-mvp`（原 `E:\yc` 被另一会话并发写入，已隔离）

## 状态：MVP 已跑通

| # | 步骤 | 状态 |
|---|---|---|
| 1 | 后端骨架（pom / yml / 启动类 / 通用层） | ✅ |
| 2 | 领域模型 + Repository（5 个 JPA 仓库） | ✅ |
| 3 | 认证与多用户（PBKDF2 + HMAC Cookie + 角色） | ✅ |
| 4 | Mock 上游 + 模型目录（4 个模型） | ✅ |
| 5 | 项目与画布（项目/节点/画布 JSON 同步） | ✅ |
| 6 | 生成任务 + 轮询（1s tick，批量 ≤100） | ✅ |
| 7 | 计费与配额（本地记账 + 三层闸门） | ✅ |
| 8 | 后端编译/打包 | ✅ 47 源文件，jar 49MB |
| 9 | 前端（登录/创作/任务/用量） | ✅ 构建通过 |
| 10 | 端到端冒烟 | ✅ 见图 |
| 11 | 单元测试 + 集成测试 | ✅ 19 个用例全绿 |

## 测试结果（mvn test）

| 测试类 | 用例数 | 覆盖 |
|---|---|---|
| `ParamValidatorTest` | 8 | 尺寸越界、时长向上取整、节点类型不匹配、首帧缺图、提示词超长、素材超限 |
| `QuotaGuardTest` | 4 | 平台余额熔断、个人日配额、并发上限、全部通过 |
| `AuthTokenTest` | 4 | 加盐哈希、令牌往返、篡改拒绝、跨密钥拒绝 |
| `MvpFlowTest` | 3 | 注册/登录 → 越权 404 → 提交 → 409 NODE_BUSY → 400 DURATION_NOT_ALLOWED → 轮询成功 → 记账 → 未登录 401 → 管理端 |
| `MockTextStreamTest` | 2 | 文本流事件序列、reset 重放 |
| `TextStreamFlowTest` | 2 | SSE 端到端（含 reset）、未知模型 400 |
| `FilePathTest` | 5 | 路径校验：绝对路径 / `..` / 反斜杠 / 盘符 / 空值 |
| `MockAssetTest` | 5 | 文件按项目隔离、占位图是真 PNG/JPEG、未知二进制 404 |
| `FileFlowTest` | 3 | 上传→下载回读、路径穿越 400、跨用户 404 |

```
Tests run: 36, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

## 棘轮（质量门禁）

| 机制 | 位置 | 规则 |
|---|---|---|
| 覆盖率地板 | `backend/pom.xml` → `jacoco.line.minimum` | 行覆盖率不得低于 54.8% |
| 测试数棘轮 | `.ratchet/baseline.json` + `scripts/ratchet.ps1` | 用例数不得少于 23，跳过数必须为 0 |
| CI | `.github/workflows/ci.yml` | push/PR 跑 `mvn verify` + ratchet |

已验证负向行为：把基线临时提到 99% → `RATCHET FAILED`，退出码 1。

## Phase 进度

| Phase | 内容 | 状态 |
|---|---|---|
| P1 | 文本流式（SSE 透传 + reset） | ✅ 完成 |
| P2-1..3 | 卡片化 / 中文状态 / 估价前置 | ✅ 完成 |
| P2-4 | 参考图上传与槽位 | ✅ 完成 |
| P2-5 | 产物预览（真实占位图 + 下载） | ✅ 完成 |
| P3 | Flyway + MySQL | ✅ 迁移与 profile 就绪，容器待手动启动 |
| P4 | 真实上游联调 | ⛔ 等网络 |
| P5 | 可观测与体验（api_call_log、术语检查） | ✅ 完成 |

详见 `docs/development-plan.md`。

## 实测结论

| 验证项 | 结果 |
|---|---|
| 登录 → 建项目 → 建节点 → 生图 → 轮询 → SUCCEEDED | ✅ `assets/img-node-1/<taskId>-0.jpg` |
| 视频 7 秒未确认 | ✅ `400 DURATION_NOT_ALLOWED`，`normalizedDuration=8` |
| 确认后 8 秒提交 | ✅ `202`，计费 2320 积分（8×290） |
| 同节点并发提交 | ✅ `409 NODE_BUSY` |
| 个人用量记账 | ✅ `usage_daily` 累加，管理端占比 100% |
| 平台额度 | ✅ `available = balance - spent - held` |

## 运行方式

```powershell
# 后端（8081）
cd E:\yc-mvp\backend
java -jar target\yc-studio-api-0.1.0.jar

# 前端（5174）
cd E:\yc-mvp\frontend
cmd /c "npm run dev"
```

默认管理员：`admin / admin123`（`yc.auth.admin-username/password` 可改）

## 未做（下一阶段）

- 文本流式（SSE 透传 + reset 处理）
- 真实上游 `HttpUpstream` 联调（需内网可达）
- 文件上传/下载透传、产物预览
- Flyway 迁移（当前用 `ddl-auto=update`）
