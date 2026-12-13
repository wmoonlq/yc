<script setup lang="ts">
import { useRouter } from 'vue-router'
import { useSession } from './stores/session'

const session = useSession()
const router = useRouter()

async function logout() {
  await session.logout()
  router.push('/login')
}
</script>

<template>
  <div class="app">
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
    <main :class="['content', { 'with-bar': session.user }]">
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

.content.with-bar {
  padding-top: 52px;
}
</style>
