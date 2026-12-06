<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import dayjs from 'dayjs'
import {
  CheckCircle2,
  Flame,
  Loader2,
  QrCode,
  Sparkles,
  Store,
  Ticket,
  Timer,
} from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { useQuery, useQueryClient } from '@tanstack/vue-query'
import { orderApi } from '@/api/modules/order'
import type { Voucher } from '@/api/types'
import { formatFenToYuan, resolveImage } from '@/lib/utils'
import { useAuthStore } from '@/stores/auth'
import { useServerClockStore } from '@/stores/serverClock'
import { useUiStore } from '@/stores/ui'
import SeckillResultDialog from '@/components/biz/SeckillResultDialog.vue'
import UiBadge from '@/components/ui/UiBadge.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiCard from '@/components/ui/UiCard.vue'
import UiEmptyState from '@/components/ui/UiEmptyState.vue'
import UiProgress from '@/components/ui/UiProgress.vue'
import UiSkeleton from '@/components/ui/UiSkeleton.vue'
import UiTabs, { type TabOption } from '@/components/ui/UiTabs.vue'

type DropVisualPhase =
  | 'QUEUING'
  | 'CLAIMED_UNPAID'
  | 'CLAIMED_PAID'
  | 'CLAIMED_USED'
  | 'CLAIMED_CANCELLED'
  | 'UPCOMING'
  | 'ENDED'
  | 'SOLD_OUT'
  | 'LIVE'
  | 'ORDINARY_AVAILABLE'

const router = useRouter()
const queryClient = useQueryClient()
const authStore = useAuthStore()
const uiStore = useUiStore()
const clockStore = useServerClockStore()

const activeTab = ref<'live' | 'upcoming' | 'ended'>('live')
const submittingId = ref<string | null>(null)

// 记录本页内刚发起异步排队但尚未收到最终结果的 voucherId -> orderId
const queuingOrders = reactive<Record<string, string>>({})

const pollDialogOpen = ref<boolean>(false)
const pollOrderId = ref<string | null>(null)
const pollVoucher = ref<Voucher | null>(null)

onMounted(() => {
  clockStore.syncWithServer()
})

const { data: allDrops, isLoading, refetch } = useQuery({
  queryKey: computed(() => ['drops', 'all', authStore.user?.id || 'guest']),
  queryFn: () => orderApi.getDrops('all'),
})

function getBucket(v: Voucher): 'live' | 'upcoming' | 'ended' {
  if (v.status === 3) return 'ended'
  if (v.type === 1) {
    const now = clockStore.nowMillis
    const begin = v.beginTime ? dayjs(v.beginTime).valueOf() : 0
    const end = v.endTime ? dayjs(v.endTime).valueOf() : Number.MAX_SAFE_INTEGER
    if (end <= now) return 'ended'
    if (begin > now) return 'upcoming'
    return 'live'
  }
  return v.status === 1 ? 'live' : 'ended'
}

const liveList = computed(() => (allDrops.value || []).filter((v) => getBucket(v) === 'live'))
const upcomingList = computed(() =>
  (allDrops.value || []).filter((v) => getBucket(v) === 'upcoming')
)
const endedList = computed(() => (allDrops.value || []).filter((v) => getBucket(v) === 'ended'))

const displayedDrops = computed(() => {
  if (activeTab.value === 'upcoming') return upcomingList.value
  if (activeTab.value === 'ended') return endedList.value
  return liveList.value
})

const tabOptions = computed<TabOption[]>(() => [
  { value: 'live', label: '正在发售', badge: liveList.value.length },
  { value: 'upcoming', label: '即将开售', badge: upcomingList.value.length },
  { value: 'ended', label: '已结束', badge: endedList.value.length },
])

function getVisualPhase(v: Voucher): DropVisualPhase {
  if (queuingOrders[v.id] || v.userOrderStatus === 0) {
    return 'QUEUING'
  }
  if (v.claimed) {
    if (v.userOrderStatus === 1) return 'CLAIMED_UNPAID'
    if (v.userOrderStatus === 2) return 'CLAIMED_PAID'
    if (v.userOrderStatus === 3) return 'CLAIMED_USED'
    if (v.userOrderStatus === 4) return 'CLAIMED_CANCELLED'
    return 'CLAIMED_UNPAID'
  }
  if (v.type !== 1) {
    return v.status === 1 ? 'ORDINARY_AVAILABLE' : 'ENDED'
  }
  const now = clockStore.nowMillis
  const begin = v.beginTime ? dayjs(v.beginTime).valueOf() : 0
  const end = v.endTime ? dayjs(v.endTime).valueOf() : Number.MAX_SAFE_INTEGER
  if (begin > now) return 'UPCOMING'
  if (end <= now || v.status === 3) return 'ENDED'
  if ((v.stock ?? 0) <= 0) return 'SOLD_OUT'
  return 'LIVE'
}

function formatCountdown(v: Voucher): { prefix: string; time: string } {
  const now = clockStore.nowMillis
  const bucket = getBucket(v)
  if (bucket === 'ended') {
    return { prefix: '本场已结束', time: '00:00:00' }
  }
  const target =
    bucket === 'upcoming' && v.beginTime
      ? dayjs(v.beginTime).valueOf()
      : v.endTime
        ? dayjs(v.endTime).valueOf()
        : 0
  const diffSec = Math.max(0, Math.floor((target - now) / 1000))
  const h = String(Math.floor(diffSec / 3600)).padStart(2, '0')
  const m = String(Math.floor((diffSec % 3600) / 60)).padStart(2, '0')
  const s = String(diffSec % 60).padStart(2, '0')
  return {
    prefix: bucket === 'upcoming' ? '距开售' : '距结束',
    time: `${h}:${m}:${s}`,
  }
}

function calcSoldPercent(v: Voucher): number {
  const init = v.initStock && v.initStock > 0 ? v.initStock : (v.stock ?? 0)
  if (init <= 0) return (v.stock ?? 0) <= 0 ? 100 : 0
  const remain = Math.max(0, v.stock ?? 0)
  return Math.min(100, Math.max(0, Math.round(((init - remain) / init) * 100)))
}

function handlePollResolved(state: 'CREATED' | 'FAILED', _orderId: string) {
  if (pollVoucher.value) {
    delete queuingOrders[pollVoucher.value.id]
  }
  if (state === 'CREATED') {
    refetch()
  } else {
    refetch()
  }
}

async function handleActionClick(v: Voucher) {
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => handleActionClick(v))
    return
  }

  const phase = getVisualPhase(v)
  if (phase === 'QUEUING') {
    const existingOid = queuingOrders[v.id] || v.userOrderId || null
    if (existingOid) {
      pollVoucher.value = v
      pollOrderId.value = existingOid
      pollDialogOpen.value = true
    }
    return
  }
  if (phase === 'CLAIMED_UNPAID') {
    router.push({ path: '/me/orders', query: v.userOrderId ? { pay: v.userOrderId } : undefined })
    return
  }
  if (phase === 'CLAIMED_PAID' || phase === 'CLAIMED_USED') {
    router.push({
      path: '/me/orders',
      query: v.userOrderId ? { ticket: v.userOrderId } : undefined,
    })
    return
  }
  if (phase === 'CLAIMED_CANCELLED' || phase === 'UPCOMING' || phase === 'ENDED' || phase === 'SOLD_OUT') {
    return
  }

  submittingId.value = v.id
  try {
    if (v.type === 1) {
      const orderId = await orderApi.seckillVoucher(v.id)
      queuingOrders[v.id] = orderId
      pollVoucher.value = v
      pollOrderId.value = orderId
      pollDialogOpen.value = true
      queryClient.invalidateQueries({ queryKey: ['drops'] })
      queryClient.invalidateQueries({ queryKey: ['home-feed'] })
    } else {
      const orderId = await orderApi.claimOrdinaryVoucher(v.id)
      toast.success('日常好价礼遇领购成功，正在前往模拟收银台...')
      await refetch()
      router.push({ path: '/me/orders', query: { pay: orderId } })
    }
  } catch (err: any) {
    toast.error(err?.message || '操作未成功，请稍后再试')
    refetch()
  } finally {
    submittingId.value = null
  }
}
</script>

<template>
  <div class="space-y-8">
    <!-- SNKRS x Editorial Dark Masthead -->
    <section
      class="relative overflow-hidden rounded-3xl border border-subtle bg-[#161514] px-6 py-10 text-[#F5F3EE] sm:px-10"
    >
      <div class="flex flex-col justify-between gap-6 lg:flex-row lg:items-end">
        <div class="max-w-2xl space-y-3">
          <div class="flex flex-wrap items-center gap-2">
            <UiBadge variant="solidTerracotta" class="font-mono text-[11px] tracking-widest">
              CORNER DROPS CALENDAR
            </UiBadge>
            <span class="font-mono text-[11px] text-[#9E988E]">
              SERVER CLOCK SYNCED · REDIS LUA + ROCKETMQ 5.5
            </span>
          </div>
          <h1 class="font-serif text-3xl font-bold tracking-wide sm:text-4xl">
            限时好价发售日历
          </h1>
          <p class="text-xs leading-relaxed text-[#B8B2A8] sm:text-sm">
            精选杭州独立主理人好店限定赏味套餐与展览联票。服务端毫秒级对时倒计时，抢到后锁定 15 分钟支付席位，到店出示动态二维码即可核销。
          </p>
        </div>

        <div class="flex flex-wrap items-center gap-3">
          <UiButton
            variant="primary"
            size="md"
            @click="
              authStore.isAuthenticated
                ? router.push('/me/orders')
                : uiStore.openLoginDrawer(() => router.push('/me/orders'))
            "
          >
            <Ticket class="h-4 w-4" />
            <span>我的订单与电子券包</span>
          </UiButton>
        </div>
      </div>
    </section>

    <!-- Three-State Calendar Tabs -->
    <div class="flex flex-wrap items-center justify-between gap-4">
      <div class="overflow-x-auto pb-1 no-scrollbar">
        <UiTabs
          :model-value="activeTab"
          :options="tabOptions"
          @update:model-value="activeTab = $event as 'live' | 'upcoming' | 'ended'"
        />
      </div>
      <span class="text-xs text-stone">
        每人每张礼遇限购 1 份 · 取消未支付订单后不可重复抢购
      </span>
    </div>

    <!-- Loading Skeletons -->
    <div v-if="isLoading" class="grid gap-5 md:grid-cols-2">
      <UiSkeleton v-for="n in 4" :key="n" class="h-56 w-full rounded-3xl" />
    </div>

    <!-- Empty Bucket State -->
    <UiEmptyState
      v-else-if="displayedDrops.length === 0"
      :title="
        activeTab === 'upcoming'
          ? '近期暂无待开售预告场次'
          : activeTab === 'ended'
            ? '暂无已结束的历史发售场次'
            : '当前时段暂无正在发售的礼遇'
      "
      description="您可以切换至其他发售日历分栏，查看正在热抢的主理人限定套餐。"
    >
      <template v-if="activeTab !== 'live'" #action>
        <UiButton variant="primary" size="sm" @click="activeTab = 'live'">
          查看正在发售 ({{ liveList.length }})
        </UiButton>
      </template>
    </UiEmptyState>

    <!-- Drops Grid -->
    <div v-else class="grid gap-5 md:grid-cols-2">
      <UiCard
        v-for="item in displayedDrops"
        :key="item.id"
        hoverable
        class="flex flex-col justify-between p-6"
      >
        <div>
          <!-- Card Top Status & Server-Synced Monospace Countdown -->
          <div class="flex flex-wrap items-center justify-between gap-2">
            <div class="flex flex-wrap items-center gap-2">
              <span
                class="inline-flex items-center gap-1 rounded-md px-2.5 py-0.5 font-mono text-xs font-bold uppercase"
                :class="
                  item.type !== 1
                    ? 'bg-amber/18 text-amber'
                    : getBucket(item) === 'live' && (item.stock ?? 0) > 0
                      ? 'bg-terracotta text-white'
                      : getBucket(item) === 'upcoming'
                        ? 'bg-ink text-paper'
                        : 'bg-muted text-stone'
                "
              >
                <Flame
                  v-if="item.type === 1 && getBucket(item) === 'live' && (item.stock ?? 0) > 0"
                  class="h-3 w-3"
                />
                <Sparkles v-else-if="item.type !== 1" class="h-3 w-3" />
                {{
                  item.type !== 1
                    ? item.tag || 'FEATURED 到店礼遇'
                    : getBucket(item) === 'upcoming'
                      ? 'UPCOMING 即将开售'
                      : getBucket(item) === 'ended'
                        ? 'ENDED 已结束'
                        : (item.stock ?? 0) <= 0
                          ? 'SOLD OUT 已抢光'
                          : 'LIVE 正在发售'
                }}
              </span>

              <button
                type="button"
                class="inline-flex cursor-pointer items-center gap-1 text-xs text-stone transition-colors hover:text-terracotta"
                @click="router.push(`/shop/${item.shopId}`)"
              >
                <Store class="h-3.5 w-3.5" />
                <span>{{ item.shopName || '城隅好店' }}</span>
                <span v-if="item.shopArea">· {{ item.shopArea }}</span>
              </button>
            </div>

            <span
              v-if="item.type === 1"
              class="inline-flex items-center gap-1.5 rounded-full bg-muted/80 px-2.5 py-0.5 font-mono text-xs font-bold text-ink tabular-nums"
            >
              <Timer class="h-3.5 w-3.5 text-terracotta" />
              <span class="font-sans text-[11px] font-normal text-stone">
                {{ formatCountdown(item).prefix }}
              </span>
              <span>{{ formatCountdown(item).time }}</span>
            </span>
          </div>

          <!-- Voucher Cover & Editorial Copy -->
          <div class="mt-4 flex gap-4">
            <button
              type="button"
              class="shrink-0 cursor-pointer overflow-hidden rounded-2xl border border-subtle"
              @click="router.push(`/shop/${item.shopId}`)"
            >
              <img
                :src="resolveImage(item.cover)"
                :alt="item.title"
                class="h-20 w-20 object-cover transition-transform duration-300 hover:scale-105"
                loading="lazy"
                decoding="async"
              />
            </button>
            <div class="min-w-0 flex-1">
              <div v-if="item.tag && item.type === 1" class="mb-1 text-[11px] font-medium text-amber">
                {{ item.tag }}
              </div>
              <h2
                class="cursor-pointer font-serif text-lg leading-snug font-bold text-ink transition-colors hover:text-terracotta"
                @click="router.push(`/shop/${item.shopId}`)"
              >
                {{ item.title }}
              </h2>
              <p v-if="item.subTitle" class="mt-1 text-xs text-stone">
                {{ item.subTitle }}
              </p>
            </div>
          </div>

          <!-- Real-Time Stock Progress Bar (Seckill) -->
          <div v-if="item.type === 1" class="mt-4 space-y-1.5">
            <div class="flex justify-between font-mono text-xs text-stone tabular-nums">
              <span>已抢 {{ calcSoldPercent(item) }}%</span>
              <span>剩余 {{ item.stock ?? 0 }} / {{ item.initStock ?? item.stock ?? 0 }} 份</span>
            </div>
            <UiProgress :value="calcSoldPercent(item)" tone="terracotta" />
          </div>
          <div
            v-else
            class="mt-4 flex items-center justify-between rounded-xl bg-muted/55 px-3 py-2 text-xs text-stone"
          >
            <span>日常特惠礼遇 · 免拼手速同步出券</span>
            <span class="font-mono text-[11px]">每人限领购 1 张</span>
          </div>
        </div>

        <!-- Price & Complete Button State Machine -->
        <div
          class="mt-5 flex flex-wrap items-center justify-between gap-3 border-t border-dashed border-subtle pt-4"
        >
          <div class="flex items-baseline gap-2 tabular-nums">
            <span class="font-mono text-2xl font-bold text-terracotta">
              ¥{{ formatFenToYuan(item.payValue) }}
            </span>
            <span class="font-mono text-xs text-stone line-through">
              原价 ¥{{ formatFenToYuan(item.actualValue) }}
            </span>
          </div>

          <!-- CTA State Machine -->
          <UiButton
            v-if="getVisualPhase(item) === 'QUEUING'"
            variant="amber"
            size="md"
            class="bg-amber text-white dark:text-paper"
            @click="handleActionClick(item)"
          >
            <Loader2 class="h-4 w-4 animate-spin" />
            <span>排队锁单中 · 查看进度</span>
          </UiButton>

          <UiButton
            v-else-if="getVisualPhase(item) === 'CLAIMED_UNPAID'"
            variant="primary"
            size="md"
            @click="handleActionClick(item)"
          >
            <span>{{ item.type === 1 ? '已抢到 · 去支付' : '已领购 · 去支付' }}</span>
          </UiButton>

          <UiButton
            v-else-if="getVisualPhase(item) === 'CLAIMED_PAID'"
            variant="moss"
            size="md"
            @click="handleActionClick(item)"
          >
            <QrCode class="h-4 w-4" />
            <span>{{ item.type === 1 ? '已抢到 · 查看券码' : '已购过 · 查看券码' }}</span>
          </UiButton>

          <UiButton
            v-else-if="getVisualPhase(item) === 'CLAIMED_USED'"
            variant="outline"
            size="md"
            @click="handleActionClick(item)"
          >
            <CheckCircle2 class="h-4 w-4 text-moss" />
            <span>已购过 · 查看票根</span>
          </UiButton>

          <UiButton
            v-else-if="getVisualPhase(item) === 'CLAIMED_CANCELLED'"
            variant="subtle"
            size="md"
            disabled
          >
            已取消 · 不可再抢
          </UiButton>

          <UiButton
            v-else-if="getVisualPhase(item) === 'UPCOMING'"
            variant="ink"
            size="md"
            disabled
          >
            即将开售
          </UiButton>

          <UiButton
            v-else-if="getVisualPhase(item) === 'SOLD_OUT'"
            variant="subtle"
            size="md"
            disabled
          >
            本场已抢光
          </UiButton>

          <UiButton
            v-else-if="getVisualPhase(item) === 'ENDED'"
            variant="subtle"
            size="md"
            disabled
          >
            本场已结束
          </UiButton>

          <UiButton
            v-else-if="getVisualPhase(item) === 'ORDINARY_AVAILABLE'"
            variant="ink"
            size="md"
            :disabled="submittingId === item.id"
            @click="handleActionClick(item)"
          >
            <span>{{ submittingId === item.id ? '正在锁单...' : '一键领购礼遇' }}</span>
          </UiButton>

          <UiButton
            v-else
            variant="primary"
            size="md"
            :disabled="submittingId === item.id"
            @click="handleActionClick(item)"
          >
            <Flame class="h-4 w-4" />
            <span>{{ submittingId === item.id ? '预占受理中...' : '立即抢购' }}</span>
          </UiButton>
        </div>
      </UiCard>
    </div>

    <!-- Exponential Backoff Seckill Result Polling Modal -->
    <SeckillResultDialog
      v-model:open="pollDialogOpen"
      :order-id="pollOrderId"
      :voucher="pollVoucher"
      @resolved="handlePollResolved"
    />
  </div>
</template>
