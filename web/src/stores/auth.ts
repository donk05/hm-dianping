import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { TOKEN_STORAGE_KEY } from '@/api/http'
import { userApi } from '@/api/modules/user'
import type { LoginForm, UserDTO } from '@/api/types'

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string | null>(localStorage.getItem(TOKEN_STORAGE_KEY))
  const user = ref<UserDTO | null>(null)
  const initialized = ref(false)

  const isAuthenticated = computed(() => Boolean(token.value && user.value?.id))

  async function fetchMe() {
    if (!token.value) {
      user.value = null
      initialized.value = true
      return null
    }
    try {
      const me = await userApi.getMe()
      if (me && me.id) {
        user.value = me
      } else {
        clearSession()
      }
      return user.value
    } catch {
      clearSession()
      return null
    } finally {
      initialized.value = true
    }
  }

  async function login(form: LoginForm) {
    const issuedToken = await userApi.login(form)
    token.value = issuedToken
    localStorage.setItem(TOKEN_STORAGE_KEY, issuedToken)
    await fetchMe()
  }

  async function logout() {
    try {
      await userApi.logout()
    } catch {
      // 幂等清理本地会话
    } finally {
      clearSession()
    }
  }

  function clearSession() {
    token.value = null
    user.value = null
    localStorage.removeItem(TOKEN_STORAGE_KEY)
  }

  return {
    token,
    user,
    initialized,
    isAuthenticated,
    fetchMe,
    login,
    logout,
    clearSession,
  }
})
