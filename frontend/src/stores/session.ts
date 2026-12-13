import { defineStore } from 'pinia'
import { api } from '../api/http'

export interface User {
  id: number
  username: string
  displayName: string
  role: string
  status: string
  dailyQuotaMp?: number | null
  monthlyQuotaMp?: number | null
}

export const useSession = defineStore('session', {
  state: () => ({
    user: null as User | null,
    ready: false
  }),
  actions: {
    async load() {
      try {
        this.user = await api.get<User>('/auth/me')
      } catch {
        this.user = null
      } finally {
        this.ready = true
      }
    },
    async login(username: string, password: string) {
      this.user = await api.post<User>('/auth/login', { username, password })
      this.ready = true
    },
    async register(username: string, password: string, displayName: string) {
      await api.post('/auth/register', { username, password, displayName })
      await this.login(username, password)
    },
    async logout() {
      try {
        await api.post('/auth/logout')
      } catch {
        /* ignore */
      }
      this.user = null
    }
  }
})
