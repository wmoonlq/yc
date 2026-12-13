<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { api, ApiError } from '../api/http'
import { mediaLabel, modelLabel, points, stateLabel, stateTone } from '../utils/labels'

interface Project {
  publicId: string
  name: string
  ratio: string
  resolution: string
  nodeCount: number
  createdAt: string
}
interface CanvasItem {
  nodeId: string
  type: string
  x: number
  y: number
  outputDirectory: string
}
interface Model {
  providerId: string
  modelId: string
  capability: string
  sizes: string[]
  ratios: string[]
  resolutions: string[]
  durations: number[]
  modes: string[]
}
interface Task {
  taskId: string
  projectId: string
  nodeId: string
  mediaType: string
  state: string
  priceEstimateMp?: string
  costMp?: string
  resultPath?: string
  errorMessage?: string
  createdAt: string
  finishedAt?: string
}

const projects = ref<Project[]>([])
const current = ref<Project | null>(null)
const nodes = ref<CanvasItem[]>([])
const selectedNode = ref<CanvasItem | null>(null)
const models = ref<Model[]>([])
const tasks = ref<Task[]>([])
const error = ref('')
const notice = ref('')
const busy = ref(false)
const newProjectName = ref('')
const historyNodeId = ref<string | null>(null)

const mediaType = ref<'image' | 'video'>('image')
const providerId = ref('')
const modelId = ref('')
const prompt = ref('')
const size = ref('1K')
const ratio = ref('16:9')
const resolution = ref('480p')
const duration = ref(4)
const mode = ref('text')
const estimate = ref<{ points: string; note?: string; adjusted?: boolean } | null>(null)
const estimating = ref(false)
const refs = ref<string[]>([])
const broken = ref<Record<string, boolean>>({})
const uploading = ref(false)

const model = computed(
  () => models.value.find((m) => m.providerId === providerId.value && m.modelId === modelId.value) || null
)
const projectTasks = computed(() => tasks.value.filter((t) => !current.value || t.projectId === current.value.publicId))
const latestByNode = computed(() => {
  const map = new Map<string, Task>()
  for (const t of projectTasks.value) {
    if (!map.has(t.nodeId)) map.set(t.nodeId, t)
  }
  return map
})
const selectedLatest = computed(() => (selectedNode.value ? latestByNode.value.get(selectedNode.value.nodeId) || null : null))
const historyTasks = computed(() =>
  historyNodeId.value ? projectTasks.value.filter((t) => t.nodeId === historyNodeId.value) : []
)
const historyNode = computed(() => nodes.value.find((n) => n.nodeId === historyNodeId.value) || null)
const canEstimate = computed(() => !!current.value && !!model.value && !!prompt.value.trim())
const canSubmit = computed(() => !!selectedNode.value && !!estimate.value && !busy.value)

let timer: number | undefined

async function guard<T>(fn: () => Promise<T>): Promise<T | null> {
  error.value = ''
  try {
    return await fn()
  } catch (e: any) {
    error.value = e instanceof ApiError ? e.message : String(e?.message || e)
    return null
  }
}

async function loadProjects() {
  const list = await guard(() => api.get<Project[]>('/projects'))
  if (list) {
    projects.value = list
    if (!current.value && list.length) await selectProject(list[0])
  }
}

async function createProject() {
  const name = newProjectName.value.trim()
  if (!name) return
  busy.value = true
  const created = await guard(() => api.post<Project>('/projects', { name, ratio: '16:9', resolution: '720p' }))
  busy.value = false
  if (created) {
    newProjectName.value = ''
    notice.value = `项目「${created.name}」已创建`
    await loadProjects()
    await selectProject(created)
  }
}

async function selectProject(p: Project) {
  current.value = p
  selectedNode.value = null
  historyNodeId.value = null
  estimate.value = null
  const canvas = await guard(() => api.get<{ nodes: CanvasItem[] }>(`/projects/${p.publicId}/canvas`))
  nodes.value = canvas?.nodes || []
  const first = nodes.value.find((n) => n.type === expectedNodeType())
  selectedNode.value = first || nodes.value[0] || null
}

function expectedNodeType() {
  return mediaType.value === 'image' ? 'remote-imageGenerationNode' : 'remote-videoGenerationNode'
}

async function addNode(type: 'image' | 'video') {
  if (!current.value) return
  const node = await guard(() => api.post<CanvasItem>(`/projects/${current.value!.publicId}/canvas/nodes`, { type }))
  if (node) {
    nodes.value.push(node)
    selectedNode.value = node
    estimate.value = null
    notice.value = `已创建卡片 ${node.nodeId}`
  }
}

async function removeNode(nodeId: string) {
  if (!current.value) return
  if (!confirm(`删除卡片 ${nodeId}？其历史任务记录会保留。`)) return
  error.value = ''
  try {
    await api.del(`/projects/${current.value.publicId}/canvas/nodes/${nodeId}`)
    nodes.value = nodes.value.filter((n) => n.nodeId !== nodeId)
    if (selectedNode.value?.nodeId === nodeId) selectedNode.value = null
    if (historyNodeId.value === nodeId) historyNodeId.value = null
  } catch (e: any) {
    error.value = e instanceof ApiError ? e.message : String(e?.message || e)
  }
}

async function loadModels() {
  const list = await guard(() => api.get<Model[]>(`/catalog/models?capability=${mediaType.value}`))
  models.value = list || []
  const first = models.value[0]
  if (first) {
    providerId.value = first.providerId
    modelId.value = first.modelId
    if (first.sizes?.length) size.value = first.sizes[0]
    if (first.resolutions?.length) resolution.value = first.resolutions[0]
    if (first.durations?.length) duration.value = first.durations[0]
    if (first.modes?.length) mode.value = first.modes[0]
  } else {
    providerId.value = ''
    modelId.value = ''
  }
  estimate.value = null
}

async function doEstimate() {
  if (!current.value || !model.value) return
  estimating.value = true
  estimate.value = null
  try {
    const result = await api.post<any>('/catalog/price', {
      projectId: current.value.publicId,
      mediaType: mediaType.value,
      providerId: providerId.value,
      modelId: modelId.value,
      size: size.value,
      resolution: resolution.value,
      ratio: ratio.value,
      duration: duration.value
    })
    estimate.value = {
      points: result.estimatePoints,
      note: result.note,
      adjusted: result.durationAdjusted
    }
  } catch (e: any) {
    error.value = e instanceof ApiError ? e.message : String(e?.message || e)
  } finally {
    estimating.value = false
  }
}

async function doSubmit() {
  if (!current.value || !selectedNode.value || !model.value || !estimate.value) return
  busy.value = true
  error.value = ''
  try {
    const task = await api.post<Task>(`/projects/${current.value.publicId}/generations`, {
      nodeId: selectedNode.value.nodeId,
      mediaType: mediaType.value,
      providerId: providerId.value,
      modelId: modelId.value,
      prompt: prompt.value,
      size: size.value,
      ratio: ratio.value,
      resolution: resolution.value,
      duration: duration.value,
      mode: mode.value,
      images: refs.value,
      videos: [],
      audios: [],
      confirmed: true,
      confirmedDuration: true
    })
    notice.value = `已提交：${task.taskId.slice(-6)}`
    estimate.value = null
    await refreshTasks()
  } catch (e: any) {
    if (e instanceof ApiError && e.code === 'DURATION_NOT_ALLOWED') {
      const normalized = e.detail?.normalizedDuration
      if (confirm(`${e.message}\n\n按 ${normalized} 秒重新估价？`)) {
        duration.value = normalized ?? duration.value
        await doEstimate()
      }
    } else {
      error.value = e instanceof ApiError ? e.message : String(e?.message || e)
    }
  } finally {
    busy.value = false
  }
}

async function refreshTasks() {
  const page = await guard(() => api.get<any>('/generations?page=1&pageSize=80'))
  if (page?.items) tasks.value = page.items
}

async function cancel(task: Task) {
  try {
    await api.post(`/generations/${task.taskId}/cancel`)
    await refreshTasks()
  } catch (e: any) {
    error.value = e instanceof ApiError ? e.message : String(e?.message || e)
  }
}

async function recheck(task: Task) {
  try {
    const updated = await api.post<Task>(`/generations/${task.taskId}/recheck`)
    notice.value = `已核对：${stateLabel(updated.state)}`
    await refreshTasks()
  } catch (e: any) {
    error.value = e instanceof ApiError ? e.message : String(e?.message || e)
  }
}

function selectNode(n: CanvasItem) {
  selectedNode.value = n
  historyNodeId.value = null
  estimate.value = null
}

function isImageNode(n: CanvasItem) {
  return n.type === 'remote-imageGenerationNode'
}

function fileUrl(path: string) {
  if (!current.value) return ''
  return `/api/projects/${current.value.publicId}/files/download?path=${encodeURIComponent(path)}`
}

function onImgError(path: string) {
  broken.value = { ...broken.value, [path]: true }
}

async function onUpload(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file || !current.value) return
  if (refs.value.length >= 4) {
    error.value = '参考图最多 4 张'
    return
  }
  uploading.value = true
  error.value = ''
  try {
    const uploaded = await api.upload<{ path: string }>(`/projects/${current.value.publicId}/files`, file)
    refs.value.push(uploaded.path)
  } catch (err: any) {
    error.value = err instanceof ApiError ? err.message : String(err?.message || err)
  } finally {
    uploading.value = false
  }
}

async function removeProject(p: Project) {
  if (!confirm(`删除项目「${p.name}」？进行中的任务会一并作废。`)) return
  try {
    await api.del(`/projects/${p.publicId}`)
  } catch (e: any) {
    if (e instanceof ApiError && e.code === 'PROJECT_HAS_ACTIVE_TASKS') {
      if (!confirm(`${e.message}\n\n仍要强制删除？`)) return
      await api.del(`/projects/${p.publicId}?force=true`)
    } else {
      error.value = e instanceof ApiError ? e.message : String(e?.message || e)
      return
    }
  }
  if (current.value?.publicId === p.publicId) current.value = null
  await loadProjects()
}

function thumbClass(task: Task | null) {
  if (!task) return 'empty'
  if (task.state === 'SUCCEEDED') return 'done'
  if (task.state === 'FAILED') return 'failed'
  if (task.state === 'INTERRUPTED') return 'interrupted'
  if (task.state === 'CANCELLED') return 'cancelled'
  return 'running'
}

watch(mediaType, async () => {
  selectedNode.value = nodes.value.find((n) => n.type === expectedNodeType()) || null
  estimate.value = null
  await loadModels()
})

watch([size, ratio, resolution, duration, mode, modelId], () => {
  estimate.value = null
})

onMounted(async () => {
  await loadModels()
  await loadProjects()
  await refreshTasks()
  timer = window.setInterval(refreshTasks, 3000)
})

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <div class="studio">
    <aside class="panel sidebar">
      <div class="panel-title">项目</div>
      <div class="panel-body">
        <div class="row">
          <input v-model="newProjectName" placeholder="新项目名" @keyup.enter="createProject" />
          <button class="primary" :disabled="busy || !newProjectName.trim()" @click="createProject">建</button>
        </div>
        <ul class="project-list">
          <li
            v-for="p in projects"
            :key="p.publicId"
            :class="{ active: current?.publicId === p.publicId }"
            @click="selectProject(p)"
          >
            <div class="row-between">
              <div class="name">{{ p.name }}</div>
              <button class="icon" title="删除项目" @click.stop="removeProject(p)">×</button>
            </div>
            <div class="small muted">{{ p.ratio }} · {{ p.resolution }} · {{ p.nodeCount }} 张卡片</div>
          </li>
          <li v-if="!projects.length" class="empty">还没有项目</li>
        </ul>
      </div>
    </aside>

    <section class="main">
      <div v-if="error" class="error-box">{{ error }}</div>
      <div v-if="notice" class="notice">{{ notice }}</div>

      <div class="panel">
        <div class="panel-title">
          <span>项目画布</span>
          <span class="muted small">{{ nodes.length }} 张卡片 · {{ current ? current.name : '未选择项目' }}</span>
        </div>
        <div class="panel-body">
          <div class="card-grid">
            <div
              v-for="n in nodes"
              :key="n.nodeId"
              class="card"
              :class="{ active: selectedNode?.nodeId === n.nodeId }"
              @click="selectNode(n)"
            >
              <div class="card-head">
                <span class="card-title">{{ n.nodeId }}</span>
                <span class="tag" :class="stateTone(latestByNode.get(n.nodeId)?.state)">
                  {{ stateLabel(latestByNode.get(n.nodeId)?.state) }}
                </span>
              </div>

              <div class="thumb" :class="thumbClass(latestByNode.get(n.nodeId) || null)">
                <template v-if="!latestByNode.get(n.nodeId)">
                  <span class="thumb-hint">尚未生成</span>
                </template>
                <template v-else-if="latestByNode.get(n.nodeId)!.state === 'SUCCEEDED'">
                  <img
                    v-if="isImageNode(n) && latestByNode.get(n.nodeId)!.resultPath && !broken[latestByNode.get(n.nodeId)!.resultPath!]"
                    class="thumb-img"
                    :src="fileUrl(latestByNode.get(n.nodeId)!.resultPath!)"
                    :alt="n.nodeId"
                    @error="onImgError(latestByNode.get(n.nodeId)!.resultPath!)"
                  />
                  <template v-else>
                    <span class="thumb-badge">{{ mediaLabel(latestByNode.get(n.nodeId)!.mediaType) }}</span>
                    <span class="thumb-title">已生成</span>
                    <span class="thumb-path mono">{{ latestByNode.get(n.nodeId)!.resultPath }}</span>
                  </template>
                </template>
                <template v-else-if="latestByNode.get(n.nodeId)!.state === 'INTERRUPTED'">
                  <span class="thumb-title">需平台核对</span>
                  <span class="thumb-reason">{{ latestByNode.get(n.nodeId)!.errorMessage }}</span>
                  <button class="small" @click.stop="recheck(latestByNode.get(n.nodeId)!)">重新核对</button>
                </template>
                <template v-else-if="latestByNode.get(n.nodeId)!.state === 'FAILED'">
                  <span class="thumb-title">生成失败</span>
                  <span class="thumb-reason">{{ latestByNode.get(n.nodeId)!.errorMessage }}</span>
                </template>
                <template v-else>
                  <span class="thumb-title">生成中…</span>
                  <span class="shimmer"></span>
                </template>
              </div>

              <div class="card-foot">
                <span class="mono small muted">{{ n.outputDirectory }}</span>
              </div>

              <div class="card-actions">
                <button class="small" @click.stop="historyNodeId = n.nodeId">历史</button>
                <button class="small danger" @click.stop="removeNode(n.nodeId)">删除</button>
              </div>
            </div>

            <button class="card add-card" :disabled="!current" @click="addNode('image')">
              <span class="plus">+</span>
              <span>图片卡片</span>
            </button>
            <button class="card add-card" :disabled="!current" @click="addNode('video')">
              <span class="plus">+</span>
              <span>视频卡片</span>
            </button>
          </div>
        </div>
      </div>

      <div class="panel" v-if="selectedNode">
        <div class="panel-title">
          <span>编辑 · {{ selectedNode.nodeId }}</span>
          <span class="muted small">先估价，再生成</span>
        </div>
        <div class="panel-body">
          <div class="grid-3" style="margin-bottom: 12px">
            <div>
              <label>类型</label>
              <select v-model="mediaType">
                <option value="image">图片</option>
                <option value="video">视频</option>
              </select>
            </div>
            <div>
              <label>模型</label>
              <select v-model="modelId">
                <option v-for="m in models" :key="m.modelId" :value="m.modelId">
                  {{ modelLabel(m.modelId) }}
                </option>
              </select>
            </div>
            <div>
              <label>卡片</label>
              <select :value="selectedNode.nodeId" @change="selectNode(nodes.find((n) => n.nodeId === ($event.target as HTMLSelectElement).value)!)">
                <option
                  v-for="n in nodes.filter((x) => x.type === expectedNodeType())"
                  :key="n.nodeId"
                  :value="n.nodeId"
                >
                  {{ n.nodeId }}
                </option>
              </select>
            </div>
          </div>

          <div class="grid-3" style="margin-bottom: 12px">
            <div v-if="mediaType === 'image'">
              <label>尺寸</label>
              <select v-model="size">
                <option v-for="s in model?.sizes || ['1K']" :key="s" :value="s">{{ s }}</option>
              </select>
            </div>
            <div v-else>
              <label>分辨率</label>
              <select v-model="resolution">
                <option v-for="r in model?.resolutions || ['480p']" :key="r" :value="r">{{ r }}</option>
              </select>
            </div>
            <div>
              <label>比例</label>
              <select v-model="ratio">
                <option v-for="r in model?.ratios || ['16:9']" :key="r" :value="r">{{ r }}</option>
              </select>
            </div>
            <div v-if="mediaType === 'video'">
              <label>时长（秒）</label>
              <select v-model.number="duration">
                <option v-for="d in model?.durations || [4]" :key="d" :value="d">{{ d }}</option>
              </select>
            </div>
            <div v-else>
              <label>&nbsp;</label>
              <div class="muted small" style="padding-top: 8px">图片按张计费</div>
            </div>
          </div>

          <div v-if="mediaType === 'video'" style="margin-bottom: 12px">
            <label>模式</label>
            <select v-model="mode">
              <option v-for="m in model?.modes || ['text']" :key="m" :value="m">{{ m }}</option>
            </select>
          </div>

          <div style="margin-bottom: 12px">
            <label>画面描述</label>
            <textarea v-model="prompt" placeholder="例：秋天的太行山，金色杨树林，清晨薄雾" />
          </div>

          <div style="margin-bottom: 12px">
            <label>参考图（可选，最多 4 张）</label>
            <div class="refs">
              <div v-for="(r, i) in refs" :key="r" class="ref">
                <img :src="fileUrl(r)" :alt="r" />
                <button class="ref-remove" title="移除" @click="refs.splice(i, 1)">×</button>
              </div>
              <label v-if="refs.length < 4" class="ref ref-add">
                <input type="file" accept="image/*" hidden @change="onUpload" />
                <span>{{ uploading ? '…' : '+' }}</span>
              </label>
            </div>
          </div>

          <div class="estimate-bar">
            <button class="primary" :disabled="!canEstimate || estimating" @click="doEstimate">
              {{ estimating ? '估价中…' : '获取估价' }}
            </button>
            <div v-if="estimate" class="estimate-value">
              <span class="amount">{{ estimate.points }}</span>
              <span class="muted small"> 积分</span>
              <span v-if="estimate.note" class="muted small"> · {{ estimate.note }}</span>
            </div>
            <div v-else class="muted small">先估价，确认后再生成</div>
            <button v-if="estimate" class="primary confirm" :disabled="!canSubmit" @click="doSubmit">
              {{ busy ? '提交中…' : '确认生成' }}
            </button>
          </div>
        </div>
      </div>

      <div class="panel" v-if="historyNode">
        <div class="panel-title">
          <span>卡片历史 · {{ historyNode.nodeId }}</span>
          <button class="ghost small" @click="historyNodeId = null">收起</button>
        </div>
        <div class="panel-body">
          <div v-if="!historyTasks.length" class="empty">这张卡片还没有生成记录</div>
          <table v-else class="table">
            <thead>
              <tr><th>任务</th><th>类型</th><th>状态</th><th>花费(积分)</th><th>产物 / 原因</th><th>操作</th></tr>
            </thead>
            <tbody>
              <tr v-for="t in historyTasks" :key="t.taskId">
                <td class="mono">{{ t.taskId.slice(-6) }}</td>
                <td>{{ mediaLabel(t.mediaType) }}</td>
                <td><span class="tag" :class="stateTone(t.state)">{{ stateLabel(t.state) }}</span></td>
                <td>{{ points(t.costMp) }}</td>
                <td class="mono small">{{ t.resultPath || t.errorMessage || '-' }}</td>
                <td>
                  <button
                    v-if="!['SUCCEEDED', 'FAILED', 'CANCELLED', 'INTERRUPTED'].includes(t.state)"
                    class="small danger"
                    @click="cancel(t)"
                  >
                    取消
                  </button>
                  <button v-else-if="t.state === 'INTERRUPTED'" class="small" @click="recheck(t)">核对</button>
                  <span v-else class="muted small">-</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.studio {
  display: grid;
  grid-template-columns: 260px 1fr;
  gap: 14px;
  padding: 14px;
  align-items: start;
}

.sidebar {
  position: sticky;
  top: 70px;
}

.main {
  display: flex;
  flex-direction: column;
  gap: 14px;
  min-width: 0;
}

.project-list {
  list-style: none;
  margin: 12px 0 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: calc(100vh - 200px);
  overflow: auto;
}

.project-list li {
  padding: 9px 10px;
  border-radius: 8px;
  border: 1px solid transparent;
  cursor: pointer;
}

.project-list li:hover {
  background: var(--panel-2);
}

.project-list li.active {
  border-color: var(--brand);
  background: rgba(91, 140, 255, 0.1);
}

.project-list .name {
  font-weight: 600;
  margin-bottom: 3px;
}

.card-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 12px;
}

.card {
  display: flex;
  flex-direction: column;
  background: var(--panel-2);
  border: 1px solid var(--line);
  border-radius: 12px;
  overflow: hidden;
  cursor: pointer;
  transition: border-color 0.15s ease, transform 0.15s ease;
}

.card:hover {
  border-color: #3b4455;
}

.card.active {
  border-color: var(--brand);
  box-shadow: 0 0 0 2px rgba(91, 140, 255, 0.15);
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 9px 10px;
  border-bottom: 1px solid var(--line);
}

.card-title {
  font-family: ui-monospace, Consolas, monospace;
  font-size: 12px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.thumb {
  position: relative;
  height: 132px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  padding: 10px;
  text-align: center;
  background: #0f1218;
  overflow: hidden;
}

.thumb.empty {
  background: repeating-linear-gradient(45deg, #12151c, #12151c 8px, #141821 8px, #141821 16px);
  color: var(--muted);
}

.thumb.done {
  background: linear-gradient(135deg, rgba(91, 140, 255, 0.18), rgba(124, 92, 255, 0.18));
}

.thumb.failed {
  background: rgba(239, 83, 80, 0.12);
}

.thumb.interrupted {
  background: rgba(240, 180, 41, 0.12);
}

.thumb.cancelled {
  background: rgba(154, 163, 178, 0.1);
}

.thumb.running {
  background: linear-gradient(135deg, rgba(53, 196, 138, 0.14), rgba(91, 140, 255, 0.12));
}

.thumb-title {
  font-weight: 600;
  font-size: 13px;
}

.thumb-hint {
  font-size: 12px;
}

.thumb-badge {
  position: absolute;
  top: 8px;
  left: 8px;
  font-size: 11px;
  padding: 1px 7px;
  border-radius: 999px;
  background: rgba(15, 17, 21, 0.7);
  border: 1px solid var(--line);
}

.thumb-path {
  font-size: 10px;
  color: var(--muted);
  word-break: break-all;
  max-height: 30px;
  overflow: hidden;
}

.thumb-img {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.refs {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.ref {
  position: relative;
  width: 84px;
  height: 84px;
  border-radius: 8px;
  overflow: hidden;
  border: 1px solid var(--line);
  background: var(--panel);
}

.ref img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.ref-remove {
  position: absolute;
  top: 2px;
  right: 2px;
  width: 20px;
  height: 20px;
  padding: 0;
  line-height: 1;
  border-radius: 50%;
  background: rgba(15, 17, 21, 0.75);
}

.ref-add {
  display: flex;
  align-items: center;
  justify-content: center;
  border-style: dashed;
  cursor: pointer;
  color: var(--muted);
  font-size: 22px;
}

.ref-add:hover {
  color: var(--text);
  border-color: var(--brand);
}

.row-between {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.icon {
  padding: 0 6px;
  line-height: 18px;
  height: 20px;
  background: transparent;
  border: none;
  color: var(--muted);
  font-size: 16px;
}

.icon:hover {
  color: var(--err);
}

.thumb-reason {
  font-size: 11px;
  color: #ffb4b2;
  max-height: 32px;
  overflow: hidden;
}

.shimmer {
  position: absolute;
  inset: 0;
  background: linear-gradient(90deg, transparent, rgba(255, 255, 255, 0.06), transparent);
  animation: slide 1.4s infinite;
}

@keyframes slide {
  from {
    transform: translateX(-100%);
  }
  to {
    transform: translateX(100%);
  }
}

.card-foot {
  padding: 7px 10px;
  border-top: 1px solid var(--line);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.card-actions {
  display: flex;
  gap: 6px;
  padding: 8px 10px 10px;
}

.card-actions button {
  flex: 1;
}

.add-card {
  align-items: center;
  justify-content: center;
  gap: 6px;
  min-height: 220px;
  background: transparent;
  border-style: dashed;
  color: var(--muted);
}

.add-card:hover:not(:disabled) {
  color: var(--text);
  border-color: var(--brand);
}

.add-card .plus {
  font-size: 26px;
  line-height: 1;
}

.estimate-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  padding: 12px;
  border-radius: 10px;
  background: var(--panel-2);
  border: 1px solid var(--line);
}

.estimate-value .amount {
  font-size: 20px;
  font-weight: 700;
  color: var(--brand);
}

.confirm {
  margin-left: auto;
}

.table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}

.table th,
.table td {
  text-align: left;
  padding: 8px 6px;
  border-bottom: 1px solid var(--line);
}

.table th {
  color: var(--muted);
  font-weight: 500;
  font-size: 12px;
}

.mono {
  font-family: ui-monospace, Consolas, monospace;
}

.small {
  font-size: 12px;
}

.notice {
  padding: 9px 12px;
  border-radius: 8px;
  background: rgba(53, 196, 138, 0.1);
  border: 1px solid rgba(53, 196, 138, 0.3);
  color: #9ff0c9;
  font-size: 13px;
}

@media (max-width: 900px) {
  .studio {
    grid-template-columns: 1fr;
  }
  .sidebar {
    position: static;
  }
}
</style>
