<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { api, ApiError } from '../api/http'
import { useSession } from '../stores/session'

interface Usage {
  from: string
  to: string
  spentMp: string
  spentPoints: string
  taskCount: number
  failedCount: number
  dailyQuotaMp: number | null
  monthlyQuotaMp: number | null
  dailyUsedPct: number
  monthlyUsedPct: number
  items: { day: string; spentMp: string; taskCount: number; failedCount: number }[]
}

interface Points {
  balanceMp: string
  availableMp: string
  heldMp: string
  spentMp: string
  points: Record<string, string>
  note?: string
}

const session = useSession()
const usage = ref<Usage | null>(null)
const points = ref<Points | null>(null)
const error = ref('')

const users = ref<any[]>([])
const adminUsage = ref<any | null>(null)
const adminError = ref('')

async function loadMine() {
  try {
    usage.value = await api.get<Usage>('/usage/me')
    points.value = await api.get<Points>('/points/profile')
  } catch (e: any) {
    error.value = e instanceof ApiError ? e.message : String(e?.message || e)
  }
}

async function loadAdmin() {
  try {
    users.value = await api.get<any[]>('/admin/users')
    adminUsage.value = await api.get<any>('/admin/usage')
  } catch (e: any) {
    adminError.value = e instanceof ApiError ? e.message : String(e?.message || e)
  }
}

async function patchQuota(u: any, field: 'dailyQuotaMp' | 'monthlyQuotaMp') {
  const raw = prompt(`${u.username} 的${field === 'dailyQuotaMp' ? '日' : '月'}配额（毫积分，留空=不限）`, u[field] ?? '')
  if (raw === null) return
  const value = raw.trim() === '' ? null : Number(raw)
  if (value !== null && Number.isNaN(value)) return
  try {
    await api.patch(`/admin/users/${u.username}`, { [field]: value })
    await loadAdmin()
  } catch (e: any) {
    adminError.value = e instanceof ApiError ? e.message : String(e?.message || e)
  }
}

async function toggleStatus(u: any) {
  const next = u.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  try {
    await api.patch(`/admin/users/${u.username}`, { status: next })
    await loadAdmin()
  } catch (e: any) {
    adminError.value = e instanceof ApiError ? e.message : String(e?.message || e)
  }
}

function fmtMp(mp?: string | number | null) {
  if (mp === null || mp === undefined || mp === '') return '-'
  return (Number(mp) / 1000).toFixed(3)
}

onMounted(async () => {
  await loadMine()
  if (session.user?.role === 'ADMIN') {
    await loadAdmin()
  }
})
</script>

<template>
  <div class="page">
    <div v-if="error" class="error-box">{{ error }}</div>

    <div class="grid-2">
      <div class="panel">
        <div class="panel-title">我的用量</div>
        <div class="panel-body" v-if="usage">
          <div class="stat-row">
            <div class="stat">
              <div class="stat-label">本期消耗</div>
              <div class="stat-value">{{ usage.spentPoints }}</div>
              <div class="small muted">积分（{{ usage.from }} ~ {{ usage.to }}）</div>
            </div>
            <div class="stat">
              <div class="stat-label">任务数</div>
              <div class="stat-value">{{ usage.taskCount }}</div>
              <div class="small muted">失败 {{ usage.failedCount }}</div>
            </div>
          </div>

          <div class="quota">
            <div class="row small muted">
              <span>今日配额</span>
              <span class="right">{{ fmtMp(usage.dailyQuotaMp) }} · 已用 {{ usage.dailyUsedPct }}%</span>
            </div>
            <div class="bar"><i :style="{ width: Math.min(100, usage.dailyUsedPct) + '%' }"></i></div>
            <div class="row small muted" style="margin-top: 10px">
              <span>本月配额</span>
              <span class="right">{{ fmtMp(usage.monthlyQuotaMp) }} · 已用 {{ usage.monthlyUsedPct }}%</span>
            </div>
            <div class="bar"><i :style="{ width: Math.min(100, usage.monthlyUsedPct) + '%' }"></i></div>
          </div>

          <table class="table" style="margin-top: 14px">
            <thead>
              <tr><th>日期</th><th>消耗(积分)</th><th>任务</th><th>失败</th></tr>
            </thead>
            <tbody>
              <tr v-for="i in usage.items" :key="i.day">
                <td>{{ i.day }}</td>
                <td>{{ fmtMp(i.spentMp) }}</td>
                <td>{{ i.taskCount }}</td>
                <td>{{ i.failedCount }}</td>
              </tr>
              <tr v-if="!usage.items.length"><td colspan="4" class="empty">暂无记录</td></tr>
            </tbody>
          </table>
        </div>
        <div v-else class="empty">加载中…</div>
      </div>

      <div class="panel">
        <div class="panel-title">平台额度（上游总账）</div>
        <div class="panel-body" v-if="points">
          <div class="stat-row">
            <div class="stat">
              <div class="stat-label">可用</div>
              <div class="stat-value">{{ points.points.available }}</div>
            </div>
            <div class="stat">
              <div class="stat-label">预占</div>
              <div class="stat-value">{{ points.points.held }}</div>
            </div>
            <div class="stat">
              <div class="stat-label">已扣</div>
              <div class="stat-value">{{ points.points.spent }}</div>
            </div>
          </div>
          <p class="muted small" style="margin-top: 12px">
            上游只有一个钱包：所有人共用同一份额度。个人用量靠本地记账，平台余额以这里为准。
          </p>
        </div>
        <div v-else class="empty">加载中…</div>
      </div>
    </div>

    <div v-if="session.user?.role === 'ADMIN'" class="panel" style="margin-top: 14px">
      <div class="panel-title">管理端</div>
      <div class="panel-body">
        <div v-if="adminError" class="error-box" style="margin-bottom: 12px">{{ adminError }}</div>

        <table class="table">
          <thead>
            <tr><th>用户</th><th>角色</th><th>状态</th><th>今日消耗(积分)</th><th>日配额</th><th>月配额</th><th>操作</th></tr>
          </thead>
          <tbody>
            <tr v-for="u in users" :key="u.username">
              <td>{{ u.displayName || u.username }} <span class="muted small">@{{ u.username }}</span></td>
              <td>{{ u.role }}</td>
              <td><span class="tag" :class="u.status === 'ACTIVE' ? 'ok' : 'err'">{{ u.status }}</span></td>
              <td>{{ fmtMp(u.spentTodayMp) }}</td>
              <td><a href="#" @click.prevent="patchQuota(u, 'dailyQuotaMp')">{{ fmtMp(u.dailyQuotaMp) }}</a></td>
              <td><a href="#" @click.prevent="patchQuota(u, 'monthlyQuotaMp')">{{ fmtMp(u.monthlyQuotaMp) }}</a></td>
              <td>
                <button class="small" @click="toggleStatus(u)">{{ u.status === 'ACTIVE' ? '停用' : '启用' }}</button>
              </td>
            </tr>
          </tbody>
        </table>

        <div v-if="adminUsage" style="margin-top: 18px">
          <div class="row small muted" style="margin-bottom: 8px">
            <span>本期总消耗 {{ fmtMp(adminUsage.totalSpentMp) }} 积分 · {{ adminUsage.totalTasks }} 个任务</span>
          </div>
          <table class="table">
            <thead><tr><th>用户</th><th>消耗(积分)</th><th>任务</th><th>占比</th></tr></thead>
            <tbody>
              <tr v-for="u in adminUsage.byUser" :key="u.username">
                <td>{{ u.displayName || u.username }}</td>
                <td>{{ fmtMp(u.spentMp) }}</td>
                <td>{{ u.taskCount }}</td>
                <td>{{ u.sharePct }}%</td>
              </tr>
              <tr v-if="!adminUsage.byUser.length"><td colspan="4" class="empty">暂无数据</td></tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.page {
  padding: 14px;
}

.stat-row {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
}

.stat {
  flex: 1;
  min-width: 120px;
  background: var(--panel-2);
  border-radius: 10px;
  padding: 12px;
}

.stat-label {
  font-size: 12px;
  color: var(--muted);
  margin-bottom: 6px;
}

.stat-value {
  font-size: 20px;
  font-weight: 700;
}

.quota {
  margin-top: 14px;
}

.right {
  margin-left: auto;
}

.bar {
  height: 7px;
  background: var(--panel-2);
  border-radius: 999px;
  overflow: hidden;
  margin-top: 6px;
}

.bar i {
  display: block;
  height: 100%;
  background: linear-gradient(90deg, var(--brand), var(--brand-2));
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

.small {
  font-size: 12px;
}
</style>
