<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useMutation, useQuery, useQueryClient } from '@tanstack/vue-query'
import { Bell, CheckCheck, Heart, MessageCircle, UserPlus } from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import {
  fetchNotifications,
  markAllNotificationsRead,
  markNotificationRead,
} from '@/api/modules/notification'
import type { NotificationItem } from '@/api/types'
import { formatPublishTime, resolveImage } from '@/lib/utils'
import { useAuthStore } from '@/stores/auth'
import { useUiStore } from '@/stores/ui'
import UiAvatar from '@/components/ui/UiAvatar.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiDrawer from '@/components/ui/UiDrawer.vue'
import UiEmptyState from '@/components/ui/UiEmptyState.vue'
import UiSkeleton from '@/components/ui/UiSkeleton.vue'

const router = useRouter()
const queryClient = useQueryClient()
const authStore = useAuthStore()
const uiStore = useUiStore()

const activeType = ref<number | null>(null)
const currentPage = ref(1)

const tabs: Array<{ key: number | null; label: string }> = [
  { key: null, label: '全部' },
  { key: 1, label: '点赞' },
  { key: 2, label: '评论' },
  { key: 3, label: '关注' },
]

const enabled = computed(
  () => uiStore.notificationDrawerOpen && authStore.isAuthenticated
)

const { data, isLoading, isFetching } = useQuery({
  queryKey: computed(() => ['notifications', 'list', activeType.value, currentPage.value]),
  queryFn: () =>
    fetchNotifications({
      current: currentPage.value,
      type: activeType.value,
    }),
  enabled,
})

watch(activeType, () => {
  currentPage.value = 1
})

const markOneMutation = useMutation({
  mutationFn: markNotificationRead,
  onSuccess: () => {
    queryClient.invalidateQueries({ queryKey: ['notifications'] })
  },
})

const markAllMutation = useMutation({
  mutationFn: markAllNotificationsRead,
  onSuccess: () => {
    queryClient.invalidateQueries({ queryKey: ['notifications'] })
    toast.success('已全部标记为已读')
  },
  onError: (err: Error) => {
    toast.error(err.message || '操作失败')
  },
})

const list = computed(() => data.value?.list ?? [])
const total = computed(() => data.value?.total ?? 0)
const hasUnreadInList = computed(() => list.value.some((item) => item.isRead === 0))

function getActionCopy(item: NotificationItem): string {
  if (item.type === 1) return '赞了你的探店手记'
  if (item.type === 2) return '评论/回复了你的动态'
  return '关注了你'
}

async function handleItemClick(item: NotificationItem) {
  if (item.isRead === 0) {
    markOneMutation.mutate(item.id)
  }
  uiStore.notificationDrawerOpen = false
  if (item.targetType === 1 && item.targetId) {
    router.push(`/blog/${item.targetId}`)
  } else if (item.actorId) {
    router.push(`/user/${item.actorId}`)
  }
}
</script>

<template>
  <UiDrawer
    v-model:open="uiStore.notificationDrawerOpen"
    title="互动消息"
    description="点赞、评论回复与新粉丝动态将通过消息队列实时送达"
  >
    <div class="flex h-full flex-col gap-4">
      <!-- Filter Pills & Mark All Read -->
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div class="flex items-center gap-1.5">
          <button
            v-for="tab in tabs"
            :key="String(tab.key)"
            type="button"
            class="cursor-pointer rounded-full px-3 py-1 text-xs font-medium transition-colors"
            :class="
              activeType === tab.key
                ? 'bg-ink text-paper'
                : 'bg-muted/75 text-stone hover:bg-muted hover:text-ink'
            "
            @click="activeType = tab.key"
          >
            {{ tab.label }}
          </button>
        </div>

        <UiButton
          variant="ghost"
          size="sm"
          class="h-7 px-2.5 text-xs text-stone hover:text-ink"
          :disabled="markAllMutation.isPending.value || (!hasUnreadInList && total === 0)"
          @click="markAllMutation.mutate()"
        >
          <CheckCheck class="h-3.5 w-3.5 text-moss" />
          <span>全部已读</span>
        </UiButton>
      </div>

      <!-- Notification Feed -->
      <div class="flex-1 space-y-2.5 overflow-y-auto pr-0.5">
        <template v-if="isLoading">
          <UiSkeleton v-for="n in 5" :key="n" class="h-20 w-full rounded-2xl" />
        </template>

        <UiEmptyState
          v-else-if="list.length === 0"
          title="暂时还没有新互动"
          description="去发现页点赞或发表一篇探店手记，与城市同好建立连接吧。"
          class="py-12"
        >
          <template #icon>
            <Bell class="h-5 w-5" />
          </template>
        </UiEmptyState>

        <button
          v-for="item in list"
          v-else
          :key="item.id"
          type="button"
          class="group flex w-full cursor-pointer items-start gap-3 rounded-2xl border p-3.5 text-left transition-all"
          :class="
            item.isRead === 0
              ? 'border-terracotta/30 bg-terracotta/[0.04] hover:border-terracotta/60'
              : 'border-subtle bg-paper/50 hover:bg-muted/60'
          "
          @click="handleItemClick(item)"
        >
          <div class="relative shrink-0">
            <UiAvatar
              :src="item.actorIcon"
              :alt="item.actorNickName || '用户'"
              size="sm"
            />
            <span
              class="absolute -right-1 -bottom-1 flex h-4 w-4 items-center justify-center rounded-full border border-surface text-white"
              :class="
                item.type === 1
                  ? 'bg-terracotta'
                  : item.type === 2
                    ? 'bg-amber'
                    : 'bg-moss'
              "
            >
              <Heart v-if="item.type === 1" class="h-2.5 w-2.5 fill-current" />
              <MessageCircle v-else-if="item.type === 2" class="h-2.5 w-2.5" />
              <UserPlus v-else class="h-2.5 w-2.5" />
            </span>
          </div>

          <div class="min-w-0 flex-1 space-y-1">
            <div class="flex items-center justify-between gap-2">
              <div class="flex min-w-0 items-center gap-1.5">
                <span class="truncate text-xs font-semibold text-ink">
                  {{ item.actorNickName || '城隅漫游者' }}
                </span>
                <span class="shrink-0 text-[11px] text-stone">
                  {{ getActionCopy(item) }}
                </span>
              </div>
              <span
                v-if="item.isRead === 0"
                class="h-2 w-2 shrink-0 rounded-full bg-terracotta"
                aria-label="未读"
              />
            </div>

            <p
              v-if="item.content"
              class="line-clamp-2 text-xs leading-relaxed text-ink/85"
            >
              {{ item.content }}
            </p>

            <div class="flex items-center justify-between gap-2 pt-0.5 text-[11px] text-stone">
              <span v-if="item.targetTitle" class="truncate">
                来自《{{ item.targetTitle }}》
              </span>
              <span class="ml-auto shrink-0 font-mono text-[10px]">
                {{ formatPublishTime(item.createTime) }}
              </span>
            </div>
          </div>

          <img
            v-if="item.targetCover"
            :src="resolveImage(item.targetCover)"
            :alt="item.targetTitle || '手记封面'"
            loading="lazy"
            decoding="async"
            class="h-12 w-12 shrink-0 rounded-xl border border-subtle object-cover"
          />
        </button>

        <!-- Simple Pagination -->
        <div
          v-if="total > 10"
          class="flex items-center justify-between pt-2 text-xs text-stone"
        >
          <UiButton
            variant="outline"
            size="sm"
            :disabled="currentPage <= 1 || isFetching"
            @click="currentPage -= 1"
          >
            上一页
          </UiButton>
          <span class="font-mono tabular-nums">第 {{ currentPage }} 页 · 共 {{ total }} 条</span>
          <UiButton
            variant="outline"
            size="sm"
            :disabled="currentPage * 10 >= total || isFetching"
            @click="currentPage += 1"
          >
            下一页
          </UiButton>
        </div>
      </div>
    </div>
  </UiDrawer>
</template>
