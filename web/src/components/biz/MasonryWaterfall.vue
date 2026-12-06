<script setup lang="ts">
import { computed } from 'vue'
import { useWindowSize } from '@vueuse/core'
import type { Blog } from '@/api/types'
import NoteCard from './NoteCard.vue'
import UiSkeleton from '@/components/ui/UiSkeleton.vue'

const props = withDefaults(
  defineProps<{
    items: Blog[]
    loading?: boolean
    maxCols?: 4 | 5
  }>(),
  {
    loading: false,
    maxCols: 4,
  }
)

const emit = defineEmits<{
  select: [blog: Blog]
  toggleLike: [blog: Blog]
}>()

const { width } = useWindowSize()

const columnCount = computed(() => {
  const w = width.value || 1280
  if (w >= 1360) return props.maxCols
  if (w >= 1024) return 4
  if (w >= 768) return 3
  return 2
})

/**
 * 最短列贪心排布算法：根据真实 coverWidth/coverHeight 估算归一化卡片高度，消除列长失衡与布局跳动 (Zero CLS)
 */
const columns = computed<Blog[][]>(() => {
  const cols: Blog[][] = Array.from({ length: columnCount.value }, () => [])
  const heights = new Array<number>(columnCount.value).fill(0)

  for (const item of props.items) {
    const w = item.coverWidth && item.coverWidth > 0 ? item.coverWidth : 800
    const h = item.coverHeight && item.coverHeight > 0 ? item.coverHeight : 1000
    const clampedRatio = Math.min(1.85, Math.max(0.62, w / h))
    const normalizedCardHeight = 1 / clampedRatio + 0.36

    let minIdx = 0
    for (let i = 1; i < heights.length; i++) {
      if (heights[i] < heights[minIdx]) {
        minIdx = i
      }
    }
    cols[minIdx].push(item)
    heights[minIdx] += normalizedCardHeight
  }
  return cols
})

const skeletonRatios = [0.75, 1.0, 0.8, 0.72, 0.95, 0.78, 0.85, 0.74]
</script>

<template>
  <div>
    <!-- Shimmer Skeleton Columns Matching Exact Column Count -->
    <div
      v-if="props.loading && props.items.length === 0"
      class="grid gap-4 sm:gap-5"
      :style="{ gridTemplateColumns: `repeat(${columnCount}, minmax(0, 1fr))` }"
    >
      <div v-for="colIdx in columnCount" :key="colIdx" class="flex flex-col gap-4 sm:gap-5">
        <div
          v-for="rowIdx in 2"
          :key="rowIdx"
          class="overflow-hidden rounded-2xl border border-subtle/60 bg-surface"
        >
          <UiSkeleton
            class="w-full rounded-none"
            :style="{
              aspectRatio: `${skeletonRatios[(colIdx + rowIdx * 2) % skeletonRatios.length]}`,
            }"
          />
          <div class="space-y-2.5 p-3.5">
            <UiSkeleton class="h-4 w-11/12" />
            <UiSkeleton class="h-3.5 w-2/3" />
            <div class="flex items-center justify-between pt-1">
              <UiSkeleton class="h-5 w-20 rounded-full" />
              <UiSkeleton class="h-4 w-10 rounded-full" />
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- Shortest-Column Masonry Layout -->
    <div
      v-else
      class="grid items-start gap-4 sm:gap-5"
      :style="{ gridTemplateColumns: `repeat(${columnCount}, minmax(0, 1fr))` }"
    >
      <div
        v-for="(colItems, colIdx) in columns"
        :key="colIdx"
        class="flex flex-col gap-4 sm:gap-5"
      >
        <NoteCard
          v-for="blog in colItems"
          :key="blog.id"
          :blog="blog"
          @select="emit('select', $event)"
          @toggle-like="emit('toggleLike', $event)"
        />
      </div>
    </div>
  </div>
</template>
