<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  ArrowUpRight,
  BookOpen,
  Flame,
  Heart,
  MapPin,
  Search,
  Star,
  Store,
  User as UserIcon,
} from 'lucide-vue-next'
import { useDebounceFn } from '@vueuse/core'
import { searchApi } from '@/api/modules/search'
import type { SearchResult } from '@/api/types'
import { useNoteModal } from '@/composables/useNoteModal'
import { formatShopScore, resolveImage } from '@/lib/utils'
import { useUiStore } from '@/stores/ui'
import UiAvatar from '@/components/ui/UiAvatar.vue'
import UiDialog from '@/components/ui/UiDialog.vue'
import UiInput from '@/components/ui/UiInput.vue'
import UiTabs from '@/components/ui/UiTabs.vue'

const uiStore = useUiStore()
const router = useRouter()
const { openNote } = useNoteModal()

const keyword = ref('')
const activeType = ref<'all' | 'shop' | 'blog' | 'user'>('all')
const loading = ref(false)
const hotKeywords = ref<string[]>([])
const searchData = ref<SearchResult | null>(null)

const typeTabs = [
  { value: 'all', label: '综合' },
  { value: 'shop', label: '好店' },
  { value: 'blog', label: '手记' },
  { value: 'user', label: '达人' },
]

const hasAnyResult = computed(() => {
  if (!searchData.value) return false
  return (
    searchData.value.shops.length > 0 ||
    searchData.value.blogs.length > 0 ||
    searchData.value.users.length > 0
  )
})

async function loadHotKeywords() {
  try {
    const list = await searchApi.getHotKeywords(10)
    if (list && list.length > 0) {
      hotKeywords.value = list
    }
  } catch {
    if (hotKeywords.value.length === 0) {
      hotKeywords.value = ['手冲咖啡', 'Bistro', '天目里', '西湖', '独立书店', '茶室', '黑胶']
    }
  }
}

const runSearch = useDebounceFn(async (kw: string, type: 'all' | 'shop' | 'blog' | 'user') => {
  loading.value = true
  try {
    searchData.value = await searchApi.search({ keyword: kw.trim(), type, current: 1 })
  } catch {
    searchData.value = null
  } finally {
    loading.value = false
  }
}, 220)

watch(
  () => uiStore.searchDialogOpen,
  (open) => {
    if (open) {
      loadHotKeywords()
      runSearch(keyword.value, activeType.value)
    }
  }
)

watch([keyword, activeType], ([kw, type]) => {
  if (uiStore.searchDialogOpen) {
    runSearch(kw, type)
  }
})

function handleKeydown(e: KeyboardEvent) {
  if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
    e.preventDefault()
    uiStore.searchDialogOpen = !uiStore.searchDialogOpen
  }
}

onMounted(() => window.addEventListener('keydown', handleKeydown))
onUnmounted(() => window.removeEventListener('keydown', handleKeydown))

function goToShop(shopId: string) {
  uiStore.searchDialogOpen = false
  router.push(`/shop/${shopId}`)
}

function goToBlog(blogId: string) {
  uiStore.searchDialogOpen = false
  openNote(blogId)
}

function goToUser(userId: string) {
  uiStore.searchDialogOpen = false
  router.push(`/user/${userId}`)
}
</script>

<template>
  <UiDialog
    v-model:open="uiStore.searchDialogOpen"
    title="城隅全局探索"
    description="实时聚合检索独立好店、探店手记与社区达人，热搜词按全站热度动态排序"
    content-class="max-w-2xl p-5 sm:p-6"
  >
    <div class="mt-4 space-y-3.5">
      <UiInput
        v-model="keyword"
        placeholder="搜独立咖啡馆、天目里、手记灵感或达人昵称..."
      >
        <template #prefix>
          <Search class="h-4 w-4" />
        </template>
      </UiInput>

      <!-- Real Hot Search Keywords -->
      <div v-if="hotKeywords.length > 0" class="flex flex-wrap items-center gap-1.5">
        <span class="inline-flex items-center gap-1 text-xs text-stone">
          <Flame class="h-3.5 w-3.5 text-terracotta" />
          全站热搜：
        </span>
        <button
          v-for="tag in hotKeywords"
          :key="tag"
          type="button"
          class="cursor-pointer rounded-full border border-subtle bg-muted/70 px-2.5 py-0.5 text-xs text-ink transition-colors hover:border-terracotta/40 hover:text-terracotta"
          @click="keyword = tag"
        >
          {{ tag }}
        </button>
      </div>

      <!-- Category Tabs -->
      <div class="flex items-center justify-between gap-2">
        <UiTabs
          :model-value="activeType"
          :options="typeTabs"
          @update:model-value="activeType = $event as 'all' | 'shop' | 'blog' | 'user'"
        />
        <span v-if="searchData && keyword.trim()" class="text-[11px] text-stone tabular-nums">
          好店 {{ searchData.shopTotal }} · 手记 {{ searchData.blogTotal }} · 达人
          {{ searchData.userTotal }}
        </span>
      </div>

      <!-- Aggregated Results -->
      <div class="max-h-[52vh] space-y-5 overflow-y-auto pr-1">
        <div v-if="loading" class="py-10 text-center text-xs text-stone">
          正在检索城隅好店、手记与达人...
        </div>

        <template v-else-if="searchData && hasAnyResult">
          <!-- Shops Section -->
          <div v-if="searchData.shops.length > 0" class="space-y-1.5">
            <div class="flex items-center gap-1.5 px-1 text-[11px] font-semibold tracking-wider text-stone uppercase">
              <Store class="h-3.5 w-3.5 text-terracotta" />
              <span>精选好店</span>
            </div>
            <button
              v-for="shop in searchData.shops"
              :key="`shop-${shop.id}`"
              type="button"
              class="group flex w-full cursor-pointer items-center justify-between gap-3 rounded-2xl border border-transparent p-2.5 text-left transition-colors hover:border-subtle hover:bg-muted/60"
              @click="goToShop(shop.id)"
            >
              <div class="flex min-w-0 items-center gap-3">
                <img
                  :src="resolveImage(shop.cover || shop.images.split(',')[0])"
                  :alt="shop.name"
                  class="h-12 w-12 shrink-0 rounded-xl object-cover"
                />
                <div class="min-w-0">
                  <div class="truncate text-sm font-semibold text-ink group-hover:text-terracotta">
                    {{ shop.name }}
                  </div>
                  <div class="mt-0.5 flex items-center gap-2 text-xs text-stone">
                    <span class="inline-flex items-center gap-0.5 font-medium text-moss tabular-nums">
                      <Star class="h-3 w-3 fill-current" />
                      {{ formatShopScore(shop.score) }}
                    </span>
                    <span v-if="shop.area" class="inline-flex items-center gap-0.5 truncate">
                      <MapPin class="h-3 w-3 shrink-0" />
                      {{ shop.area }}
                    </span>
                    <span v-if="shop.avgPrice" class="shrink-0 tabular-nums">¥{{ shop.avgPrice }}/人</span>
                  </div>
                </div>
              </div>
              <ArrowUpRight class="h-4 w-4 shrink-0 text-stone group-hover:text-terracotta" />
            </button>
          </div>

          <!-- Blogs Section -->
          <div v-if="searchData.blogs.length > 0" class="space-y-1.5">
            <div class="flex items-center gap-1.5 px-1 text-[11px] font-semibold tracking-wider text-stone uppercase">
              <BookOpen class="h-3.5 w-3.5 text-amber" />
              <span>探店手记</span>
            </div>
            <button
              v-for="blog in searchData.blogs"
              :key="`blog-${blog.id}`"
              type="button"
              class="group flex w-full cursor-pointer items-center justify-between gap-3 rounded-2xl border border-transparent p-2.5 text-left transition-colors hover:border-subtle hover:bg-muted/60"
              @click="goToBlog(blog.id)"
            >
              <div class="flex min-w-0 items-center gap-3">
                <img
                  :src="resolveImage(blog.images.split(',')[0])"
                  :alt="blog.title"
                  class="h-12 w-12 shrink-0 rounded-xl object-cover"
                />
                <div class="min-w-0">
                  <div class="truncate text-sm font-semibold text-ink group-hover:text-terracotta">
                    {{ blog.title }}
                  </div>
                  <div class="mt-0.5 flex items-center gap-2 text-xs text-stone">
                    <span class="truncate">{{ blog.name || '城隅漫游者' }}</span>
                    <span v-if="blog.shopName" class="truncate text-amber">· {{ blog.shopName }}</span>
                    <span class="inline-flex shrink-0 items-center gap-0.5 tabular-nums">
                      <Heart class="h-3 w-3" />
                      {{ blog.liked || 0 }}
                    </span>
                  </div>
                </div>
              </div>
              <ArrowUpRight class="h-4 w-4 shrink-0 text-stone group-hover:text-terracotta" />
            </button>
          </div>

          <!-- Users Section -->
          <div v-if="searchData.users.length > 0" class="space-y-1.5">
            <div class="flex items-center gap-1.5 px-1 text-[11px] font-semibold tracking-wider text-stone uppercase">
              <UserIcon class="h-3.5 w-3.5 text-moss" />
              <span>社区达人</span>
            </div>
            <div class="grid gap-2 sm:grid-cols-2">
              <button
                v-for="u in searchData.users"
                :key="`user-${u.id}`"
                type="button"
                class="group flex cursor-pointer items-center justify-between gap-2.5 rounded-2xl border border-subtle/60 bg-muted/35 p-2.5 text-left transition-colors hover:border-terracotta/40 hover:bg-muted/70"
                @click="goToUser(u.id)"
              >
                <div class="flex min-w-0 items-center gap-2.5">
                  <UiAvatar :src="u.icon" :alt="u.nickName" size="sm" />
                  <span class="truncate text-sm font-medium text-ink group-hover:text-terracotta">
                    {{ u.nickName }}
                  </span>
                </div>
                <ArrowUpRight class="h-3.5 w-3.5 shrink-0 text-stone group-hover:text-terracotta" />
              </button>
            </div>
          </div>
        </template>

        <div v-else class="py-10 text-center text-sm text-stone">
          未找到匹配的店铺、手记或达人，换个关键词试试吧
        </div>
      </div>
    </div>
  </UiDialog>
</template>
