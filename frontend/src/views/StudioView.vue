<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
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
  prompt?: string
  priceEstimateMp?: string
  costMp?: string
  resultPath?: string
  errorMessage?: string
  createdAt: string
}

const CARD_W = 240
const CARD_H = 210

const projects = ref<Project[]>([])
const current = ref<Project | null>(null)
const nodes = ref<CanvasItem[]>([])
const selectedNode = ref<CanvasItem | null>(null)
const models = ref<Model[]>([])
const tasks = ref<Task[]>([])
const error = ref('')
const busy = ref(false)
const newProjectName = ref('')
const historyNodeId = ref<string | null>(null)

const canvasEl = ref<HTMLElement | null>(null)
const view = reactive({ x: 0, y: 0, zoom: 1 })

const mediaType = ref<'image' | 'video'>('image')
const providerId = ref('')
const modelId = ref('')
const prompt = ref('')
const size = ref('1K')
const ratio = ref('16:9')
const resolution = ref('480p')
const duration = ref(4)
const mode = ref('text')
const estimate = ref<string | null>(null)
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
const historyNode = computed(() => nodes.value.find((n) => n.nodeId === historyNodeId.value) || null)
const historyTasks = computed(() =>
  historyNodeId.value ? projectTasks.value.filter((t) => t.nodeId === historyNodeId.value) : []
)
const canGenerate = computed(
  () => !!current.value && !!selectedNode.value && !!model.value && !!prompt.value.trim() && !busy.value
)
const worldStyle = computed(() => ({
  transform: `translate(${view.x}px, ${view.y}px) scale(${view.zoom})`
}))

let timer: number | undefined
let vpTimer: number | undefined
let pan: { sx: number; sy: number; ox: number; oy: number } | null = null
let drag: { node: CanvasItem; sx: number; sy: number; ox: number; oy: number; moved: boolean } | null = null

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
    await loadProjects()
    await selectProject(created)
  }
}

async function selectProject(p: Project) {
  current.value = p
  selectedNode.value = null
  historyNodeId.value = null
  estimate.value = null
  const canvas = await guard(() =>
    api.get<{ nodes: CanvasItem[]; viewport: { x: number; y: number; zoom: number } }>(
      `/projects/${p.publicId}/canvas`
    )
  )
  if (canvas) {
    nodes.value = canvas.nodes || []
    view.x = canvas.viewport?.x ?? 0
    view.y = canvas.viewport?.y ?? 0
    view.zoom = canvas.viewport?.zoom ?? 1
    selectedNode.value = nodes.value.find((n) => n.type === expectedNodeType()) || nodes.value[0] || null
    const isDefaultView = view.x === 0 && view.y === 0 && view.zoom === 1
    if (isDefaultView) {
      await nextTick()
      fitAll()
    }
    await refreshEstimate()
  }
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
  }
}

async function removeNode(nodeId: string) {
  if (!current.value) return
  if (!confirm(`删除节点 ${nodeId}？历史任务记录会保留。`)) return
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
  await refreshEstimate()
}

async function refreshEstimate() {
  if (!current.value || !model.value) {
    estimate.value = null
    return
  }
  estimating.value = true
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
    estimate.value = result.estimatePoints
  } catch {
    estimate.value = null
  } finally {
    estimating.value = false
  }
}

async function generate() {
  if (!canGenerate.value) return
  if (estimate.value && Number(estimate.value) >= 1000) {
    if (!confirm(`本次预估 ${estimate.value} 积分，确认生成？`)) return
  }
  busy.value = true
  error.value = ''
  try {
    await api.post<Task>(`/projects/${current.value!.publicId}/generations`, {
      nodeId: selectedNode.value!.nodeId,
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
    await refreshTasks()
  } catch (e: any) {
    if (e instanceof ApiError && e.code === 'DURATION_NOT_ALLOWED') {
      const normalized = e.detail?.normalizedDuration
      if (confirm(`${e.message}\n\n按 ${normalized} 秒重试？`)) {
        duration.value = normalized ?? duration.value
        busy.value = false
        await refreshEstimate()
        return generate()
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

// ---------------------------------------------------------------- canvas

function onCanvasDown(e: MouseEvent) {
  const target = e.target as HTMLElement
  if (target.closest('.node-card') || target.closest('.canvas-bar')) return
  pan = { sx: e.clientX, sy: e.clientY, ox: view.x, oy: view.y }
  window.addEventListener('mousemove', onPanMove)
  window.addEventListener('mouseup', onPanUp)
}

function onPanMove(e: MouseEvent) {
  if (!pan) return
  view.x = pan.ox + (e.clientX - pan.sx)
  view.y = pan.oy + (e.clientY - pan.sy)
}

function onPanUp() {
  pan = null
  window.removeEventListener('mousemove', onPanMove)
  window.removeEventListener('mouseup', onPanUp)
  scheduleViewportSave()
}

function onWheel(e: WheelEvent) {
  if (!canvasEl.value) return
  const rect = canvasEl.value.getBoundingClientRect()
  const mx = e.clientX - rect.left
  const my = e.clientY - rect.top
  const factor = e.deltaY < 0 ? 1.1 : 0.9
  const next = Math.min(2, Math.max(0.3, view.zoom * factor))
  const k = next / view.zoom
  view.x = mx - (mx - view.x) * k
  view.y = my - (my - view.y) * k
  view.zoom = next
  scheduleViewportSave()
}

function zoomBy(factor: number) {
  if (!canvasEl.value) return
  const rect = canvasEl.value.getBoundingClientRect()
  const mx = rect.width / 2
  const my = rect.height / 2
  const next = Math.min(2, Math.max(0.3, view.zoom * factor))
  const k = next / view.zoom
  view.x = mx - (mx - view.x) * k
  view.y = my - (my - view.y) * k
  view.zoom = next
  scheduleViewportSave()
}

function fitAll() {
  if (!canvasEl.value) return
  const rect = canvasEl.value.getBoundingClientRect()
  if (!nodes.value.length) {
    view.x = rect.width / 2 - CARD_W / 2
    view.y = rect.height / 2 - CARD_H / 2
    view.zoom = 1
    scheduleViewportSave()
    return
  }
  const minX = Math.min(...nodes.value.map((n) => n.x))
  const minY = Math.min(...nodes.value.map((n) => n.y))
  const maxX = Math.max(...nodes.value.map((n) => n.x + CARD_W))
  const maxY = Math.max(...nodes.value.map((n) => n.y + CARD_H))
  const pad = 48
  const zoom = Math.min(2, Math.max(0.3, Math.min(
    (rect.width - pad * 2) / Math.max(1, maxX - minX),
    (rect.height - pad * 2) / Math.max(1, maxY - minY)
  )))
  view.zoom = zoom
  view.x = (rect.width - (maxX - minX) * zoom) / 2 - minX * zoom
  view.y = (rect.height - (maxY - minY) * zoom) / 2 - minY * zoom
  scheduleViewportSave()
}

function onNodeDown(e: MouseEvent, n: CanvasItem) {
  if ((e.target as HTMLElement).closest('button')) return
  e.stopPropagation()
  drag = { node: n, sx: e.clientX, sy: e.clientY, ox: n.x, oy: n.y, moved: false }
  window.addEventListener('mousemove', onNodeMove)
  window.addEventListener('mouseup', onNodeUp)
}

function onNodeMove(e: MouseEvent) {
  if (!drag) return
  const dx = (e.clientX - drag.sx) / view.zoom
  const dy = (e.clientY - drag.sy) / view.zoom
  if (Math.abs(dx) > 2 || Math.abs(dy) > 2) drag.moved = true
  drag.node.x = Math.round(drag.ox + dx)
  drag.node.y = Math.round(drag.oy + dy)
}

async function onNodeUp() {
  const d = drag
  drag = null
  window.removeEventListener('mousemove', onNodeMove)
  window.removeEventListener('mouseup', onNodeUp)
  if (!d) return
  if (d.moved && current.value) {
    try {
      await api.put(`/projects/${current.value.publicId}/canvas/nodes/${d.node.nodeId}`, {
        x: d.node.x,
        y: d.node.y
      })
    } catch (e: any) {
      error.value = e instanceof ApiError ? e.message : String(e?.message || e)
    }
  } else if (!d.moved) {
    selectNode(d.node)
  }
}

function scheduleViewportSave() {
  if (vpTimer) window.clearTimeout(vpTimer)
  vpTimer = window.setTimeout(saveViewport, 600)
}

async function saveViewport() {
  if (!current.value) return
  try {
    await api.put(`/projects/${current.value.publicId}/canvas/viewport`, {
      x: view.x,
      y: view.y,
      zoom: view.zoom
    })
  } catch {
    /* 视口保存失败不打扰用户 */
  }
}

function selectNode(n: CanvasItem) {
  selectedNode.value = n
  historyNodeId.value = null
}

function nodeStyle(n: CanvasItem) {
  return { width: CARD_W + 'px', height: CARD_H + 'px', transform: `translate(${n.x}px, ${n.y}px)` }
}

function isImageNode(n: CanvasItem) {
  return n.type === 'remote-imageGenerationNode'
}

function latestOf(n: CanvasItem) {
  return latestByNode.value.get(n.nodeId) || null
}

function renderable(task: Task | null) {
  const path = task?.resultPath
  if (!path) return false
  if (!/\.(png|jpe?g|gif)$/i.test(path)) return false
  return !broken.value[path]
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
  try {
    const uploaded = await api.upload<{ path: string }>(`/projects/${current.value.publicId}/files`, file)
    refs.value.push(uploaded.path)
  } catch (err: any) {
    error.value = err instanceof ApiError ? err.message : String(err?.message || err)
  } finally {
    uploading.value = false
  }
}

async function cancelTask(t: Task) {
  try {
    await api.post(`/generations/${t.taskId}/cancel`)
    await refreshTasks()
  } catch (e: any) {
    error.value = e instanceof ApiError ? e.message : String(e?.message || e)
  }
}

async function recheck(t: Task) {
  try {
    await api.post(`/generations/${t.taskId}/recheck`)
    await refreshTasks()
  } catch (e: any) {
    error.value = e instanceof ApiError ? e.message : String(e?.message || e)
  }
}

function onKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape') historyNodeId.value = null
  if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') generate()
}

watch(mediaType, async () => {
  selectedNode.value = nodes.value.find((n) => n.type === expectedNodeType()) || null
  await loadModels()
})

watch([modelId, size, ratio, resolution, duration], () => {
  refreshEstimate()
})

onMounted(async () => {
  await loadModels()
  await loadProjects()
  await refreshTasks()
  timer = window.setInterval(refreshTasks, 3000)
  window.addEventListener('keydown', onKeydown)
})

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
  if (vpTimer) window.clearTimeout(vpTimer)
  window.removeEventListener('keydown', onKeydown)
  window.removeEventListener('mousemove', onPanMove)
  window.removeEventListener('mouseup', onPanUp)
  window.removeEventListener('mousemove', onNodeMove)
  window.removeEventListener('mouseup', onNodeUp)
})
</script>

<template>
  <div class="studio">
    <aside class="rail">
      <div class="rail-head">
        <span>项目</span>
        <button class="icon" title="新建项目" @click="newProjectName = newProjectName || ' '">+</button>
      </div>
      <div class="rail-new">
        <input v-model="newProjectName" placeholder="项目名，回车创建" @keyup.enter="createProject" />
      </div>
      <ul class="project-list">
        <li
          v-for="p in projects"
          :key="p.publicId"
          :class="{ active: current?.publicId === p.publicId }"
          @click="selectProject(p)"
        >
          <span class="p-name">{{ p.name }}</span>
          <span class="p-meta">{{ p.nodeCount }} 节点</span>
        </li>
        <li v-if="!projects.length" class="empty">还没有项目</li>
      </ul>
    </aside>

    <main class="canvas-wrap">
      <div class="canvas-bar">
        <strong>{{ current?.name || '未选择项目' }}</strong>
        <span class="muted small">{{ nodes.length }} 个节点</span>
        <span class="spacer"></span>
        <button class="btn-ghost" @click="zoomBy(1.2)" title="放大">+</button>
        <span class="zoom">{{ Math.round(view.zoom * 100) }}%</span>
        <button class="btn-ghost" @click="zoomBy(0.8)" title="缩小">−</button>
        <button class="btn-ghost" @click="fitAll">适应</button>
        <button class="btn-ghost" @click="addNode('image')">+ 图片节点</button>
        <button class="btn-ghost" @click="addNode('video')">+ 视频节点</button>
      </div>

      <div ref="canvasEl" class="canvas" @mousedown="onCanvasDown" @wheel.prevent="onWheel">
        <div class="world" :style="worldStyle">
          <article
            v-for="n in nodes"
            :key="n.nodeId"
            class="node-card"
            :class="{ active: selectedNode?.nodeId === n.nodeId, dragging: drag?.node.nodeId === n.nodeId }"
            :style="nodeStyle(n)"
            @mousedown="onNodeDown($event, n)"
          >
            <header class="node-head">
              <span class="node-id">{{ n.nodeId }}</span>
              <span class="dot" :class="stateTone(latestByNode.get(n.nodeId)?.state)"></span>
              <span class="node-state">{{ stateLabel(latestByNode.get(n.nodeId)?.state) }}</span>
              <button class="icon danger" title="删除" @click.stop="removeNode(n.nodeId)">×</button>
            </header>

            <div class="node-thumb" :class="stateTone(latestOf(n)?.state)">
              <img
                v-if="latestOf(n)?.state === 'SUCCEEDED' && renderable(latestOf(n))"
                :src="fileUrl(latestOf(n)!.resultPath!)"
                :alt="n.nodeId"
                @error="onImgError(latestOf(n)!.resultPath!)"
              />
              <span v-else class="thumb-hint">{{ stateLabel(latestOf(n)?.state) }}</span>
              <span v-if="latestOf(n)?.resultPath?.endsWith('.gif')" class="thumb-tag">模拟动画</span>
            </div>

            <footer class="node-foot">
              <div class="node-prompt">{{ latestByNode.get(n.nodeId)?.prompt || '暂无描述' }}</div>
              <div class="node-actions">
                <button class="link" @click.stop="historyNodeId = n.nodeId">历史</button>
                <button class="link" @click.stop="selectNode(n); historyNodeId = null">编辑</button>
              </div>
            </footer>
          </article>
        </div>

        <div v-if="!nodes.length" class="canvas-empty">
          画布还是空的，用右上角「+ 图片节点」开始
        </div>
      </div>
    </main>

    <aside class="editor">
      <template v-if="!historyNode">
        <div class="editor-head">
          <span>编辑</span>
          <span class="muted small">{{ selectedNode?.nodeId || '未选择节点' }}</span>
        </div>

        <div v-if="error" class="alert error">{{ error }}</div>

        <div class="field">
          <label>类型</label>
          <select v-model="mediaType">
            <option value="image">图片</option>
            <option value="video">视频</option>
          </select>
        </div>

        <div class="field">
          <label>模型</label>
          <select v-model="modelId">
            <option v-for="m in models" :key="m.modelId" :value="m.modelId">{{ modelLabel(m.modelId) }}</option>
          </select>
        </div>

        <div class="field-row">
          <div class="field" v-if="mediaType === 'image'">
            <label>尺寸</label>
            <select v-model="size">
              <option v-for="s in model?.sizes || ['1K']" :key="s" :value="s">{{ s }}</option>
            </select>
          </div>
          <div class="field" v-else>
            <label>分辨率</label>
            <select v-model="resolution">
              <option v-for="r in model?.resolutions || ['480p']" :key="r" :value="r">{{ r }}</option>
            </select>
          </div>
          <div class="field">
            <label>比例</label>
            <select v-model="ratio">
              <option v-for="r in model?.ratios || ['16:9']" :key="r" :value="r">{{ r }}</option>
            </select>
          </div>
        </div>

        <div class="field-row" v-if="mediaType === 'video'">
          <div class="field">
            <label>时长（秒）</label>
            <select v-model.number="duration">
              <option v-for="d in model?.durations || [4]" :key="d" :value="d">{{ d }}</option>
            </select>
          </div>
          <div class="field">
            <label>模式</label>
            <select v-model="mode">
              <option v-for="m in model?.modes || ['text']" :key="m" :value="m">{{ m }}</option>
            </select>
          </div>
        </div>

        <div class="field">
          <label>画面描述</label>
          <textarea v-model="prompt" rows="4" placeholder="例：秋天的太行山，金色杨树林，清晨薄雾" />
        </div>

        <div class="field">
          <label>参考图（最多 4 张）</label>
          <div class="refs">
            <div v-for="(r, i) in refs" :key="r" class="ref">
              <img :src="fileUrl(r)" :alt="r" />
              <button class="ref-x" @click="refs.splice(i, 1)">×</button>
            </div>
            <label v-if="refs.length < 4" class="ref ref-add">
              <input type="file" accept="image/*" hidden @change="onUpload" />
              {{ uploading ? '…' : '+' }}
            </label>
          </div>
        </div>

        <button class="primary block" :disabled="!canGenerate" @click="generate">
          {{ busy ? '提交中…' : estimating ? '估价中…' : estimate ? `生成 · ${estimate} 积分` : '生成' }}
        </button>
        <p class="hint">Ctrl + Enter 生成 · Esc 关闭历史</p>
      </template>

      <template v-else>
        <div class="editor-head">
          <span>历史 · {{ historyNode.nodeId }}</span>
          <button class="link" @click="historyNodeId = null">返回</button>
        </div>
        <div v-if="!historyTasks.length" class="empty">该节点还没有生成记录</div>
        <ul v-else class="history">
          <li v-for="t in historyTasks" :key="t.taskId">
            <div class="h-row">
              <span class="tag" :class="stateTone(t.state)">{{ stateLabel(t.state) }}</span>
              <span class="muted small">{{ mediaLabel(t.mediaType) }}</span>
              <span class="spacer"></span>
              <span class="mono small">{{ points(t.costMp) }} 积分</span>
            </div>
            <div class="h-prompt">{{ t.prompt || '—' }}</div>
            <div class="h-meta mono">{{ t.resultPath || t.errorMessage || '-' }}</div>
            <div class="h-actions">
              <button
                v-if="!['SUCCEEDED', 'FAILED', 'CANCELLED', 'INTERRUPTED'].includes(t.state)"
                class="link danger"
                @click="cancelTask(t)"
              >
                取消
              </button>
              <button v-else-if="t.state === 'INTERRUPTED'" class="link" @click="recheck(t)">核对</button>
            </div>
          </li>
        </ul>
      </template>
    </aside>
  </div>
</template>

<style scoped>
.studio {
  display: grid;
  grid-template-columns: 220px minmax(0, 1fr) 320px;
  height: calc(100vh - 52px);
}

.rail {
  border-right: 1px solid var(--line);
  background: var(--surface);
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.rail-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 14px 8px;
  font-weight: 600;
  font-size: 13px;
}

.rail-new {
  padding: 0 12px 8px;
}

.rail-new input {
  width: 100%;
}

.project-list {
  list-style: none;
  margin: 0;
  padding: 4px 8px 12px;
  overflow: auto;
  flex: 1;
}

.project-list li {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 7px 8px;
  border-radius: 6px;
  cursor: pointer;
  font-size: 13px;
}

.project-list li:hover {
  background: var(--surface-hover);
}

.project-list li.active {
  background: var(--accent-weak);
  color: var(--accent-strong);
}

.p-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.p-meta {
  font-size: 11px;
  color: var(--muted);
  flex: none;
}

.canvas-wrap {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  background: var(--canvas-bg);
}

.canvas-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  border-bottom: 1px solid var(--line);
  background: var(--surface);
  font-size: 13px;
}

.spacer {
  flex: 1;
}

.zoom {
  font-size: 12px;
  color: var(--muted);
  min-width: 40px;
  text-align: center;
}

.canvas {
  position: relative;
  flex: 1;
  overflow: hidden;
  cursor: grab;
  background-image: radial-gradient(var(--dot) 1px, transparent 1px);
  background-size: 16px 16px;
}

.canvas:active {
  cursor: grabbing;
}

.world {
  position: absolute;
  top: 0;
  left: 0;
  transform-origin: 0 0;
}

.node-card {
  position: absolute;
  top: 0;
  left: 0;
  display: flex;
  flex-direction: column;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: 8px;
  box-shadow: 0 1px 2px rgba(16, 24, 40, 0.06);
  user-select: none;
}

.node-card.active {
  border-color: var(--accent);
  box-shadow: 0 0 0 2px var(--accent-weak);
}

.node-card.dragging {
  box-shadow: 0 6px 16px rgba(16, 24, 40, 0.16);
}

.node-head {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 7px 8px;
  border-bottom: 1px solid var(--line);
  font-size: 12px;
}

.node-id {
  font-family: ui-monospace, Consolas, monospace;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.node-state {
  color: var(--muted);
  font-size: 11px;
}

.dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--muted);
  flex: none;
}

.dot.ok {
  background: var(--ok);
}

.dot.err {
  background: var(--err);
}

.dot.warn {
  background: var(--warn);
}

.node-head .icon {
  margin-left: auto;
}

.node-thumb {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  background: var(--surface-hover);
  color: var(--muted);
  font-size: 12px;
}

.node-thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.thumb-hint {
  color: var(--muted);
}

.thumb-tag {
  position: absolute;
  right: 6px;
  bottom: 6px;
  padding: 1px 6px;
  border-radius: 999px;
  font-size: 10px;
  color: #fff;
  background: rgba(17, 24, 39, 0.55);
}

.node-foot {
  padding: 8px;
  border-top: 1px solid var(--line);
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.node-prompt {
  font-size: 12px;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.node-actions {
  display: flex;
  gap: 10px;
}

.link {
  background: none;
  border: none;
  padding: 0;
  color: var(--accent);
  font-size: 12px;
  cursor: pointer;
}

.link:hover {
  text-decoration: underline;
}

.link.danger {
  color: var(--err);
}

.canvas-empty {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  color: var(--muted);
  font-size: 13px;
  pointer-events: none;
}

.editor {
  border-left: 1px solid var(--line);
  background: var(--surface);
  padding: 14px;
  overflow: auto;
}

.editor-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
  font-size: 13px;
  margin-bottom: 14px;
}

.field {
  margin-bottom: 12px;
}

.field-row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.field-row .field {
  margin-bottom: 12px;
}

.primary.block {
  width: 100%;
  padding: 9px;
}

.hint {
  margin: 8px 0 0;
  font-size: 11px;
  color: var(--muted);
}

.alert.error {
  margin-bottom: 12px;
  padding: 8px 10px;
  border-radius: 6px;
  background: #fef2f2;
  border: 1px solid #fecaca;
  color: #b91c1c;
  font-size: 12px;
}

.refs {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.ref {
  position: relative;
  width: 64px;
  height: 64px;
  border-radius: 6px;
  overflow: hidden;
  border: 1px solid var(--line);
  background: var(--surface-hover);
}

.ref img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.ref-x {
  position: absolute;
  top: 0;
  right: 0;
  width: 18px;
  height: 18px;
  padding: 0;
  border: none;
  border-radius: 0 0 0 6px;
  background: rgba(0, 0, 0, 0.45);
  color: #fff;
  font-size: 12px;
  line-height: 1;
}

.ref-add {
  display: grid;
  place-items: center;
  border-style: dashed;
  color: var(--muted);
  font-size: 20px;
  cursor: pointer;
}

.history {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.history li {
  border: 1px solid var(--line);
  border-radius: 6px;
  padding: 9px 10px;
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.h-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.h-prompt {
  font-size: 12px;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.h-meta {
  font-size: 11px;
  color: var(--muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.h-actions {
  display: flex;
  gap: 10px;
}

.mono {
  font-family: ui-monospace, Consolas, monospace;
}

.small {
  font-size: 12px;
}

.tag {
  display: inline-block;
  padding: 1px 7px;
  border-radius: 999px;
  font-size: 11px;
  border: 1px solid var(--line);
  color: var(--muted);
}

.tag.ok {
  color: var(--ok);
  border-color: #bbf7d0;
  background: #f0fdf4;
}

.tag.err {
  color: var(--err);
  border-color: #fecaca;
  background: #fef2f2;
}

.tag.warn {
  color: var(--warn);
  border-color: #fde68a;
  background: #fffbeb;
}

@media (max-width: 1100px) {
  .studio {
    grid-template-columns: 180px minmax(0, 1fr) 280px;
  }
}
</style>
