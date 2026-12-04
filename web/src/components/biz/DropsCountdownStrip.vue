<script setup lang="ts">
import { useRouter } from 'vue-router'
import dayjs from 'dayjs'
import { ArrowRight, Flame, Timer } from 'lucide-vue-next'
import type { Voucher } from '@/api/types'
import { formatFenToYuan, resolveImage } from '@/lib/utils'
import { useServerClockStore } from '@/stores/serverClock'
import UiBadge from '@/components/ui/UiBadge.vue'
import UiProgress from '@/components/ui/UiProgress.vue'

const props = defineProps<{
  drops: Voucher[]
}>()

const router = useRouter()
const clockStore = useServerClockStore()

function getDropState(v: Voucher) {
  if (v.type !== 1) return 'ORDINARY'
  const now = clockStore.nowMillis
  const begin = v.beginTime ? dayjs(v.beginTime).valueOf() : 0
  const end = v.endTime ? dayjs(v.endTime).valueOf() : Number.MAX_SAFE_INTEGER
  if (begin > now) return 'UPCOMING'
  if (end <= now) return 'ENDED'
  if ((v.stock ?? 0) <= 0) return 'SOLD_OUT'
  return 'LIVE'
}

function formatCountdown(v: Voucher): string {
  const now = clockStore.nowMillis
  const state = getDropState(v)
  const target =
    state === 'UPCOMING' && v.beginTime
      ? dayjs(v.beginTime).valueOf()
      : v.endTime
        ? dayjs(v.endTime).valueOf()
        : 0
  const diffSec = Math.max(0, Math.floor((target - now) / 1000))
  const hours = String(Math.floor(diffSec / 3600)).padStart(2, '0')
  const mins = String(Math.floor((diffSec % 3600) / 60)).padStart(2, '0')
  const secs = String(diffSec % 60).padStart(2, '0')
  return `${hours}:${mins}:${secs}`
}

function calcSoldPercent(v: Voucher): number {
  const init = v.initStock && v.initStock > 0 ? v.initStock : (v.stock ?? 0)
  if (init <= 0) return 0
  const remain = Math.max(0, v.stock ?? 0)
  return Math.min(100, Math.max(0, Math.round(((init - remain) / init) * 100)))
}
</script>

<template>
  <section v-if="props.drops.length > 0" class="space-y-4">
    <div class="flex flex-wrap items-end justify-between gap-3">
      <div class="flex items-center gap-3">
        <span
          class="inline-flex h-8 w-8 items-center justify-center rounded-xl bg-terracotta text-white"
        >
          <Flame class="h-4 w-4" />
        </span>
        <div>
          <div class="flex items-center gap-2">
            <h2 class="font-serif text-xl font-bold text-ink sm:text-2xl">限时好价 · LIVE DROPS</h2>
            <UiBadge variant="terracotta" class="font-mono text-[10px]">
              REDIS LUA · ROCKETMQ
            </UiBadge>
          </div>
          <p class="text-xs text-stone">主理人限定赏味套餐与看展礼遇，整点限量发售</p>
        </div>
      </div>

      <RouterLink
        to="/drops"
        class="inline-flex items-center gap-1 text-xs font-semibold text-terracotta hover:underline"
      >
        <span>进入发售日历</span>
        <ArrowRight class="h-3.5 w-3.5" />
      </RouterLink>
    </div>

    <!-- SNKRS-inspired High-Contrast Editorial Drop Strip -->
    <div class="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
      <div
        v-for="item in props.drops.slice(0, 4)"
        :key="item.id"
        class="group relative flex cursor-pointer flex-col justify-between overflow-hidden rounded-2xl border border-subtle bg-surface p-4 transition-all duration-300 hover:-translate-y-0.5 hover:border-terracotta/45 hover:shadow-lg"
        @click="router.push(`/shop/${item.shopId}`)"
      >
        <div>
          <div class="flex items-center justify-between gap-2">
            <span
              class="inline-flex items-center gap-1 rounded-md px-2 py-0.5 font-mono text-[11px] font-bold tracking-wider uppercase"
              :class="
                getDropState(item) === 'LIVE'
                  ? 'bg-terracotta text-white'
                  : getDropState(item) === 'UPCOMING'
                    ? 'bg-ink text-paper'
                    : 'bg-muted text-stone'
              "
            >
              {{
                getDropState(item) === 'LIVE'
                  ? 'LIVE 发售中'
                  : getDropState(item) === 'UPCOMING'
                    ? 'UPCOMING 即将开售'
                    : getDropState(item) === 'SOLD_OUT'
                      ? 'SOLD OUT 已抢光'
                      : 'FEATURED 礼遇'
              }}
            </span>

            <span
              v-if="item.type === 1"
              class="inline-flex items-center gap-1 font-mono text-xs font-semibold text-ink tabular-nums"
            >
              <Timer class="h-3.5 w-3.5 text-terracotta" />
              {{ formatCountdown(item) }}
            </span>
          </div>

          <div class="mt-3.5 flex items-start gap-3">
            <img
              :src="resolveImage(item.cover)"
              :alt="item.title"
              class="h-14 w-14 shrink-0 rounded-xl object-cover"
              loading="lazy"
            />
            <div class="min-w-0 flex-1">
              <div class="truncate text-[11px] font-medium text-stone">
                {{ item.shopName || '城隅严选商户' }}
                <span v-if="item.shopArea">· {{ item.shopArea }}</span>
              </div>
              <h3
                class="mt-0.5 line-clamp-2 text-sm leading-snug font-semibold text-ink group-hover:text-terracotta"
              >
                {{ item.title }}
              </h3>
            </div>
          </div>
        </div>

        <div class="mt-4 pt-3 border-t border-dashed border-subtle">
          <div v-if="item.type === 1" class="mb-2.5 space-y-1">
            <div class="flex items-center justify-between text-[11px] text-stone tabular-nums">
              <span>已抢 {{ calcSoldPercent(item) }}%</span>
              <span>仅剩 {{ item.stock ?? 0 }} / {{ item.initStock ?? item.stock ?? 0 }} 份</span>
            </div>
            <UiProgress :value="calcSoldPercent(item)" tone="terracotta" />
          </div>

          <div class="flex items-baseline justify-between">
            <div class="flex items-baseline gap-1.5 tabular-nums">
              <span class="font-mono text-xs font-bold text-terracotta">¥</span>
              <span class="font-mono text-xl font-bold text-terracotta">
                {{ formatFenToYuan(item.payValue) }}
              </span>
              <span class="font-mono text-xs text-stone line-through">
                ¥{{ formatFenToYuan(item.actualValue) }}
              </span>
            </div>

            <span
              class="rounded-full bg-ink px-3 py-1 text-xs font-medium text-paper transition-colors group-hover:bg-terracotta group-hover:text-white"
            >
              {{ getDropState(item) === 'UPCOMING' ? '抢先预览' : '前往抢购' }}
            </span>
          </div>
        </div>
      </div>
    </div>
  </section>
</template>
