<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowUpRight, MapPin, Search, Sparkles, Star } from 'lucide-vue-next'
import { useDebounceFn } from '@vueuse/core'
import { shopApi } from '@/api/modules/shop'
import type { Shop } from '@/api/types'
import { formatShopScore, resolveImage } from '@/lib/utils'
import { useUiStore } from '@/stores/ui'
import UiDialog from '@/components/ui/UiDialog.vue'
import UiInput from '@/components/ui/UiInput.vue'

const uiStore = useUiStore()
const router = useRouter()

const keyword = ref('')
const loading = ref(false)
const results = ref<Shop[]>([])

const hotSuggestions = ['手冲咖啡', 'Bistro', '书店', '美术馆', '茶室', '可颂', '黑胶']

const runSearch = useDebounceFn(async (kw: string) => {
  loading.value = true
  try {
    const list = await shopApi.searchShopsByName(kw.trim(), 1)
    results.value = (list || []).slice(0, 6)
  } catch {
    results.value = []
  } finally {
    loading.value = false
  }
}, 240)

watch(
  () => uiStore.searchDialogOpen,
  (open) => {
    if (open) {
      runSearch(keyword.value)
    }
  }
)

watch(keyword, (val) => {
  if (uiStore.searchDialogOpen) {
    runSearch(val)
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
</script>

<template>
  <UiDialog
    v-model:open="uiStore.searchDialogOpen"
    title="探索城隅好店"
    description="输入店名或选择热门灵感标签直达店铺主页"
    content-class="max-w-xl p-5 sm:p-6"
  >
    <div class="mt-4">
      <UiInput
        v-model="keyword"
        placeholder="搜索独立咖啡馆、Bistro、书店、展馆..."
      >
        <template #prefix>
          <Search class="h-4 w-4" />
        </template>
      </UiInput>

      <!-- Hot Tags -->
      <div class="mt-3.5 flex flex-wrap items-center gap-1.5">
        <span class="inline-flex items-center gap-1 text-xs text-stone">
          <Sparkles class="h-3 w-3 text-amber" />
          灵感热词：
        </span>
        <button
          v-for="tag in hotSuggestions"
          :key="tag"
          type="button"
          class="cursor-pointer rounded-full border border-subtle bg-muted/70 px-2.5 py-0.5 text-xs text-ink transition-colors hover:border-terracotta/40 hover:text-terracotta"
          @click="keyword = tag"
        >
          {{ tag }}
        </button>
      </div>

      <!-- Result List -->
      <div class="mt-4 max-h-80 space-y-2 overflow-y-auto pr-1">
        <div v-if="loading" class="py-8 text-center text-xs text-stone">正在检索城市角落...</div>

        <button
          v-for="shop in results"
          :key="shop.id"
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
                <span v-if="shop.area" class="inline-flex items-center gap-0.5">
                  <MapPin class="h-3 w-3" />
                  {{ shop.area }}
                </span>
                <span v-if="shop.avgPrice" class="tabular-nums">¥{{ shop.avgPrice }}/人</span>
              </div>
            </div>
          </div>
          <ArrowUpRight class="h-4 w-4 shrink-0 text-stone group-hover:text-terracotta" />
        </button>

        <div
          v-if="!loading && results.length === 0"
          class="py-8 text-center text-sm text-stone"
        >
          未找到匹配的店铺，换个关键词试试吧
        </div>
      </div>
    </div>
  </UiDialog>
</template>
