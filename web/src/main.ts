import { createApp } from 'vue'
import { createPinia } from 'pinia'
import { VueQueryPlugin } from '@tanstack/vue-query'
import App from './App.vue'
import { router } from './router'
import { registerUnauthorizedHandler } from './api/http'
import { useAuthStore } from './stores/auth'
import { useUiStore } from './stores/ui'
import { useServerClockStore } from './stores/serverClock'
import './styles/main.css'

const app = createApp(App)
const pinia = createPinia()

app.use(pinia)
app.use(router)
app.use(VueQueryPlugin, {
  queryClientConfig: {
    defaultOptions: {
      queries: {
        staleTime: 30_000,
        retry: 1,
        refetchOnWindowFocus: false,
      },
    },
  },
})

const authStore = useAuthStore()
const uiStore = useUiStore()
const clockStore = useServerClockStore()

registerUnauthorizedHandler(() => {
  authStore.clearSession()
  uiStore.openLoginDrawer()
})

authStore.fetchMe()
clockStore.syncWithServer()

app.mount('#app')
