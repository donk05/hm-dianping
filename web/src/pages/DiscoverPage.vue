<script setup lang="ts">
import { computed, ref } from 'vue'
import { Compass, Users } from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { useInfiniteQuery, useQueryClient } from '@tanstack/vue-query'
import { blogApi } from '@/api/modules/blog'
import type { Blog } from '@/api/types'
import { useNoteModal } from '@/composables/useNoteModal'
import { useAuthStore } from '@/stores/auth'
import { useUiStore } from '@/stores/ui'
import MasonryWaterfall from '@/components/biz/MasonryWaterfall.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiEmptyState from '@/components/ui/UiEmptyState.vue'
import UiTabs from '@/components/ui/UiTabs.vue'

const authStore = useAuthStore()
const uiStore = useUiStore()
const queryClient = useQueryClient()
const { openNote } = useNoteModal()

const activeFeed = ref<'hot' | 'follow'>('hot')
const tabOptions = [
  { value: 'hot', label: '推荐热榜' },
  { value: 'follow', label: '关注动态' },
]

function onSwitchTab(val: string) {
  if (val === 'follow' && !authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => {
      activeFeed.value = 'follow'
    })
    return
  }
  activeFeed.value = val as 'hot' | 'follow'
}

const hotQuery = useInfiniteQuery({
  queryKey: ['discover-hot'],
  queryFn: ({ pageParam = 1 }) => blogApi.getHotBlogs(pageParam as number),
  initialPageParam: 1,
  getNextPageParam: (lastPage, allPages) =>
    lastPage && lastPage.length >= 10 ? allPages.length + 1 : undefined,
})

const followQuery = useInfiniteQuery({
  queryKey: ['discover-follow', computed(() => authStore.user?.id)],
  queryFn: ({ pageParam }) => {
    const cursor = pageParam as { lastId: number; offset: number }
    return blogApi.getFollowFeed(cursor.lastId, cursor.offset)
  },
  initialPageParam: { lastId: Date.now() + 60_000, offset: 0 },
  enabled: computed(() => activeFeed.value === 'follow' && authStore.isAuthenticated),
  getNextPageParam: (lastPage) => {
    if (!lastPage?.list || lastPage.list.length === 0) return undefined
    return { lastId: lastPage.minTime, offset: lastPage.offset }
  },
})

const displayedBlogs = computed<Blog[]>(() => {
  if (activeFeed.value === 'hot') {
    return hotQuery.data.value?.pages.flat() || []
  }
  const list = followQuery.data.value?.pages.flatMap((p) => p?.list || []) || []
  const seen = new Set<string>()
  return list.filter((b) => {
    if (seen.has(b.id)) return false
    seen.add(b.id)
    return true
  })
})

const isLoading = computed(() =>
  activeFeed.value === 'hot' ? hotQuery.isLoading.value : followQuery.isLoading.value
)

const hasNextPage = computed(() =>
  activeFeed.value === 'hot' ? hotQuery.hasNextPage.value : followQuery.hasNextPage.value
)

const isFetchingNext = computed(() =>
  activeFeed.value === 'hot'
    ? hotQuery.isFetchingNextPage.value
    : followQuery.isFetchingNextPage.value
)

function loadNext() {
  if (activeFeed.value === 'hot') {
    hotQuery.fetchNextPage()
  } else {
    followQuery.fetchNextPage()
  }
}

async function handleToggleLike(blog: Blog) {
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => handleToggleLike(blog))
    return
  }
  try {
    await blogApi.likeBlog(blog.id)
    blog.isLike = !blog.isLike
    blog.liked = Math.max(0, (blog.liked || 0) + (blog.isLike ? 1 : -1))
    queryClient.invalidateQueries({ queryKey: ['home-feed'] })
  } catch (err: any) {
    toast.error(err?.message || '操作失败')
  }
}
</script>

<template>
  <div class="space-y-8">
    <div class="flex flex-wrap items-end justify-between gap-4 border-b border-subtle pb-5">
      <div>
        <div class="flex items-center gap-2">
          <Compass class="h-5 w-5 text-terracotta" />
          <h1 class="font-serif text-2xl font-bold text-ink sm:text-3xl">发现城市灵感</h1>
        </div>
        <p class="mt-1 text-xs text-stone sm:text-sm">
          实时聚合热榜手记与你关注的创作者收件箱（Redis ZSet 游标滚动流）
        </p>
      </div>

      <UiTabs
        :model-value="activeFeed"
        :options="tabOptions"
        @update:model-value="onSwitchTab"
      />
    </div>

    <UiEmptyState
      v-if="!isLoading && displayedBlogs.length === 0"
      :title="activeFeed === 'follow' ? '关注收件箱暂时安静' : '暂无探店手记'"
      :description="
        activeFeed === 'follow'
          ? '在推荐热榜中关注几位感兴趣的创作者，他们发布的新笔记会实时推送到这里。'
          : '等待第一篇城市寻味笔记发布。'
      "
    >
      <template #icon>
        <Users class="h-6 w-6" />
      </template>
      <template v-if="activeFeed === 'follow'" #action>
        <UiButton variant="outline" @click="activeFeed = 'hot'">去逛推荐热榜</UiButton>
      </template>
    </UiEmptyState>

    <MasonryWaterfall
      v-else
      :items="displayedBlogs"
      :loading="isLoading"
      :max-cols="5"
      @select="openNote($event.id)"
      @toggle-like="handleToggleLike"
    />

    <div v-if="displayedBlogs.length > 0 && hasNextPage" class="flex justify-center pt-2">
      <UiButton variant="outline" :disabled="isFetchingNext" @click="loadNext">
        {{ isFetchingNext ? '正在加载...' : '继续向下探索' }}
      </UiButton>
    </div>
  </div>
</template>
