<script setup lang="ts">
import { computed } from 'vue'
import { Compass, MapPin } from 'lucide-vue-next'
import type { Shop } from '@/api/types'
import { formatShopScore } from '@/lib/utils'

const props = defineProps<{
  shops: Shop[]
  activeShopId?: string | null
}>()

const emit = defineEmits<{
  selectShop: [shop: Shop]
}>()

const amapConfigured = Boolean(import.meta.env.VITE_AMAP_KEY)

/**
 * 内置 SVG 杭州城市街区坐标雷达（G4 规范回退视图）：
 * 将真实经纬度线性投影至矢量街区画布，带西湖与京杭大运河抽象水系肌理
 */
const projectedPins = computed(() => {
  if (props.shops.length === 0) return []
  const xs = props.shops.map((s) => s.x).filter(Boolean)
  const ys = props.shops.map((s) => s.y).filter(Boolean)
  const minX = Math.min(...xs, 120.04) - 0.015
  const maxX = Math.max(...xs, 120.22) + 0.015
  const minY = Math.min(...ys, 30.19) - 0.015
  const maxY = Math.max(...ys, 30.34) + 0.015

  return props.shops.map((shop) => {
    const px = 60 + ((shop.x - minX) / Math.max(0.01, maxX - minX)) * 480
    const py = 360 - ((shop.y - minY) / Math.max(0.01, maxY - minY)) * 300
    return {
      shop,
      x: Math.round(px),
      y: Math.round(py),
      active: props.activeShopId === shop.id,
    }
  })
})
</script>

<template>
  <div
    class="relative overflow-hidden rounded-3xl border border-subtle bg-surface shadow-sm"
  >
    <div class="flex items-center justify-between border-b border-subtle px-4 py-3 text-xs">
      <div class="flex items-center gap-2 font-medium text-ink">
        <Compass class="h-4 w-4 text-terracotta" />
        <span>杭州街区灵感坐标图</span>
      </div>
      <span class="font-mono text-[10px] text-stone">
        {{ amapConfigured ? 'AMAP 2.0 READY' : 'SVG STREET RADAR · GCJ-02' }}
      </span>
    </div>

    <svg
      viewBox="0 0 600 420"
      class="h-[340px] w-full bg-paper select-none sm:h-[420px]"
      role="img"
      aria-label="杭州商户坐标分布图"
    >
      <!-- Street Grid -->
      <g stroke="currentColor" class="text-subtle" stroke-width="1">
        <line x1="0" y1="84" x2="600" y2="84" stroke-dasharray="4 4" />
        <line x1="0" y1="168" x2="600" y2="168" stroke-dasharray="4 4" />
        <line x1="0" y1="252" x2="600" y2="252" stroke-dasharray="4 4" />
        <line x1="0" y1="336" x2="600" y2="336" stroke-dasharray="4 4" />
        <line x1="120" y1="0" x2="120" y2="420" stroke-dasharray="4 4" />
        <line x1="240" y1="0" x2="240" y2="420" stroke-dasharray="4 4" />
        <line x1="360" y1="0" x2="360" y2="420" stroke-dasharray="4 4" />
        <line x1="480" y1="0" x2="480" y2="420" stroke-dasharray="4 4" />
      </g>

      <!-- Abstract West Lake & Grand Canal Waterbodies -->
      <ellipse cx="235" cy="275" rx="68" ry="48" class="fill-moss/10 stroke-moss/25" />
      <path
        d="M 305 18 Q 318 110 296 195 T 335 405"
        fill="none"
        class="stroke-moss/20"
        stroke-width="16"
        stroke-linecap="round"
      />

      <!-- Radar Distance Rings -->
      <circle
        cx="300"
        cy="210"
        r="85"
        fill="none"
        class="stroke-terracotta/20"
        stroke-dasharray="3 5"
      />
      <circle
        cx="300"
        cy="210"
        r="155"
        fill="none"
        class="stroke-terracotta/12"
        stroke-dasharray="3 5"
      />

      <!-- District Watermarks -->
      <text x="95" y="215" class="fill-stone/55 text-[11px] font-medium">天目里</text>
      <text x="215" y="280" class="fill-moss/70 text-[11px] font-medium">西湖景区</text>
      <text x="315" y="95" class="fill-stone/55 text-[11px] font-medium">大运河 · 拱宸桥</text>
      <text x="355" y="265" class="fill-stone/55 text-[11px] font-medium">湖滨 · 南宋御街</text>

      <!-- Interactive Shop Pins -->
      <g
        v-for="pin in projectedPins"
        :key="pin.shop.id"
        class="cursor-pointer transition-transform duration-200"
        @click="emit('selectShop', pin.shop)"
      >
        <circle
          v-if="pin.active"
          :cx="pin.x"
          :cy="pin.y"
          r="18"
          class="fill-terracotta/20 animate-ping"
        />
        <rect
          :x="pin.x - 24"
          :y="pin.y - 26"
          width="48"
          height="20"
          rx="10"
          :class="pin.active ? 'fill-terracotta' : 'fill-ink'"
        />
        <text
          :x="pin.x"
          :y="pin.y - 12"
          text-anchor="middle"
          class="fill-paper font-mono text-[10px] font-bold"
        >
          ★{{ formatShopScore(pin.shop.score) }}
        </text>
        <circle
          :cx="pin.x"
          :cy="pin.y"
          :r="pin.active ? 6 : 4.5"
          :class="pin.active ? 'fill-terracotta stroke-surface' : 'fill-amber stroke-surface'"
          stroke-width="2"
        />
      </g>
    </svg>

    <div
      class="flex items-center justify-between border-t border-subtle bg-muted/40 px-4 py-2 text-[11px] text-stone"
    >
      <span class="inline-flex items-center gap-1">
        <MapPin class="h-3 w-3 text-terracotta" />
        点击坐标胶囊可直达对应店铺主页
      </span>
      <span class="tabular-nums">共标注 {{ projectedPins.length }} 处角落</span>
    </div>
  </div>
</template>
