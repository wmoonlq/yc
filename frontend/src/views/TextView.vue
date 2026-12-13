<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { api, ApiError } from '../api/http'
import { streamSse, type StreamEvent } from '../api/sse'

interface Project {
  publicId: string
  name: string
}
interface Model {
  providerId: string
  modelId: string
  capability: string
}

const projects = ref<Project[]>([])
const models = ref<Model[]>([])
const projectId = ref('')
const modelId = ref('')
const prompt = ref('把这句话扩写成画面描述：长治的秋天')
const systemPrompt = ref('你是一名广告导演。')
const output = ref('')
const status = ref<'idle' | 'streaming' | 'done' | 'error' | 'aborted'>('idle')
const error = ref('')
const requestId = ref('')
const resets = ref(0)
const chars = ref(0)

let controller: AbortController | null = null

const currentModel = computed(() => models.value.find((m) => m.modelId === modelId.value) || null)
const canRun = computed(() => !!projectId.value && !!modelId.value && !!prompt.value.trim() && status.value !== 'streaming')

async function load() {
  try {
    projects.value = await api.get<Project[]>('/projects')
    if (projects.value.length && !projectId.value) {
      projectId.value = projects.value[0].publicId
    }
    models.value = await api.get<Model[]>('/catalog/models?capability=text')
    if (models.value.length && !modelId.value) {
      modelId.value = models.value[0].modelId
    }
  } catch (e: any) {
    error.value = e instanceof ApiError ? e.message : String(e?.message || e)
  }
}

function handle(event: StreamEvent) {
  switch (event.type) {
    case 'text':
      output.value += event.delta || ''
      chars.value = output.value.length
      break
    case 'reset':
      // 上游换模型：清空已渲染内容，重新拼
      output.value = ''
      resets.value += 1
      chars.value = 0
      break
    case 'done':
      if (event.answer) {
        output.value = event.answer
      }
      requestId.value = event.requestId || requestId.value
      status.value = 'done'
      chars.value = output.value.length
      break
    case 'error':
      error.value = event.notice || '生成失败'
      status.value = 'error'
      break
  }
}

async function start() {
  if (!canRun.value) return
  error.value = ''
  output.value = ''
  requestId.value = ''
  resets.value = 0
  chars.value = 0
  status.value = 'streaming'
  controller = new AbortController()
  try {
    await streamSse(
      `/projects/${projectId.value}/text/stream`,
      {
        providerId: currentModel.value?.providerId,
        modelId: modelId.value,
        prompt: prompt.value,
        systemPrompt: systemPrompt.value,
        history: []
      },
      handle,
      controller.signal
    )
    if (status.value === 'streaming') {
      status.value = 'done'
    }
  } catch (e: any) {
    if (controller?.signal.aborted) {
      status.value = 'aborted'
    } else {
      error.value = e instanceof ApiError ? e.message : String(e?.message || e)
      status.value = 'error'
    }
  } finally {
    controller = null
  }
}

function stop() {
  controller?.abort()
  status.value = 'aborted'
}

function clearAll() {
  output.value = ''
  chars.value = 0
  resets.value = 0
  status.value = 'idle'
}

onMounted(load)
onUnmounted(() => controller?.abort())
</script>

<template>
  <div class="page">
    <div class="panel">
      <div class="panel-title">
        <span>文本创作（流式）</span>
        <span class="muted small">SSE 透传 · reset 会清空重拼 · 提示词含 [reset] 可演示</span>
      </div>
      <div class="panel-body">
        <div class="grid-3" style="margin-bottom: 12px">
          <div>
            <label>项目</label>
            <select v-model="projectId">
              <option v-for="p in projects" :key="p.publicId" :value="p.publicId">{{ p.name }}</option>
            </select>
          </div>
          <div>
            <label>模型</label>
            <select v-model="modelId">
              <option v-for="m in models" :key="m.modelId" :value="m.modelId">{{ m.modelId }}</option>
            </select>
          </div>
          <div>
            <label>状态</label>
            <div style="padding-top: 6px">
              <span class="tag" :class="{ ok: status === 'done', err: status === 'error', warn: status === 'streaming' }">
                {{ status === 'idle' ? '待开始' : status === 'streaming' ? '生成中' : status === 'done' ? '已完成' : status === 'aborted' ? '已中断' : '失败' }}
              </span>
              <span v-if="resets" class="tag warn" style="margin-left: 6px">reset ×{{ resets }}</span>
              <span class="muted small" style="margin-left: 8px">{{ chars }} 字</span>
            </div>
          </div>
        </div>

        <div style="margin-bottom: 12px">
          <label>系统提示（可选）</label>
          <input v-model="systemPrompt" />
        </div>

        <div style="margin-bottom: 12px">
          <label>提示词</label>
          <textarea v-model="prompt" placeholder="例如：把这句话扩写成画面描述：长治的秋天" />
        </div>

        <div class="row" style="margin-bottom: 12px">
          <button class="primary" :disabled="!canRun" @click="start">
            {{ status === 'streaming' ? '生成中…' : '开始生成' }}
          </button>
          <button class="danger" :disabled="status !== 'streaming'" @click="stop">停止</button>
          <button class="ghost" :disabled="status === 'streaming'" @click="clearAll">清空</button>
          <span v-if="requestId" class="muted small mono">requestId: {{ requestId.slice(-8) }}</span>
        </div>

        <div v-if="error" class="error-box" style="margin-bottom: 12px">{{ error }}</div>

        <div class="output">
          <div v-if="!output" class="empty">
            {{ status === 'streaming' ? '等待首个 token…' : '生成结果会显示在这里' }}
          </div>
          <pre v-else>{{ output }}<span v-if="status === 'streaming'" class="caret">▍</span></pre>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.page {
  padding: 14px;
}

.output {
  min-height: 220px;
  background: var(--panel-2);
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 14px;
}

.output pre {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
  line-height: 1.75;
  font-family: inherit;
  font-size: 14px;
}

.caret {
  color: var(--brand);
  animation: blink 1s steps(2, start) infinite;
}

@keyframes blink {
  to {
    visibility: hidden;
  }
}

.mono {
  font-family: ui-monospace, Consolas, monospace;
}
</style>
