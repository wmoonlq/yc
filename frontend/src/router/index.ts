import { createRouter, createWebHistory } from 'vue-router'
import { useSession } from '../stores/session'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'login', component: () => import('../views/LoginView.vue'), meta: { public: true } },
    { path: '/', name: 'studio', component: () => import('../views/StudioView.vue') },
    { path: '/text', name: 'text', component: () => import('../views/TextView.vue') },
    { path: '/tasks', name: 'tasks', component: () => import('../views/TasksView.vue') },
    { path: '/usage', name: 'usage', component: () => import('../views/UsageView.vue') },
    { path: '/:pathMatch(.*)*', redirect: '/' }
  ]
})

router.beforeEach(async (to) => {
  const session = useSession()
  if (!session.ready) {
    await session.load()
  }
  if (to.meta.public) {
    return true
  }
  if (!session.user) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  return true
})

export default router
