<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { RefreshCw, Sparkles } from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { useQuery, useQueryClient } from '@tanstack/vue-query'
import { homeApi } from '@/api/modules/home'
import { blogApi } from '@/api/modules/blog'
import type { Blog } from '@/api/types'
import { resolveImage } from '@/lib/utils'
import { useNoteModal } from '@/composables/useNoteModal'
import { useAuthStore } from '@/stores/auth'
import { useUiStore } from '@/stores/ui'
import { useServerClockStore } from '@/stores/serverClock'
import HeroCarousel from '@/components/biz/HeroCarousel.vue'
import DropsCountdownStrip from '@/components/biz/DropsCountdownStrip.vue'
import FeaturedBentoGrid from '@/components/biz/FeaturedBentoGrid.vue'
import MasonryWaterfall from '@/components/biz/MasonryWaterfall.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiEmptyState from '@/components/ui/UiEmptyState.vue'
import UiSkeleton from '@/components/ui/UiSkeleton.vue'

const router = useRouter()
const queryClient = useQueryClient()
const authStore = useAuthStore()
const uiStore = useUiStore()
const clockStore = useServerClockStore()
const { openNote } = useNoteModal()

const extraBlogs = ref<Blog[]>([])
const currentPage = ref(1)
const loadingMore = ref(false)
const noMore = ref(false)

const {
  data: homeFeed,
  isLoading,
  isError,
  refetch,
} = useQuery({
  queryKey: ['home-feed'],
  queryFn: () => homeApi.getHomeFeed(),
})

watch(
  () => homeFeed.value?.serverNowMillis,
  (ms) => {
    if (ms) {
      clockStore.syncWithServer(ms)
    }
  },
  { immediate: true }
)

const allWaterfallBlogs = computed(() => {
  const base = homeFeed.value?.hotBlogs || []
  if (extraBlogs.value.length === 0) return base
  const seen = new Set(base.map((b) => b.id))
  const merged = [...base]
  for (const item of extraBlogs.value) {
    if (!seen.has(item.id)) {
      seen.add(item.id)
      merged.push(item)
    }
  }
  return merged
})

async function handleLoadMore() {
  if (loadingMore.value || noMore.value) return
  loadingMore.value = true
  try {
    const next = currentPage.value + 1
    const list = await blogApi.getHotBlogs(next)
    if (!list || list.length === 0) {
      noMore.value = true
    } else {
      currentPage.value = next
      extraBlogs.value = [...extraBlogs.value, ...list]
    }
  } catch (err: any) {
    toast.error(err?.message || '加载更多笔记失败')
  } finally {
    loadingMore.value = false
  }
}

async function handleToggleLike(blog: Blog) {
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => handleToggleLike(blog))
    return
  }
  try {
    await blogApi.likeBlog(blog.id)
    const delta = blog.isLike ? -1 : 1
    blog.isLike = !blog.isLike
    blog.liked = Math.max(0, (blog.liked || 0) + delta)
    queryClient.invalidateQueries({ queryKey: ['home-feed'] })
  } catch (err: any) {
    toast.error(err?.message || '操作失败')
  }
}
</script>

<template>
  <div class="space-y-10 sm:space-y-14">
    <!-- Error Fallback when Backend :8081 is Offline -->
    <UiEmptyState
      v-if="isError"
      title="尚未连接到城隅后端服务"
      description="请确认本地 MySQL、Redis 与 Spring Boot (:8081) 已启动，并已导入迁移脚本与种子数据。"
    >
      <template #action>
        <UiButton variant="primary" @click="refetch()">
          <RefreshCw class="h-4 w-4" />
          <span>重试连接</span>
        </UiButton>
      </template>
    </UiEmptyState>

    <template v-else>
      <!-- 1. Editorial Hero Carousel -->
      <UiSkeleton
        v-if="isLoading"
        class="aspect-[16/10] w-full rounded-3xl sm:aspect-[21/9] lg:aspect-[24/9]"
      />
      <HeroCarousel
        v-else-if="homeFeed?.banners && homeFeed.banners.length > 0"
        :banners="homeFeed.banners"
        :today-uv="homeFeed.todayUv"
      />

      <!-- 2. 10 Curated Lifestyle Categories Filmstrip -->
      <section v-if="homeFeed?.types && homeFeed.types.length > 0">
        <div class="no-scrollbar flex items-center gap-2.5 overflow-x-auto pb-1 sm:grid sm:grid-cols-5 lg:grid-cols-10">
          <button
            v-for="t in homeFeed.types"
            :key="t.id"
            type="button"
            class="group flex shrink-0 cursor-pointer flex-col items-center gap-2 rounded-2xl border border-subtle/70 bg-surface/85 px-4 py-3 transition-all hover:-translate-y-0.5 hover:border-terracotta/40 hover:bg-surface hover:shadow-sm"
            @click="router.push({ path: '/nearby', query: { typeId: t.id } })"
          >
            <img
              :src="resolveImage(t.icon)"
              :alt="t.name"
              class="h-10 w-10 transition-transform duration-300 group-hover:scale-108"
            />
            <span class="text-xs font-medium whitespace-nowrap text-ink group-hover:text-terracotta">
              {{ t.name }}
            </span>
          </button>
        </div>
      </section>

      <!-- 3. Live Drops Countdown Strip -->
      <DropsCountdownStrip
        v-if="homeFeed?.liveDrops && homeFeed.liveDrops.length > 0"
        :drops="homeFeed.liveDrops"
      />

      <!-- 4. Asymmetric Bento Featured Shops -->
      <FeaturedBentoGrid
        v-if="homeFeed?.featuredShops && homeFeed.featuredShops.length > 0"
        :shops="homeFeed.featuredShops"
      />

      <!-- 5. 4~5 Column Zero-CLS Waterfall Feed -->
      <section class="space-y-5">
        <div class="flex items-end justify-between gap-4">
          <div>
            <div class="flex items-center gap-2">
              <Sparkles class="h-5 w-5 text-terracotta" />
              <h2 class="font-serif text-xl font-bold text-ink sm:text-2xl">
                街角寻味手记 · FIELD NOTES
              </h2>
            </div>
            <p class="mt-0.5 text-xs text-stone">
              来自城市创作者的真实探店影像与风味记录（点击卡片进入左图右文杂志阅读）
            </p>
          </div>
          <RouterLink
            to="/discover"
            class="text-xs font-semibold text-stone transition-colors hover:text-ink"
          >
            切换关注动态 →
          </RouterLink>
        </div>

        <MasonryWaterfall
          :items="allWaterfallBlogs"
          :loading="isLoading"
          :max-cols="5"
          @select="openNote($event.id)"
          @toggle-like="handleToggleLike"
        />

        <div v-if="allWaterfallBlogs.length > 0" class="flex justify-center pt-4">
          <UiButton
            v-if="!noMore"
            variant="outline"
            size="md"
            :disabled="loadingMore"
            @click="handleLoadMore"
          >
            {{ loadingMore ? '正在展开更多手记...' : '浏览更多探店手记' }}
          </UiButton>
          <span v-else class="text-xs text-stone">— 已读完本期全部精选寻味手记 —</span>
        </div>
      </section>
    </template>
  </div>
</template>
