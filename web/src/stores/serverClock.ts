import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { homeApi } from '@/api/modules/home'

export const useServerClockStore = defineStore('serverClock', () => {
  const offsetMillis = ref(0)
  const tickMillis = ref(Date.now())
  let timerId: number | null = null

  const nowMillis = computed(() => tickMillis.value + offsetMillis.value)

  async function syncWithServer(knownServerMillis?: number) {
    if (typeof knownServerMillis === 'number' && knownServerMillis > 0) {
      offsetMillis.value = knownServerMillis - Date.now()
      startTicker()
      return
    }
    try {
      const start = Date.now()
      const res = await homeApi.getSystemNow()
      const rttHalf = Math.round((Date.now() - start) / 2)
      if (res?.epochMillis) {
        offsetMillis.value = res.epochMillis + rttHalf - Date.now()
      }
    } catch {
      // 网络异常时优雅回退本机时钟
    } finally {
      startTicker()
    }
  }

  function startTicker() {
    if (timerId !== null) return
    timerId = window.setInterval(() => {
      tickMillis.value = Date.now()
    }, 1000)
  }

  return {
    offsetMillis,
    nowMillis,
    syncWithServer,
  }
})
