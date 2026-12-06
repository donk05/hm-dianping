<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { Compass, Crosshair, MapPin, Minus, Plus, RotateCcw, Search, Star } from 'lucide-vue-next'
import type { Shop } from '@/api/types'
import { formatShopScore } from '@/lib/utils'
import { useUiStore } from '@/stores/ui'

export interface MapViewportBounds {
  minX: number
  maxX: number
  minY: number
  maxY: number
  label?: string
}

const props = defineProps<{
  shops: Shop[]
  activeShopId?: string | null
  viewportActive?: boolean
}>()

const emit = defineEmits<{
  selectShop: [shop: Shop]
  hoverShop: [shopId: string | null]
  searchBounds: [bounds: MapViewportBounds]
  resetViewport: []
}>()

const uiStore = useUiStore()
const amapKey = (import.meta.env.VITE_AMAP_KEY || '').trim()
const amapSecurityCode = (import.meta.env.VITE_AMAP_SECURITY_JS_CODE || '').trim()
const amapContainerRef = ref<HTMLDivElement | null>(null)
const mapMode = ref<'amap' | 'svg'>(amapKey ? 'amap' : 'svg')
const amapReady = ref(false)
const pendingBounds = ref<MapViewportBounds | null>(null)
const activeDistrictId = ref<string>('all')
const svgZoom = ref(1)

let amapInstance: any = null
let amapMarkers: Map<string, any> = new Map()

const hangzhouDistricts: Array<{ id: string; label: string; bounds: MapViewportBounds | null }> = [
  { id: 'all', label: '全城视野', bounds: null },
  {
    id: 'westlake',
    label: '西湖·湖滨',
    bounds: { minX: 120.115, maxX: 120.185, minY: 30.225, maxY: 30.285, label: '西湖·湖滨' },
  },
  {
    id: 'tianmuli',
    label: '天目里·城西',
    bounds: { minX: 120.04, maxX: 120.125, minY: 30.25, maxY: 30.315, label: '天目里·城西' },
  },
  {
    id: 'canal',
    label: '大运河·拱宸桥',
    bounds: { minX: 120.12, maxX: 120.185, minY: 30.29, maxY: 30.355, label: '大运河·拱宸桥' },
  },
  {
    id: 'imperial',
    label: '南宋御街·凤凰山',
    bounds: { minX: 120.145, maxX: 120.225, minY: 30.195, maxY: 30.26, label: '南宋御街·凤凰山' },
  },
]

const defaultFullBounds: MapViewportBounds = {
  minX: 120.03,
  maxX: 120.23,
  minY: 30.185,
  maxY: 30.36,
}

const activeBounds = computed<MapViewportBounds>(() => {
  const preset = hangzhouDistricts.find((d) => d.id === activeDistrictId.value)?.bounds
  const base = preset || defaultFullBounds
  if (svgZoom.value <= 1) return base
  const cx = (base.minX + base.maxX) / 2
  const cy = (base.minY + base.maxY) / 2
  const halfW = (base.maxX - base.minX) / (2 * svgZoom.value)
  const halfH = (base.maxY - base.minY) / (2 * svgZoom.value)
  return {
    minX: Number((cx - halfW).toFixed(5)),
    maxX: Number((cx + halfW).toFixed(5)),
    minY: Number((cy - halfH).toFixed(5)),
    maxY: Number((cy + halfH).toFixed(5)),
    label: preset?.label || '自定义缩放视口',
  }
})

const activeShop = computed(
  () => props.shops.find((s) => s.id === props.activeShopId) || null
)

/**
 * 内置 SVG 杭州城市街区坐标雷达（G4 规范回退视图）：
 * 支持真实经纬度投影、街区视口联动与列表双向高亮
 */
const projectedPins = computed(() => {
  if (props.shops.length === 0) return []
  const b = activeBounds.value
  const xs = props.shops.map((s) => s.x).filter(Boolean)
  const ys = props.shops.map((s) => s.y).filter(Boolean)
  const minX = activeDistrictId.value === 'all' && svgZoom.value === 1 ? Math.min(...xs, b.minX) - 0.01 : b.minX
  const maxX = activeDistrictId.value === 'all' && svgZoom.value === 1 ? Math.max(...xs, b.maxX) + 0.01 : b.maxX
  const minY = activeDistrictId.value === 'all' && svgZoom.value === 1 ? Math.min(...ys, b.minY) - 0.01 : b.minY
  const maxY = activeDistrictId.value === 'all' && svgZoom.value === 1 ? Math.max(...ys, b.maxY) + 0.01 : b.maxY

  return props.shops.map((shop) => {
    const rawX = 56 + ((shop.x - minX) / Math.max(0.01, maxX - minX)) * 488
    const rawY = 368 - ((shop.y - minY) / Math.max(0.01, maxY - minY)) * 316
    return {
      shop,
      x: Math.max(36, Math.min(564, Math.round(rawX))),
      y: Math.max(38, Math.min(392, Math.round(rawY))),
      active: props.activeShopId === shop.id,
    }
  })
})

function loadAmapScript(): Promise<any> {
  return new Promise((resolve, reject) => {
    const win = window as any
    if (win.AMap) {
      resolve(win.AMap)
      return
    }
    if (amapSecurityCode) {
      win._AMapSecurityConfig = { securityJsCode: amapSecurityCode }
    }
    const existing = document.getElementById('corner-amap-sdk')
    if (existing) {
      existing.addEventListener('load', () => resolve(win.AMap))
      existing.addEventListener('error', reject)
      return
    }
    const script = document.createElement('script')
    script.id = 'corner-amap-sdk'
    script.src = `https://webapi.amap.com/maps?v=2.0&key=${encodeURIComponent(amapKey)}`
    script.async = true
    script.onload = () => {
      if (win.AMap) resolve(win.AMap)
      else reject(new Error('AMap global unavailable'))
    }
    script.onerror = () => reject(new Error('Failed to load AMap SDK'))
    document.head.appendChild(script)
  })
}

function buildAmapMarkerHtml(shop: Shop, active: boolean): string {
  const bg = active ? '#C84B31' : '#1C1B19'
  const scale = active ? 'transform: scale(1.12); z-index: 20;' : ''
  const priceText = shop.avgPrice ? ` ¥${shop.avgPrice}` : ''
  return `<div style="display:inline-flex;align-items:center;gap:4px;padding:4px 10px;border-radius:999px;background:${bg};color:#F7F4EE;font-size:11px;font-weight:700;white-space:nowrap;box-shadow:0 4px 12px rgba(0,0,0,0.22);border:1.5px solid rgba(255,255,255,0.75);transition:all 150ms;${scale}">★${formatShopScore(shop.score)}${priceText}</div>`
}

function syncAmapMarkers() {
  const win = window as any
  if (!amapInstance || !win.AMap) return
  amapMarkers.forEach((m) => amapInstance.remove(m))
  amapMarkers.clear()

  for (const shop of props.shops) {
    if (!shop.x || !shop.y) continue
    const isActive = props.activeShopId === shop.id
    const marker = new win.AMap.Marker({
      position: [shop.x, shop.y],
      content: buildAmapMarkerHtml(shop, isActive),
      offset: new win.AMap.Pixel(-32, -16),
      zIndex: isActive ? 120 : 100,
    })
    marker.on('mouseover', () => emit('hoverShop', shop.id))
    marker.on('mouseout', () => emit('hoverShop', null))
    marker.on('click', () => emit('selectShop', shop))
    amapInstance.add(marker)
    amapMarkers.set(shop.id, marker)
  }
}

function updateAmapActiveMarker(activeId: string | null | undefined) {
  for (const shop of props.shops) {
    const marker = amapMarkers.get(shop.id)
    if (!marker) continue
    const isActive = shop.id === activeId
    marker.setContent(buildAmapMarkerHtml(shop, isActive))
    marker.setzIndex(isActive ? 120 : 100)
  }
}

async function initAmap() {
  if (!amapKey || !amapContainerRef.value) {
    mapMode.value = 'svg'
    return
  }
  try {
    const AMap = await loadAmapScript()
    amapInstance = new AMap.Map(amapContainerRef.value, {
      zoom: 12,
      center: [120.155, 30.274],
      mapStyle: uiStore.isDark ? 'amap://styles/dark' : 'amap://styles/whitesmoke',
      resizeEnable: true,
    })
    const syncViewportBounds = () => {
      if (!amapInstance) return
      const b = amapInstance.getBounds?.()
      if (!b) return
      const sw = b.getSouthWest()
      const ne = b.getNorthEast()
      if (sw && ne) {
        pendingBounds.value = {
          minX: Number(sw.lng.toFixed(5)),
          maxX: Number(ne.lng.toFixed(5)),
          minY: Number(sw.lat.toFixed(5)),
          maxY: Number(ne.lat.toFixed(5)),
          label: '高德当前视口',
        }
      }
    }
    amapInstance.on('moveend', syncViewportBounds)
    amapInstance.on('zoomend', syncViewportBounds)
    amapReady.value = true
    syncAmapMarkers()
  } catch {
    mapMode.value = 'svg'
    amapReady.value = false
  }
}

onMounted(() => {
  if (amapKey) {
    initAmap()
  }
})

onUnmounted(() => {
  if (amapInstance) {
    amapInstance.destroy()
    amapInstance = null
  }
  amapMarkers.clear()
})

watch(
  () => props.shops,
  () => {
    if (mapMode.value === 'amap' && amapReady.value) {
      syncAmapMarkers()
    }
  }
)

watch(
  () => props.activeShopId,
  (val) => {
    if (mapMode.value === 'amap' && amapReady.value) {
      updateAmapActiveMarker(val)
    }
  }
)

watch(
  () => uiStore.isDark,
  (dark) => {
    if (mapMode.value === 'amap' && amapInstance) {
      amapInstance.setMapStyle?.(dark ? 'amap://styles/dark' : 'amap://styles/whitesmoke')
    }
  }
)

function selectDistrict(districtId: string) {
  activeDistrictId.value = districtId
  svgZoom.value = 1
  const found = hangzhouDistricts.find((d) => d.id === districtId)
  if (!found || !found.bounds) {
    pendingBounds.value = null
    if (mapMode.value === 'amap' && amapInstance) {
      amapInstance.setZoomAndCenter(12, [120.155, 30.274])
    }
    emit('resetViewport')
    return
  }
  if (mapMode.value === 'amap' && amapInstance) {
    const cx = (found.bounds.minX + found.bounds.maxX) / 2
    const cy = (found.bounds.minY + found.bounds.maxY) / 2
    amapInstance.setZoomAndCenter(13.5, [cx, cy])
  }
  pendingBounds.value = found.bounds
  emit('searchBounds', found.bounds)
}

function adjustSvgZoom(delta: number) {
  const next = Math.max(1, Math.min(2.2, Number((svgZoom.value + delta).toFixed(2))))
  svgZoom.value = next
  if (next > 1) {
    pendingBounds.value = activeBounds.value
  } else if (activeDistrictId.value === 'all') {
    pendingBounds.value = null
  }
}

function triggerViewportSearch() {
  const b = pendingBounds.value || activeBounds.value
  emit('searchBounds', b)
}

function handleReset() {
  activeDistrictId.value = 'all'
  svgZoom.value = 1
  pendingBounds.value = null
  if (mapMode.value === 'amap' && amapInstance) {
    amapInstance.setZoomAndCenter(12, [120.155, 30.274])
  }
  emit('resetViewport')
}
</script>

<template>
  <div class="relative overflow-hidden rounded-3xl border border-subtle bg-surface shadow-sm">
    <!-- Top Header Bar -->
    <div class="flex items-center justify-between border-b border-subtle px-4 py-3 text-xs">
      <div class="flex items-center gap-2 font-medium text-ink">
        <Compass class="h-4 w-4 text-terracotta" />
        <span>杭州街区双模探索图</span>
      </div>
      <div class="flex items-center gap-2">
        <span
          class="rounded-full border border-subtle bg-muted/70 px-2 py-0.5 font-mono text-[10px] text-stone"
        >
          {{ mapMode === 'amap' && amapReady ? 'AMAP JS API 2.0' : 'SVG STREET RADAR' }}
        </span>
      </div>
    </div>

    <!-- District Quick-Jump Bar (Works in BOTH AMap & SVG modes) -->
    <div
      class="no-scrollbar flex items-center gap-1.5 overflow-x-auto border-b border-subtle/80 bg-muted/30 px-3 py-2"
    >
      <button
        v-for="d in hangzhouDistricts"
        :key="d.id"
        type="button"
        class="shrink-0 cursor-pointer rounded-full px-2.5 py-1 text-[11px] font-medium transition-colors"
        :class="
          activeDistrictId === d.id
            ? 'bg-ink text-paper'
            : 'bg-surface text-stone hover:bg-muted hover:text-ink'
        "
        @click="selectDistrict(d.id)"
      >
        {{ d.label }}
      </button>
    </div>

    <!-- Map Canvas Container -->
    <div class="relative h-[360px] w-full sm:h-[440px]">
      <!-- Mode A: AMap JS API 2.0 -->
      <div
        v-show="mapMode === 'amap'"
        ref="amapContainerRef"
        class="h-full w-full"
        aria-label="高德杭州探索地图"
      />

      <!-- Mode B: Enhanced Interactive SVG Street Radar Fallback -->
      <svg
        v-if="mapMode === 'svg'"
        viewBox="0 0 600 420"
        class="h-full w-full bg-paper select-none"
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

        <!-- Viewport Frame when filtering by bounds -->
        <rect
          v-if="viewportActive || svgZoom > 1"
          x="24"
          y="22"
          width="552"
          height="376"
          rx="18"
          fill="none"
          class="stroke-terracotta/45"
          stroke-width="1.5"
          stroke-dasharray="6 4"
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
        <text x="90" y="215" class="fill-stone/55 text-[11px] font-medium">天目里</text>
        <text x="215" y="280" class="fill-moss/70 text-[11px] font-medium">西湖景区</text>
        <text x="315" y="95" class="fill-stone/55 text-[11px] font-medium">大运河 · 拱宸桥</text>
        <text x="355" y="265" class="fill-stone/55 text-[11px] font-medium">湖滨 · 南宋御街</text>

        <!-- Interactive Shop Pins -->
        <g
          v-for="pin in projectedPins"
          :key="pin.shop.id"
          class="cursor-pointer transition-transform duration-150"
          @mouseenter="emit('hoverShop', pin.shop.id)"
          @mouseleave="emit('hoverShop', null)"
          @click="emit('selectShop', pin.shop)"
        >
          <circle
            v-if="pin.active"
            :cx="pin.x"
            :cy="pin.y"
            r="18"
            class="fill-terracotta/25 animate-ping"
          />
          <rect
            :x="pin.x - 27"
            :y="pin.y - 28"
            width="54"
            height="21"
            rx="10.5"
            :class="pin.active ? 'fill-terracotta' : 'fill-ink'"
          />
          <text
            :x="pin.x"
            :y="pin.y - 13.5"
            text-anchor="middle"
            :class="pin.active ? 'fill-white font-mono text-[10px] font-bold' : 'fill-paper font-mono text-[10px] font-bold'"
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

      <!-- Floating Viewport Search Trigger -->
      <div class="absolute top-3 left-1/2 z-10 flex -translate-x-1/2 items-center gap-2">
        <button
          type="button"
          class="inline-flex cursor-pointer items-center gap-1.5 rounded-full border border-subtle bg-surface/95 px-3.5 py-1.5 text-xs font-semibold text-ink shadow-md backdrop-blur-md transition-all hover:border-terracotta hover:text-terracotta"
          @click="triggerViewportSearch"
        >
          <Search class="h-3.5 w-3.5 text-terracotta" />
          <span>在此视口内搜索</span>
        </button>

        <button
          v-if="viewportActive"
          type="button"
          aria-label="重置地图视口"
          class="inline-flex cursor-pointer items-center gap-1 rounded-full border border-subtle bg-surface/95 px-2.5 py-1.5 text-[11px] text-stone shadow-md backdrop-blur-md hover:text-ink"
          @click="handleReset"
        >
          <RotateCcw class="h-3 w-3" />
          <span>重置</span>
        </button>
      </div>

      <!-- SVG Zoom Controls -->
      <div
        v-if="mapMode === 'svg'"
        class="absolute right-3 bottom-3 z-10 flex flex-col overflow-hidden rounded-xl border border-subtle bg-surface/90 shadow-sm backdrop-blur-md"
      >
        <button
          type="button"
          aria-label="放大街区视图"
          class="flex h-8 w-8 cursor-pointer items-center justify-center text-ink transition-colors hover:bg-muted"
          @click="adjustSvgZoom(0.3)"
        >
          <Plus class="h-3.5 w-3.5" />
        </button>
        <div class="h-px bg-subtle" />
        <button
          type="button"
          aria-label="缩小街区视图"
          class="flex h-8 w-8 cursor-pointer items-center justify-center text-ink transition-colors hover:bg-muted"
          @click="adjustSvgZoom(-0.3)"
        >
          <Minus class="h-3.5 w-3.5" />
        </button>
      </div>

      <!-- Hover Active Shop Floating Card -->
      <div
        v-if="activeShop"
        class="pointer-events-none absolute right-14 bottom-3 left-3 z-10 rounded-2xl border border-subtle bg-surface/95 p-3 shadow-lg backdrop-blur-md"
      >
        <div class="flex items-center justify-between gap-2">
          <div class="truncate font-serif text-sm font-bold text-ink">
            {{ activeShop.name }}
          </div>
          <span class="inline-flex shrink-0 items-center gap-0.5 font-mono text-xs font-semibold text-moss">
            <Star class="h-3 w-3 fill-current" />
            {{ formatShopScore(activeShop.score) }}
          </span>
        </div>
        <div class="mt-1 flex items-center justify-between text-[11px] text-stone">
          <span class="truncate">{{ activeShop.area || activeShop.address }}</span>
          <span v-if="activeShop.avgPrice" class="shrink-0 font-mono text-ink tabular-nums">
            ¥{{ activeShop.avgPrice }}/人
          </span>
        </div>
      </div>
    </div>

    <!-- Footer Status Strip -->
    <div
      class="flex items-center justify-between border-t border-subtle bg-muted/40 px-4 py-2 text-[11px] text-stone"
    >
      <span class="inline-flex items-center gap-1">
        <Crosshair v-if="viewportActive" class="h-3 w-3 text-terracotta" />
        <MapPin v-else class="h-3 w-3 text-terracotta" />
        {{
          viewportActive
            ? '已开启视口矩形检索 · 悬停坐标可双向定位店铺'
            : '悬停或点击坐标胶囊可与左侧列表双向联动'
        }}
      </span>
      <span class="font-mono tabular-nums">{{ shops.length }} 处角落</span>
    </div>
  </div>
</template>
