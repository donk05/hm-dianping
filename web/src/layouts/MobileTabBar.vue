<script setup lang="ts">
import { useRoute } from 'vue-router'
import { Compass, Flame, Home, Plus, User } from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { useAuthStore } from '@/stores/auth'
import { useUiStore } from '@/stores/ui'

const route = useRoute()
const authStore = useAuthStore()
const uiStore = useUiStore()

function isActive(prefix: string) {
  if (prefix === '/') return route.path === '/'
  return route.path.startsWith(prefix)
}

function handlePublishClick() {
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => {
      toast.info('创作工作台将在阶段三开放完整多图发布能力')
    })
    return
  }
  toast.info('创作工作台将在阶段三开放完整多图拖拽发布')
}
</script>

<template>
  <nav
    aria-label="底部主导航"
    class="fixed inset-x-0 bottom-0 z-40 border-t border-subtle/80 bg-surface/90 px-2 pb-[env(safe-area-inset-bottom)] backdrop-blur-xl lg:hidden"
  >
    <div class="mx-auto grid h-16 max-w-md grid-cols-5 items-center">
      <RouterLink
        to="/"
        class="flex flex-col items-center justify-center gap-1 text-[11px] font-medium transition-colors"
        :class="isActive('/') ? 'text-terracotta' : 'text-stone'"
      >
        <Home class="h-5 w-5" />
        <span>首页</span>
      </RouterLink>

      <RouterLink
        to="/discover"
        class="flex flex-col items-center justify-center gap-1 text-[11px] font-medium transition-colors"
        :class="isActive('/discover') ? 'text-terracotta' : 'text-stone'"
      >
        <Compass class="h-5 w-5" />
        <span>发现</span>
      </RouterLink>

      <div class="flex items-center justify-center">
        <button
          type="button"
          aria-label="发布探店笔记"
          class="inline-flex h-10 w-12 cursor-pointer items-center justify-center rounded-2xl bg-terracotta text-white shadow-md transition-transform active:scale-95"
          @click="handlePublishClick"
        >
          <Plus class="h-5 w-5" />
        </button>
      </div>

      <RouterLink
        to="/drops"
        class="flex flex-col items-center justify-center gap-1 text-[11px] font-medium transition-colors"
        :class="isActive('/drops') ? 'text-terracotta' : 'text-stone'"
      >
        <Flame class="h-5 w-5" />
        <span>好价</span>
      </RouterLink>

      <RouterLink
        to="/me"
        class="flex flex-col items-center justify-center gap-1 text-[11px] font-medium transition-colors"
        :class="isActive('/me') ? 'text-terracotta' : 'text-stone'"
      >
        <User class="h-5 w-5" />
        <span>我的</span>
      </RouterLink>
    </div>
  </nav>
</template>
