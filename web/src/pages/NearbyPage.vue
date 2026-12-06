<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Compass, Filter, MapPin, RotateCcw, Sparkles, Star } from 'lucide-vue-next'
import { useQuery } from '@tanstack/vue-query'
import { shopApi } from '@/api/modules/shop'
import type { Shop } from '@/api/types'
import { formatDistance, formatShopScore, resolveImage } from '@/lib/utils'
import CityExploreMap, { type MapViewportBounds } from '@/components/biz/CityExploreMap.vue'
import UiBadge from '@/components/ui/UiBadge.vue'
import UiCard from '@/components/ui/UiCard.vue'
import UiEmptyState from '@/components/ui/UiEmptyState.vue'
import UiSkeleton from '@/components/ui/UiSkeleton.vue'
import UiTabs from '@/components/ui/UiTabs.vue'

const route = useRoute()
const router = useRouter()

const activeTypeId = ref<string>(String(route.query.typeId || '0'))
const sortBy = ref<'' | 'score' | 'comments'>('score')
const activePriceKey = ref<string>('all')
const activeShopId = ref<string | null>(null)
const viewportBounds = ref<MapViewportBounds | null>(null)

watch(
  () => route.query.typeId,
  (val) => {
    activeTypeId.value = val ? String(val) : '0'
  }
)

const sortOptions = [
  { value: 'score', label: '口碑高分' },
  { value: 'comments', label: '人气热议' },
  { value: '', label: '距离优先' },
]

const priceBands: Array<{ key: string; label: string; minPrice?: number; maxPrice?: number }> = [
  { key: 'all', label: '不限人均' },
  { key: 'u50', label: '¥50 以下', maxPrice: 50 },
  { key: '50-100', label: '¥50-100', minPrice: 50, maxPrice: 100 },
  { key: '100-200', label: '¥100-200', minPrice: 100, maxPrice: 200 },
  { key: '200p', label: '¥200 以上', minPrice: 200 },
]

const activePriceRange = computed(
  () => priceBands.find((p) => p.key === activePriceKey.value) || priceBands[0]
)

const { data: types } = useQuery({
  queryKey: ['shop-types'],
  queryFn: () => shopApi.getTypes(),
})

const { data: shops, isLoading } = useQuery({
  queryKey: computed(() => [
    'nearby-shops',
    activeTypeId.value,
    sortBy.value,
    activePriceKey.value,
    viewportBounds.value
      ? `${viewportBounds.value.minX}_${viewportBounds.value.maxX}_${viewportBounds.value.minY}_${viewportBounds.value.maxY}`
      : 'radius',
  ]),
  queryFn: () => {
    const price = activePriceRange.value
    const parsedTypeId = activeTypeId.value === '0' ? 0 : activeTypeId.value
    if (viewportBounds.value) {
      return shopApi.getShopsWithin({
        minX: viewportBounds.value.minX,
        maxX: viewportBounds.value.maxX,
        minY: viewportBounds.value.minY,
        maxY: viewportBounds.value.maxY,
        typeId: parsedTypeId,
        minPrice: price.minPrice,
        maxPrice: price.maxPrice,
        sortBy: sortBy.value,
        limit: 30,
      })
    }
    return shopApi.getShopsByType({
      typeId: parsedTypeId,
      current: 1,
      x: 120.155,
      y: 30.274,
      sortBy: sortBy.value,
      distance: 20000,
      minPrice: price.minPrice,
      maxPrice: price.maxPrice,
    })
  },
})

function selectType(id: string) {
  activeTypeId.value = id
  router.replace({ path: '/nearby', query: id === '0' ? {} : { typeId: id } })
}

function handleSearchBounds(bounds: MapViewportBounds) {
  viewportBounds.value = bounds
}

function handleResetViewport() {
  viewportBounds.value = null
}

function goShop(shop: Shop) {
  router.push(`/shop/${shop.id}`)
}
</script>

<template>
  <div class="space-y-6">
    <!-- Top Editorial Title & Sort Tabs -->
    <div class="flex flex-wrap items-end justify-between gap-4">
      <div>
        <div class="inline-flex items-center gap-1.5 text-xs font-medium text-terracotta">
          <Compass class="h-3.5 w-3.5" />
          <span>REDIS GEO · DUAL-MODE CITY EXPLORER</span>
        </div>
        <h1 class="mt-1 font-serif text-2xl font-bold text-ink sm:text-3xl">街区附近探索</h1>
        <p class="mt-1 text-xs text-stone sm:text-sm">
          支持全部分类、人均价格带与地图视口矩形联动，发现杭州街区里的独立好店
        </p>
      </div>

      <UiTabs
        :model-value="sortBy"
        :options="sortOptions"
        @update:model-value="sortBy = $event as '' | 'score' | 'comments'"
      />
    </div>

    <!-- Category Pills (Including "全部") -->
    <div class="no-scrollbar flex items-center gap-2 overflow-x-auto pb-1">
      <button
        type="button"
        class="inline-flex shrink-0 cursor-pointer items-center gap-1.5 rounded-full border px-3.5 py-1.5 text-xs font-medium transition-all"
        :class="
          activeTypeId === '0'
            ? 'border-ink bg-ink text-paper shadow-xs'
            : 'border-subtle bg-surface text-ink hover:bg-muted'
        "
        @click="selectType('0')"
      >
        <Sparkles class="h-3.5 w-3.5" />
        <span>全部分类</span>
      </button>

      <button
        v-for="t in types || []"
        :key="t.id"
        type="button"
        class="inline-flex shrink-0 cursor-pointer items-center gap-2 rounded-full border px-3.5 py-1.5 text-xs font-medium transition-all"
        :class="
          activeTypeId === t.id
            ? 'border-ink bg-ink text-paper shadow-xs'
            : 'border-subtle bg-surface text-ink hover:bg-muted'
        "
        @click="selectType(t.id)"
      >
        <img :src="resolveImage(t.icon)" :alt="t.name" loading="lazy" decoding="async" class="h-4 w-4 rounded-sm" />
        <span>{{ t.name }}</span>
      </button>
    </div>

    <!-- Price Range Filter Pills + Active Viewport Chip -->
    <div class="flex flex-wrap items-center justify-between gap-3">
      <div class="flex flex-wrap items-center gap-1.5">
        <span class="inline-flex items-center gap-1 text-xs text-stone">
          <Filter class="h-3.5 w-3.5" />
          人均预算：
        </span>
        <button
          v-for="band in priceBands"
          :key="band.key"
          type="button"
          class="cursor-pointer rounded-full border px-3 py-1 text-xs font-medium transition-colors"
          :class="
            activePriceKey === band.key
              ? 'border-terracotta bg-terracotta/12 text-terracotta'
              : 'border-subtle bg-surface text-stone hover:bg-muted hover:text-ink'
          "
          @click="activePriceKey = band.key"
        >
          {{ band.label }}
        </button>
      </div>

      <div v-if="viewportBounds" class="flex items-center gap-2">
        <UiBadge variant="terracotta">
          当前视口：{{ viewportBounds.label || '矩形范围检索' }}
        </UiBadge>
        <button
          type="button"
          class="inline-flex cursor-pointer items-center gap-1 text-xs text-stone hover:text-ink"
          @click="handleResetViewport"
        >
          <RotateCcw class="h-3 w-3" />
          <span>恢复全城</span>
        </button>
      </div>
    </div>

    <!-- Left List + Right Dual-Mode Map Split View -->
    <div class="grid items-start gap-6 lg:grid-cols-12">
      <div class="space-y-3.5 lg:col-span-7">
        <template v-if="isLoading">
          <UiSkeleton v-for="n in 4" :key="n" class="h-32 w-full rounded-2xl" />
        </template>

        <UiEmptyState
          v-else-if="!shops || shops.length === 0"
          title="当前筛选条件下暂无好店"
          description="试试放宽人均价格带、切换全部分类或重置地图视口。"
        />

        <UiCard
          v-for="shop in shops"
          v-else
          :key="shop.id"
          hoverable
          class="flex cursor-pointer gap-4 p-4 transition-all"
          :class="
            activeShopId === shop.id
              ? 'border-terracotta/70 bg-muted/40 ring-2 ring-terracotta/25'
              : ''
          "
          @mouseenter="activeShopId = shop.id"
          @mouseleave="activeShopId = null"
          @click="goShop(shop)"
        >
          <img
            :src="resolveImage(shop.cover || shop.images.split(',')[0])"
            :alt="shop.name"
            class="h-24 w-28 shrink-0 rounded-xl object-cover sm:h-28 sm:w-36"
            loading="lazy"
            decoding="async"
          />
          <div class="flex min-w-0 flex-1 flex-col justify-between">
            <div>
              <div class="flex items-start justify-between gap-2">
                <h2 class="truncate font-serif text-base font-bold text-ink sm:text-lg">
                  {{ shop.name }}
                </h2>
                <UiBadge variant="moss" class="shrink-0 tabular-nums">
                  <Star class="h-3 w-3 fill-current" />
                  {{ formatShopScore(shop.score) }}
                </UiBadge>
              </div>
              <p v-if="shop.intro" class="mt-1 line-clamp-2 text-xs leading-relaxed text-stone">
                {{ shop.intro }}
              </p>
            </div>

            <div class="mt-2 flex flex-wrap items-center justify-between gap-2 text-xs text-stone">
              <span class="inline-flex items-center gap-1">
                <MapPin class="h-3.5 w-3.5 text-terracotta" />
                {{ shop.area || shop.address }}
                <template v-if="shop.distance != null">
                  · {{ formatDistance(shop.distance) }}
                </template>
              </span>
              <span v-if="shop.avgPrice" class="font-mono font-medium text-ink tabular-nums">
                ¥{{ shop.avgPrice }}/人
              </span>
            </div>
          </div>
        </UiCard>
      </div>

      <div class="lg:sticky lg:top-22 lg:col-span-5">
        <CityExploreMap
          :shops="shops || []"
          :active-shop-id="activeShopId"
          :viewport-active="Boolean(viewportBounds)"
          @hover-shop="activeShopId = $event"
          @select-shop="goShop"
          @search-bounds="handleSearchBounds"
          @reset-viewport="handleResetViewport"
        />
      </div>
    </div>
  </div>
</template>
