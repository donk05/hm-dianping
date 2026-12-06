<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useQuery } from '@tanstack/vue-query'
import { Bell, MapPin, Moon, PenLine, Search, Sparkles, Sun, User } from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { fetchUnreadNotificationCount } from '@/api/modules/notification'
import { useAuthStore } from '@/stores/auth'
import { useUiStore } from '@/stores/ui'
import UiAvatar from '@/components/ui/UiAvatar.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiDropdownMenu, { type DropdownEntry } from '@/components/ui/UiDropdownMenu.vue'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const uiStore = useUiStore()

const navItems = [
  { to: '/', label: '首页', en: 'EDITORIAL' },
  { to: '/discover', label: '发现', en: 'DISCOVER' },
  { to: '/nearby', label: '附近', en: 'NEARBY' },
  { to: '/drops', label: '限时好价', en: 'DROPS', hot: true },
]

const userMenuEntries = computed<DropdownEntry[]>(() => [
  { key: 'me', label: '个人主页与收藏' },
  { key: 'notifications', label: unreadCount.value > 0 ? `互动消息 (${unreadBadgeText.value})` : '互动消息通知' },
  { key: 'orders', label: '我的订单与电子券包' },
  { key: 'drops', label: '限时好价日历' },
  { key: 'logout', label: '退出当前账号', danger: true, dividerBefore: true },
])

const { data: unreadCountData } = useQuery({
  queryKey: ['notifications', 'unread'],
  queryFn: fetchUnreadNotificationCount,
  enabled: computed(() => authStore.isAuthenticated),
  staleTime: 30_000,
  refetchInterval: 60_000,
})

const unreadCount = computed(() => unreadCountData.value ?? 0)
const unreadBadgeText = computed(() => (unreadCount.value > 99 ? '99+' : String(unreadCount.value)))

function isNavActive(to: string): boolean {
  if (to === '/') return route.path === '/'
  return route.path.startsWith(to)
}

async function onUserMenuSelect(key: string) {
  if (key === 'me') {
    router.push('/me')
  } else if (key === 'notifications') {
    uiStore.notificationDrawerOpen = true
  } else if (key === 'orders') {
    router.push('/me/orders')
  } else if (key === 'drops') {
    router.push('/drops')
  } else if (key === 'logout') {
    await authStore.logout()
    toast.success('已安全退出登录')
  }
}

function goPublish() {
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => router.push('/publish'))
    return
  }
  router.push('/publish')
}
</script>

<template>
  <header
    class="sticky top-0 z-40 w-full border-b border-subtle/80 bg-paper/85 backdrop-blur-xl transition-colors"
  >
    <div class="mx-auto flex h-16 max-w-[1440px] items-center justify-between gap-4 px-4 sm:px-6 lg:px-10">
      <!-- Left: Brand Masthead & City Pill -->
      <div class="flex items-center gap-4">
        <RouterLink to="/" class="group flex items-center gap-2.5">
          <div
            class="flex h-9 w-9 items-center justify-center rounded-xl bg-ink text-paper transition-transform duration-300 group-hover:scale-105"
          >
            <span class="font-serif text-lg font-bold tracking-tight">隅</span>
          </div>
          <div class="flex flex-col">
            <div class="flex items-baseline gap-1.5">
              <span class="font-serif text-lg font-bold tracking-wide text-ink">城隅</span>
              <span class="font-mono text-[11px] font-semibold tracking-[0.2em] text-stone">
                CORNER
              </span>
            </div>
            <span class="hidden text-[10px] tracking-widest text-stone sm:block">
              CITY GUIDE &amp; DROPS
            </span>
          </div>
        </RouterLink>

        <button
          type="button"
          class="hidden cursor-pointer items-center gap-1 rounded-full border border-subtle bg-surface/70 px-3 py-1 text-xs font-medium text-ink transition-colors hover:bg-muted sm:inline-flex"
          @click="router.push('/nearby')"
        >
          <MapPin class="h-3.5 w-3.5 text-terracotta" />
          <span>{{ uiStore.selectedCity }}</span>
        </button>
      </div>

      <!-- Center: Desktop Editorial Navigation -->
      <nav class="hidden items-center gap-1 lg:flex" aria-label="主导航">
        <RouterLink
          v-for="item in navItems"
          :key="item.to"
          :to="item.to"
          class="relative flex items-center gap-1.5 rounded-full px-4 py-2 text-sm font-medium transition-colors"
          :class="
            isNavActive(item.to)
              ? 'bg-surface text-ink shadow-xs'
              : 'text-stone hover:bg-muted/60 hover:text-ink'
          "
        >
          <span>{{ item.label }}</span>
          <span
            v-if="item.hot"
            class="inline-flex h-1.5 w-1.5 rounded-full bg-terracotta"
          />
        </RouterLink>
      </nav>

      <!-- Right: Cmd+K Search, Theme Switch & Auth -->
      <div class="flex items-center gap-2 sm:gap-2.5">
        <button
          type="button"
          class="inline-flex h-9 cursor-pointer items-center gap-2.5 rounded-full border border-subtle bg-surface/80 px-3 text-xs text-stone transition-colors hover:border-stone/50 hover:text-ink sm:px-4"
          aria-label="打开全局搜索"
          @click="uiStore.searchDialogOpen = true"
        >
          <Search class="h-3.5 w-3.5 text-ink" />
          <span class="hidden sm:inline">搜好店、手冲、展览...</span>
          <kbd
            class="hidden rounded-md border border-subtle bg-muted px-1.5 py-0.5 font-mono text-[10px] text-stone md:inline-block"
          >
            ⌘K
          </kbd>
        </button>

        <button
          v-if="authStore.isAuthenticated"
          type="button"
          aria-label="打开互动消息通知"
          class="relative inline-flex h-9 w-9 cursor-pointer items-center justify-center rounded-full border border-subtle bg-surface/80 text-ink transition-colors hover:bg-muted"
          @click="uiStore.notificationDrawerOpen = true"
        >
          <Bell class="h-4 w-4 text-ink" />
          <span
            v-if="unreadCount > 0"
            class="absolute -top-1 -right-1 inline-flex h-4 min-w-4 items-center justify-center rounded-full bg-terracotta px-1 font-mono text-[10px] font-bold text-white tabular-nums"
          >
            {{ unreadBadgeText }}
          </span>
        </button>

        <button
          type="button"
          :aria-label="uiStore.isDark ? '切换至浅色模式' : '切换至暗夜模式'"
          class="inline-flex h-9 w-9 cursor-pointer items-center justify-center rounded-full border border-subtle bg-surface/80 text-ink transition-colors hover:bg-muted"
          @click="uiStore.toggleTheme()"
        >
          <Sun v-if="uiStore.isDark" class="h-4 w-4 text-amber" />
          <Moon v-else class="h-4 w-4 text-stone" />
        </button>

        <template v-if="authStore.isAuthenticated && authStore.user">
          <UiDropdownMenu :items="userMenuEntries" @select="onUserMenuSelect">
            <template #trigger>
              <button
                type="button"
                class="inline-flex cursor-pointer items-center gap-2 rounded-full border border-subtle bg-surface py-1 pr-3 pl-1 transition-colors hover:bg-muted"
              >
                <UiAvatar
                  :src="authStore.user.icon"
                  :alt="authStore.user.nickName"
                  size="sm"
                />
                <span class="hidden max-w-24 truncate text-xs font-medium text-ink sm:inline">
                  {{ authStore.user.nickName }}
                </span>
              </button>
            </template>
          </UiDropdownMenu>
        </template>

        <UiButton
          v-else
          variant="primary"
          size="sm"
          class="px-4"
          @click="uiStore.openLoginDrawer()"
        >
          <User class="h-3.5 w-3.5" />
          <span>登录</span>
        </UiButton>

        <UiButton
          variant="outline"
          size="sm"
          class="hidden md:inline-flex"
          @click="goPublish"
        >
          <PenLine class="h-3.5 w-3.5 text-terracotta" />
          <span>发布手记</span>
        </UiButton>

        <UiButton
          variant="ink"
          size="sm"
          class="hidden xl:inline-flex"
          @click="router.push('/drops')"
        >
          <Sparkles class="h-3.5 w-3.5 text-amber" />
          <span>今日好价</span>
        </UiButton>
      </div>
    </div>
  </header>
</template>
