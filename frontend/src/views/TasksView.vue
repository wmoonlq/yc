<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { api, ApiError } from '../api/http'

interface Task {
  taskId: string
  projectId: string
  nodeId: string
  mediaType: string
  state: string
  costMp?: string
  resultPath?: string
  errorMessage?: string
  createdAt: string
}

const tasks = ref<Task[]>([])
const state = ref('')
const mediaType = ref('')
const error = ref('')
const busy = ref('')
let timer: number | undefined

const states = ['', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'INTERRUPTED']

async function load() {
  try {
    const query = new URLSearchParams({ page: '1', pageSize: '50' })
    if (state.value) query.set('state', state.value)
    if (mediaType.value) query.set('mediaType', mediaType.value)
    const page = await api.get<any>(`/generations?${query.toString()}`)
    tasks.value = page.items || []
  } catch (e: any) {
    error.value = e instanceof ApiError ? e.message : String(e?.message || e)
  }
}

async function cancel(task: Task) {
  busy.value = task.taskId
  error.value = ''
  try {
    await api.post(`/generations/${task.taskId}/cancel`)
    await load()
  } catch (e: any) {
    error.value = e instanceof ApiError ? e.message : String(e?.message || e)
  } finally {
    busy.value = ''
  }
}

async function recheck(task: Task) {
  busy.value = task.taskId
  error.value = ''
  try {
    await api.post(`/generations/${task.taskId}/recheck`)
    await load()
  } catch (e: any) {
    error.value = e instanceof ApiError ? e.message : String(e?.message || e)
  } finally {
    busy.value = ''
  }
}

function tagClass(s: string) {
  if (s === 'SUCCEEDED') return 'ok'
  if (s === 'FAILED' || s === 'INTERRUPTED') return 'err'
  if (s === 'CANCELLED') return 'warn'
  return ''
}

const hint = computed(() => {
  if (state.value === 'INTERRUPTED') return '「结果待核对」不等于失败：请先核对产物，禁止直接重新提交'
  return ''
})

onMounted(async () => {
  await load()
  timer = window.setInterval(load, 4000)
})
onUnmounted(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <div class="page">
    <div class="panel">
      <div class="panel-title">
        <span>任务中心</span>
        <span class="muted small">服务端每 1 秒轮询上游，页面每 4 秒刷新</span>
      </div>
      <div class="panel-body">
        <div class="row" style="margin-bottom: 12px">
          <select v-model="state" style="max-width: 180px" @change="load">
            <option v-for="s in states" :key="s" :value="s">{{ s || '全部状态' }}</option>
          </select>
          <select v-model="mediaType" style="max-width: 160px" @change="load">
            <option value="">全部类型</option>
            <option value="image">图片</option>
            <option value="video">视频</option>
          </select>
          <button class="ghost" @click="load">刷新</button>
          <span v-if="hint" class="muted small">{{ hint }}</span>
        </div>

        <div v-if="error" class="error-box" style="margin-bottom: 12px">{{ error }}</div>
        <div v-if="!tasks.length" class="empty">暂无任务</div>

        <table v-else class="table">
          <thead>
            <tr>
              <th>任务</th>
              <th>节点</th>
              <th>类型</th>
              <th>状态</th>
              <th>花费(积分)</th>
              <th>产物 / 原因</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="t in tasks" :key="t.taskId">
              <td class="mono">{{ t.taskId.slice(-6) }}</td>
              <td>{{ t.nodeId }}</td>
              <td>{{ t.mediaType === 'image' ? '图片' : '视频' }}</td>
              <td><span class="tag" :class="tagClass(t.state)">{{ t.state }}</span></td>
              <td>{{ t.costMp ? (Number(t.costMp) / 1000).toFixed(3) : '-' }}</td>
              <td class="mono small">{{ t.resultPath || t.errorMessage || '-' }}</td>
              <td>
                <button
                  v-if="!['SUCCEEDED', 'FAILED', 'CANCELLED', 'INTERRUPTED'].includes(t.state)"
                  class="danger small"
                  :disabled="busy === t.taskId"
                  @click="cancel(t)"
                >
                  取消
                </button>
                <button v-else-if="t.state === 'INTERRUPTED'" class="small" :disabled="busy === t.taskId" @click="recheck(t)">
                  核对
                </button>
                <span v-else class="muted small">-</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  </div>
</template>

<style scoped>
.page {
  padding: 14px;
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
</style>
