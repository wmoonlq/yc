<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { api, ApiError } from '../api/http'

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

const mediaType = ref<'image' | 'video'>('image')
const providerId = ref('')
const modelId = ref('')
const prompt = ref('')
const size = ref('1K')
const ratio = ref('16:9')
const resolution = ref('480p')
const duration = ref(4)
const mode = ref('text')
const priceHint = ref('')

const model = computed(
  () => models.value.find((m) => m.providerId === providerId.value && m.modelId === modelId.value) || null
)
const projectTasks = computed(() =>
  tasks.value.filter((t) => !current.value || t.projectId === current.value.publicId).slice(0, 12)
)
const canSubmit = computed(() => !!current.value && !!selectedNode.value && !!model.value && !!prompt.value.trim())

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
    if (!current.value && list.length) {
      await selectProject(list[0])
    }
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
  const canvas = await guard(() => api.get<{ nodes: CanvasItem[] }>(`/projects/${p.publicId}/canvas`))
  nodes.value = canvas?.nodes || []
  const first = nodes.value.find((n) => n.type === (mediaType.value === 'image' ? 'remote-imageGenerationNode' : 'remote-videoGenerationNode'))
  selectedNode.value = first || null
}

async function addNode(type: 'image' | 'video') {
  if (!current.value) return
  const node = await guard(() => api.post<CanvasItem>(`/projects/${current.value!.publicId}/canvas/nodes`, { type }))
  if (node) {
    nodes.value.push(node)
    selectedNode.value = node
    notice.value = `已创建节点 ${node.nodeId}`
  }
}

async function removeNode(nodeId: string) {
  if (!current.value) return
  const ok = await guard(() => api.del(`/projects/${current.value!.publicId}/canvas/nodes/${nodeId}`))
  if (ok !== null || !error.value) {
    nodes.value = nodes.value.filter((n) => n.nodeId !== nodeId)
    if (selectedNode.value?.nodeId === nodeId) selectedNode.value = null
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
}

async function estimate() {
  if (!current.value || !model.value) return
  priceHint.value = ''
  const result = await guard(() =>
    api.post<any>('/catalog/price', {
      projectId: current.value!.publicId,
      mediaType: mediaType.value,
      providerId: providerId.value,
      modelId: modelId.value,
      size: size.value,
      resolution: resolution.value,
      ratio: ratio.value,
      duration: duration.value
    })
  )
  if (result) {
    priceHint.value = `预估 ${result.estimatePoints} 积分` + (result.durationAdjusted ? `（${result.note}）` : '')
  }
}

async function submit(extra: Record<string, any> = {}) {
  if (!current.value || !selectedNode.value || !model.value) return
  const body = {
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
    images: [],
    videos: [],
    audios: [],
    confirmed: false,
    confirmedDuration: false,
    ...extra
  }
  busy.value = true
  try {
    const task = await api.post<Task>(`/projects/${current.value.publicId}/generations`, body)
    notice.value = `任务已提交：${task.taskId}`
    priceHint.value = ''
    await refreshTasks()
  } catch (e: any) {
    if (e instanceof ApiError && e.code === 'CONFIRM_REQUIRED') {
      if (confirm(`${e.message}\n\n确认提交？`)) {
        busy.value = false
        return submit({ confirmed: true })
      }
    } else if (e instanceof ApiError && e.code === 'DURATION_NOT_ALLOWED') {
      const normalized = e.detail?.normalizedDuration
      if (confirm(`${e.message}\n\n确认按该时长提交？`)) {
        busy.value = false
        return submit({ duration: normalized ?? duration.value, confirmedDuration: true })
      }
    } else {
      error.value = e instanceof ApiError ? e.message : String(e?.message || e)
    }
  } finally {
    busy.value = false
  }
}

async function refreshTasks() {
  const page = await guard(() => api.get<any>('/generations?page=1&pageSize=50'))
  if (page?.items) tasks.value = page.items
}

watch(mediaType, async () => {
  selectedNode.value =
    nodes.value.find((n) => n.type === (mediaType.value === 'image' ? 'remote-imageGenerationNode' : 'remote-videoGenerationNode')) || null
  await loadModels()
  priceHint.value = ''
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

function stateClass(state: string) {
  if (state === 'SUCCEEDED') return 'ok'
  if (state === 'FAILED' || state === 'INTERRUPTED') return 'err'
  if (state === 'CANCELLED') return 'warn'
  return ''
}

function fmt(mp?: string) {
  if (!mp) return '-'
  return (Number(mp) / 1000).toFixed(3)
}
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
            <div class="name">{{ p.name }}</div>
            <div class="small muted">{{ p.ratio }} · {{ p.resolution }} · {{ p.nodeCount }} 节点</div>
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
          <span>画布节点</span>
          <span class="muted small">{{ current ? current.name : '未选择项目' }}</span>
        </div>
        <div class="panel-body">
          <div class="row" style="margin-bottom: 12px">
            <button :disabled="!current" @click="addNode('image')">+ 图片节点</button>
            <button :disabled="!current" @click="addNode('video')">+ 视频节点</button>
            <span class="muted small">节点是生成任务的落点，一节点同时只能跑一个任务</span>
          </div>
          <div class="node-grid">
            <div
              v-for="n in nodes"
              :key="n.nodeId"
              class="node"
              :class="{ active: selectedNode?.nodeId === n.nodeId }"
              @click="selectedNode = n"
            >
              <div class="node-id">{{ n.nodeId }}</div>
              <div class="small muted">{{ n.type.replace('remote-', '').replace('GenerationNode', '') }}</div>
              <div class="small muted">{{ n.outputDirectory }}</div>
              <button class="danger small" @click.stop="removeNode(n.nodeId)">删除</button>
            </div>
            <div v-if="!nodes.length" class="empty">先在左侧选项目，再建节点</div>
          </div>
        </div>
      </div>

      <div class="panel">
        <div class="panel-title">生成</div>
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
                <option v-for="m in models" :key="m.modelId" :value="m.modelId">{{ m.modelId }}</option>
              </select>
            </div>
            <div>
              <label>节点</label>
              <select v-model="selectedNode">
                <option :value="null">请选择</option>
                <option v-for="n in nodes.filter((x) => x.type === (mediaType === 'image' ? 'remote-imageGenerationNode' : 'remote-videoGenerationNode'))" :key="n.nodeId" :value="n">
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
            <label>提示词</label>
            <textarea v-model="prompt" placeholder="例：秋天的太行山，金色杨树林，清晨薄雾" />
          </div>

          <div class="row">
            <button class="ghost" :disabled="!current || !model" @click="estimate">预估价格</button>
            <button class="primary" :disabled="!canSubmit || busy" @click="submit()">
              {{ busy ? '提交中…' : '提交生成' }}
            </button>
            <span class="muted small">{{ priceHint }}</span>
          </div>
        </div>
      </div>

      <div class="panel">
        <div class="panel-title">
          <span>本项目任务</span>
          <span class="muted small">每 3 秒刷新</span>
        </div>
        <div class="panel-body">
          <div v-if="!projectTasks.length" class="empty">暂无任务</div>
          <table v-else class="table">
            <thead>
              <tr>
                <th>任务</th>
                <th>节点</th>
                <th>类型</th>
                <th>状态</th>
                <th>花费(积分)</th>
                <th>产物</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="t in projectTasks" :key="t.taskId">
                <td class="mono">{{ t.taskId.slice(-6) }}</td>
                <td>{{ t.nodeId }}</td>
                <td>{{ t.mediaType === 'image' ? '图片' : '视频' }}</td>
                <td><span class="tag" :class="stateClass(t.state)">{{ t.state }}</span></td>
                <td>{{ fmt(t.costMp) }}</td>
                <td class="mono small">{{ t.resultPath || t.errorMessage || '-' }}</td>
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

.node-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
  gap: 10px;
}

.node {
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 10px;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 5px;
  background: var(--panel-2);
}

.node.active {
  border-color: var(--brand);
  box-shadow: 0 0 0 2px rgba(91, 140, 255, 0.15);
}

.node-id {
  font-weight: 600;
  font-family: ui-monospace, Consolas, monospace;
}

.node button {
  align-self: flex-start;
  margin-top: 4px;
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

@media (max-width: 900px) {
  .studio {
    grid-template-columns: 1fr;
  }
  .sidebar {
    position: static;
  }
}
</style>
