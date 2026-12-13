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
      <div class="brand">
        <span class="logo"></span>
        影创工作台
      </div>
      <nav class="nav">
        <RouterLink to="/">创作</RouterLink>
        <RouterLink to="/text">文本</RouterLink>
        <RouterLink to="/tasks">任务</RouterLink>
        <RouterLink to="/usage">用量</RouterLink>
      </nav>
      <div class="right">
        <span class="tag">@{{ session.user.username }}</span>
        <span v-if="session.user.role === 'ADMIN'" class="tag warn">管理员</span>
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
  height: 56px;
  display: flex;
  align-items: center;
  gap: 24px;
  padding: 0 20px;
  background: rgba(15, 17, 21, 0.92);
  border-bottom: 1px solid var(--line);
  backdrop-filter: blur(8px);
  z-index: 10;
}

.brand {
  display: flex;
  align-items: center;
  gap: 9px;
  font-weight: 700;
  letter-spacing: 0.5px;
}

.logo {
  width: 16px;
  height: 16px;
  border-radius: 5px;
  background: linear-gradient(135deg, var(--brand), var(--brand-2));
}

.nav {
  display: flex;
  gap: 6px;
}

.nav a {
  padding: 6px 12px;
  border-radius: 8px;
  color: var(--muted);
  font-size: 13px;
}

.nav a:hover {
  color: var(--text);
  background: var(--panel-2);
}

.nav a.router-link-active {
  color: #fff;
  background: var(--panel-2);
}

.right {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 8px;
}

.content.with-bar {
  padding-top: 56px;
}
</style>
