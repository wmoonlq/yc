<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useSession } from './stores/session'
import { api } from './api/http'

const session = useSession()
const router = useRouter()
const upstreamMode = ref('')

onMounted(async () => {
  try {
    const status = await api.get<{ upstreamMode?: string }>('/system/status')
    upstreamMode.value = status.upstreamMode || ''
  } catch {
    upstreamMode.value = ''
  }
})

const showMock = () => !!session.user && upstreamMode.value === 'mock'

async function logout() {
  await session.logout()
  router.push('/login')
}
</script>

<template>
  <div class="app" :style="{ '--mock-height': showMock() ? '28px' : '0px' }">
    <header v-if="session.user" class="topbar">
      <div class="brand">影创工作台</div>
      <nav class="nav">
        <RouterLink to="/">创作</RouterLink>
        <RouterLink to="/text">文本</RouterLink>
        <RouterLink to="/tasks">任务</RouterLink>
        <RouterLink to="/usage">用量</RouterLink>
      </nav>
      <div class="right">
        <span class="muted small">@{{ session.user.username }}</span>
        <span v-if="session.user.role === 'ADMIN'" class="tag">管理员</span>
        <button class="ghost" @click="logout">退出</button>
      </div>
    </header>

    <div v-if="showMock()" class="mockbar">
      模拟模式：未连接真实上游，生成结果为占位图（切换方式：<code>yc.upstream.mode=http</code>）
    </div>

    <main :class="['content', { 'with-bar': session.user, 'with-mock': showMock() }]">
      <RouterView />
    </main>
  </div>
</template>

<style scoped>
.topbar {
  position: fixed;
  inset: 0 0 auto 0;
  height: 52px;
  display: flex;
  align-items: center;
  gap: 20px;
  padding: 0 16px;
  background: var(--surface);
  border-bottom: 1px solid var(--line);
  z-index: 20;
}

.brand {
  font-weight: 700;
  font-size: 14px;
  letter-spacing: 0.2px;
}

.nav {
  display: flex;
  gap: 2px;
}

.nav a {
  padding: 5px 10px;
  border-radius: 6px;
  color: var(--muted);
  font-size: 13px;
}

.nav a:hover {
  background: var(--surface-hover);
  color: var(--text);
}

.nav a.router-link-active {
  color: var(--accent-strong);
  background: var(--accent-weak);
}

.right {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 10px;
}

.mockbar {
  position: fixed;
  top: 52px;
  left: 0;
  right: 0;
  height: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  background: #fffbeb;
  border-bottom: 1px solid #fde68a;
  color: #92400e;
  font-size: 12px;
  z-index: 19;
}

.mockbar code {
  background: rgba(146, 64, 14, 0.08);
  padding: 0 4px;
  border-radius: 3px;
}

.content.with-bar {
  padding-top: 52px;
}

.content.with-mock {
  padding-top: 80px;
}
</style>
