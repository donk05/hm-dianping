<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { MapPin, Star } from 'lucide-vue-next'
import { useQuery } from '@tanstack/vue-query'
import { shopApi } from '@/api/modules/shop'
import type { Shop } from '@/api/types'
import { formatDistance, formatShopScore, resolveImage } from '@/lib/utils'
import CityExploreMap from '@/components/biz/CityExploreMap.vue'
import UiBadge from '@/components/ui/UiBadge.vue'
import UiCard from '@/components/ui/UiCard.vue'
import UiEmptyState from '@/components/ui/UiEmptyState.vue'
import UiSkeleton from '@/components/ui/UiSkeleton.vue'
import UiTabs from '@/components/ui/UiTabs.vue'

const route = useRoute()
const router = useRouter()

const activeTypeId = ref<string>(String(route.query.typeId || '1'))
const sortBy = ref<'' | 'score' | 'comments'>('score')
const hoveredShopId = ref<string | null>(null)

watch(
  () => route.query.typeId,
  (val) => {
    if (val) activeTypeId.value = String(val)
  }
)

const sortOptions = [
  { value: 'score', label: '口碑高分' },
  { value: 'comments', label: '人气热议' },
  { value: '', label: '距离优先' },
]

const { data: types } = useQuery({
  queryKey: ['shop-types'],
  queryFn: () => shopApi.getTypes(),
})

const { data: shops, isLoading } = useQuery({
  queryKey: computed(() => ['nearby-shops', activeTypeId.value, sortBy.value]),
  queryFn: () =>
    shopApi.getShopsByType({
      typeId: activeTypeId.value,
      current: 1,
      x: 120.155,
      y: 30.274,
      sortBy: sortBy.value,
      distance: 20000,
    }),
})

function selectType(id: string) {
  activeTypeId.value = id
  router.replace({ path: '/nearby', query: { typeId: id } })
}

function goShop(shop: Shop) {
  router.push(`/shop/${shop.id}`)
}
</script>

<template>
  <div class="space-y-6">
    <div class="flex flex-wrap items-end justify-between gap-4">
      <div>
        <h1 class="font-serif text-2xl font-bold text-ink sm:text-3xl">街区附近探索</h1>
        <p class="mt-1 text-xs text-stone sm:text-sm">
          基于 Redis GEO 空间索引与多维排序，探索杭州核心街区独立小店
        </p>
      </div>

      <UiTabs
        :model-value="sortBy"
        :options="sortOptions"
        @update:model-value="sortBy = $event as '' | 'score' | 'comments'"
      />
    </div>

    <!-- Category Pills -->
    <div v-if="types && types.length > 0" class="no-scrollbar flex items-center gap-2 overflow-x-auto pb-1">
      <button
        v-for="t in types"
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
        <img :src="resolveImage(t.icon)" :alt="t.name" class="h-4 w-4 rounded-sm" />
        <span>{{ t.name }}</span>
      </button>
    </div>

    <!-- Left List + Right Map Split View -->
    <div class="grid items-start gap-6 lg:grid-cols-12">
      <div class="space-y-3.5 lg:col-span-7">
        <template v-if="isLoading">
          <UiSkeleton v-for="n in 4" :key="n" class="h-32 w-full rounded-2xl" />
        </template>

        <UiEmptyState
          v-else-if="!shops || shops.length === 0"
          title="当前分类附近暂无店铺"
          description="尝试切换其它生活美学分类查看。"
        />

        <UiCard
          v-for="shop in shops"
          v-else
          :key="shop.id"
          hoverable
          class="flex cursor-pointer gap-4 p-4"
          @mouseenter="hoveredShopId = shop.id"
          @mouseleave="hoveredShopId = null"
          @click="goShop(shop)"
        >
          <img
            :src="resolveImage(shop.cover || shop.images.split(',')[0])"
            :alt="shop.name"
            class="h-24 w-28 shrink-0 rounded-xl object-cover sm:h-28 sm:w-36"
            loading="lazy"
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
                <template v-if="shop.distance">· {{ formatDistance(shop.distance) }}</template>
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
          :active-shop-id="hoveredShopId"
          @select-shop="goShop"
        />
      </div>
    </div>
  </div>
</template>
