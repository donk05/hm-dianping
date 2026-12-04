<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import dayjs from 'dayjs'
import { Flame, Timer } from 'lucide-vue-next'
import { useQuery } from '@tanstack/vue-query'
import { homeApi } from '@/api/modules/home'
import type { Voucher } from '@/api/types'
import { formatFenToYuan, resolveImage } from '@/lib/utils'
import { useServerClockStore } from '@/stores/serverClock'
import UiBadge from '@/components/ui/UiBadge.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiCard from '@/components/ui/UiCard.vue'
import UiProgress from '@/components/ui/UiProgress.vue'
import UiSkeleton from '@/components/ui/UiSkeleton.vue'

const router = useRouter()
const clockStore = useServerClockStore()

const { data: homeFeed, isLoading } = useQuery({
  queryKey: ['home-feed'],
  queryFn: () => homeApi.getHomeFeed(),
})

const drops = computed(() => homeFeed.value?.liveDrops || [])

function getState(v: Voucher) {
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
  const state = getState(v)
  const target =
    state === 'UPCOMING' && v.beginTime
      ? dayjs(v.beginTime).valueOf()
      : v.endTime
        ? dayjs(v.endTime).valueOf()
        : 0
  const diffSec = Math.max(0, Math.floor((target - now) / 1000))
  const h = String(Math.floor(diffSec / 3600)).padStart(2, '0')
  const m = String(Math.floor((diffSec % 3600) / 60)).padStart(2, '0')
  const s = String(diffSec % 60).padStart(2, '0')
  return `${h}:${m}:${s}`
}

function calcSoldPercent(v: Voucher): number {
  const init = v.initStock && v.initStock > 0 ? v.initStock : (v.stock ?? 0)
  if (init <= 0) return 0
  return Math.min(100, Math.max(0, Math.round(((init - (v.stock ?? 0)) / init) * 100)))
}
</script>

<template>
  <div class="space-y-8">
    <section
      class="relative overflow-hidden rounded-3xl border border-subtle bg-[#161514] px-6 py-10 text-[#F5F3EE] sm:px-10"
    >
      <div class="max-w-2xl space-y-3">
        <UiBadge variant="solidTerracotta" class="font-mono text-[11px] tracking-widest">
          CORNER DROPS CALENDAR
        </UiBadge>
        <h1 class="font-serif text-3xl font-bold tracking-wide sm:text-4xl">
          限时好价发售日历
        </h1>
        <p class="text-xs leading-relaxed text-[#B8B2A8] sm:text-sm">
          精选杭州独立主理人好店限定赏味套餐与展览通票。采用服务端毫秒校时与 Redis Lua + RocketMQ 异步削峰引擎保障公平抢购。
        </p>
      </div>
    </section>

    <div v-if="isLoading" class="grid gap-5 md:grid-cols-2">
      <UiSkeleton v-for="n in 4" :key="n" class="h-48 w-full rounded-3xl" />
    </div>

    <div v-else class="grid gap-5 md:grid-cols-2">
      <UiCard
        v-for="item in drops"
        :key="item.id"
        hoverable
        class="flex flex-col justify-between p-6"
      >
        <div>
          <div class="flex items-center justify-between gap-2">
            <div class="flex items-center gap-2">
              <span
                class="inline-flex items-center gap-1 rounded-md px-2.5 py-0.5 font-mono text-xs font-bold uppercase"
                :class="
                  getState(item) === 'LIVE'
                    ? 'bg-terracotta text-white'
                    : getState(item) === 'UPCOMING'
                      ? 'bg-ink text-paper'
                      : 'bg-muted text-stone'
                "
              >
                <Flame v-if="getState(item) === 'LIVE'" class="h-3 w-3" />
                {{
                  getState(item) === 'LIVE'
                    ? 'LIVE 正在发售'
                    : getState(item) === 'UPCOMING'
                      ? 'UPCOMING 即将开售'
                      : 'FEATURED 到店礼遇'
                }}
              </span>
              <span class="text-xs text-stone">{{ item.shopName }} · {{ item.shopArea }}</span>
            </div>

            <span
              v-if="item.type === 1"
              class="inline-flex items-center gap-1 font-mono text-sm font-bold text-ink tabular-nums"
            >
              <Timer class="h-4 w-4 text-terracotta" />
              {{ formatCountdown(item) }}
            </span>
          </div>

          <div class="mt-4 flex gap-4">
            <img
              :src="resolveImage(item.cover)"
              :alt="item.title"
              class="h-20 w-20 shrink-0 rounded-2xl object-cover"
            />
            <div class="min-w-0 flex-1">
              <h2 class="font-serif text-lg font-bold text-ink">{{ item.title }}</h2>
              <p v-if="item.subTitle" class="mt-1 text-xs text-stone">{{ item.subTitle }}</p>
            </div>
          </div>

          <div v-if="item.type === 1" class="mt-4 space-y-1.5">
            <div class="flex justify-between font-mono text-xs text-stone tabular-nums">
              <span>已抢 {{ calcSoldPercent(item) }}%</span>
              <span>剩余 {{ item.stock ?? 0 }} / {{ item.initStock ?? item.stock ?? 0 }}</span>
            </div>
            <UiProgress :value="calcSoldPercent(item)" tone="terracotta" />
          </div>
        </div>

        <div class="mt-5 flex items-center justify-between border-t border-dashed border-subtle pt-4">
          <div class="flex items-baseline gap-2 tabular-nums">
            <span class="font-mono text-2xl font-bold text-terracotta">
              ¥{{ formatFenToYuan(item.payValue) }}
            </span>
            <span class="font-mono text-xs text-stone line-through">
              原价 ¥{{ formatFenToYuan(item.actualValue) }}
            </span>
          </div>

          <UiButton variant="primary" size="md" @click="router.push(`/shop/${item.shopId}`)">
            前往店铺抢购
          </UiButton>
        </div>
      </UiCard>
    </div>
  </div>
</template>
