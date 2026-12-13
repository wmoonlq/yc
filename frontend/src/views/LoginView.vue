<script setup lang="ts">
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useSession } from '../stores/session'
import { ApiError } from '../api/http'

const session = useSession()
const router = useRouter()
const route = useRoute()

const mode = ref<'login' | 'register'>('login')
const username = ref('admin')
const password = ref('admin123')
const displayName = ref('')
const error = ref('')
const busy = ref(false)

async function submit() {
  error.value = ''
  busy.value = true
  try {
    if (mode.value === 'login') {
      await session.login(username.value.trim(), password.value)
    } else {
      await session.register(username.value.trim(), password.value, displayName.value.trim())
    }
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    router.push(redirect)
  } catch (e: any) {
    error.value = e instanceof ApiError ? e.message : String(e?.message || e)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="login-wrap">
    <div class="card panel">
      <div class="head">
        <div class="logo"></div>
        <div>
          <h1>影创工作台</h1>
          <p class="muted small">多用户 · 共享上游额度 · 逻辑隔离</p>
        </div>
      </div>

      <div class="tabs">
        <button :class="{ primary: mode === 'login' }" @click="mode = 'login'">登录</button>
        <button :class="{ primary: mode === 'register' }" @click="mode = 'register'">注册</button>
      </div>

      <form @submit.prevent="submit">
        <div class="field">
          <label>用户名</label>
          <input v-model="username" autocomplete="username" placeholder="3-32 位字母/数字/下划线" />
        </div>
        <div v-if="mode === 'register'" class="field">
          <label>显示名</label>
          <input v-model="displayName" placeholder="可选" />
        </div>
        <div class="field">
          <label>密码</label>
          <input v-model="password" type="password" autocomplete="current-password" placeholder="至少 6 位" />
        </div>

        <div v-if="error" class="error-box">{{ error }}</div>

        <button class="primary submit" :disabled="busy || !username || !password">
          {{ busy ? '请稍候…' : mode === 'login' ? '进入工作台' : '注册并进入' }}
        </button>
      </form>

      <p class="hint muted small">
        默认管理员 <code>admin / admin123</code>；注册受 <code>yc.auth.allow-register</code> 控制。
      </p>
    </div>
  </div>
</template>

<style scoped>
.login-wrap {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 24px;
  background:
    radial-gradient(800px 400px at 20% 0%, rgba(91, 140, 255, 0.16), transparent),
    radial-gradient(700px 400px at 90% 20%, rgba(124, 92, 255, 0.14), transparent);
}

.card {
  width: 100%;
  max-width: 400px;
  padding: 26px;
}

.head {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-bottom: 20px;
}

.logo {
  width: 40px;
  height: 40px;
  border-radius: 12px;
  background: linear-gradient(135deg, var(--brand), var(--brand-2));
}

h1 {
  font-size: 19px;
  margin: 0 0 4px;
}

.tabs {
  display: flex;
  gap: 8px;
  margin-bottom: 16px;
}

.tabs button {
  flex: 1;
}

.field {
  margin-bottom: 12px;
}

.submit {
  width: 100%;
  margin-top: 6px;
  padding: 10px;
}

.hint {
  margin: 16px 0 0;
  line-height: 1.6;
}

code {
  background: var(--panel-2);
  padding: 1px 5px;
  border-radius: 4px;
}
</style>
