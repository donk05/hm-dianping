import { defineStore } from 'pinia'
import { ref, watch } from 'vue'

const THEME_STORAGE_KEY = 'corner_theme_mode'

export const useUiStore = defineStore('ui', () => {
  const isDark = ref<boolean>(resolveInitialTheme())
  const loginDrawerOpen = ref(false)
  const searchDialogOpen = ref(false)
  const notificationDrawerOpen = ref(false)
  const selectedCity = ref('杭州')
  const pendingAction = ref<(() => void) | null>(null)

  function resolveInitialTheme(): boolean {
    const saved = localStorage.getItem(THEME_STORAGE_KEY)
    if (saved === 'dark') return true
    if (saved === 'light') return false
    return window.matchMedia?.('(prefers-color-scheme: dark)').matches ?? false
  }

  function applyThemeClass(dark: boolean) {
    document.documentElement.classList.toggle('dark', dark)
    localStorage.setItem(THEME_STORAGE_KEY, dark ? 'dark' : 'light')
  }

  watch(
    isDark,
    (val) => {
      applyThemeClass(val)
    },
    { immediate: true }
  )

  function toggleTheme() {
    isDark.value = !isDark.value
  }

  function openLoginDrawer(afterLogin?: () => void) {
    pendingAction.value = afterLogin ?? null
    loginDrawerOpen.value = true
  }

  function closeLoginDrawer() {
    loginDrawerOpen.value = false
    pendingAction.value = null
  }

  function runPendingActionAndClose() {
    const fn = pendingAction.value
    pendingAction.value = null
    loginDrawerOpen.value = false
    fn?.()
  }

  return {
    isDark,
    loginDrawerOpen,
    searchDialogOpen,
    notificationDrawerOpen,
    selectedCity,
    toggleTheme,
    openLoginDrawer,
    closeLoginDrawer,
    runPendingActionAndClose,
  }
})
