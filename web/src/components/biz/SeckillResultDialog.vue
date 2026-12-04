<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { Motion } from 'motion-v'
import {
  AlertCircle,
  CheckCircle2,
  Clock,
  Loader2,
  ShieldCheck,
  Sparkles,
  Ticket,
} from 'lucide-vue-next'
import { useQuery, useQueryClient } from '@tanstack/vue-query'
import { orderApi } from '@/api/modules/order'
import type { Voucher } from '@/api/types'
import { formatFenToYuan } from '@/lib/utils'
import UiBadge from '@/components/ui/UiBadge.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiDialog from '@/components/ui/UiDialog.vue'

const props = defineProps<{
  open: boolean
  orderId: string | null
  voucher: Voucher | null
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  resolved: [state: 'CREATED' | 'FAILED', orderId: string]
}>()

const router = useRouter()
const queryClient = useQueryClient()

const startedAt = ref<number>(Date.now())
const pollAttempt = ref<number>(0)
const slowQueueExceeded = ref<boolean>(false)
const notifiedResolved = ref<boolean>(false)

watch(
  () => [props.open, props.orderId] as const,
  ([isOpen, oid]) => {
    if (isOpen && oid) {
      startedAt.value = Date.now()
      pollAttempt.value = 0
      slowQueueExceeded.value = false
      notifiedResolved.value = false
    }
  },
  { immediate: true }
)

const { data: pollData, refetch } = useQuery({
  queryKey: computed(() => ['seckill-result', props.orderId]),
  queryFn: async () => {
    if (!props.orderId) return null
    pollAttempt.value += 1
    return orderApi.getSeckillResult(props.orderId)
  },
  enabled: computed(() => Boolean(props.open && props.orderId && !slowQueueExceeded.value)),
  retry: 1,
  refetchInterval: (query) => {
    if (!props.open || !props.orderId) return false
    const current = query.state.data
    if (current?.state === 'CREATED' || current?.state === 'FAILED') {
      return false
    }
    const elapsed = Date.now() - startedAt.value
    if (elapsed >= 10_000) {
      slowQueueExceeded.value = true
      return false
    }
    // 300ms 起指数退避（300 -> 480 -> 768 -> 1228 -> 1966 -> 2400ms 封顶）
    const delay = Math.min(2400, Math.round(300 * Math.pow(1.6, Math.max(0, pollAttempt.value - 1))))
    return delay
  },
})

const effectiveState = computed<'QUEUING' | 'CREATED' | 'FAILED' | 'SLOW_QUEUE'>(() => {
  if (pollData.value?.state === 'CREATED') return 'CREATED'
  if (pollData.value?.state === 'FAILED') return 'FAILED'
  if (slowQueueExceeded.value) return 'SLOW_QUEUE'
  return 'QUEUING'
})

watch(
  () => pollData.value?.state,
  (state) => {
    if (!state || notifiedResolved.value || !props.orderId) return
    if (state === 'CREATED' || state === 'FAILED') {
      notifiedResolved.value = true
      queryClient.invalidateQueries({ queryKey: ['drops'] })
      queryClient.invalidateQueries({ queryKey: ['shop-vouchers'] })
      queryClient.invalidateQueries({ queryKey: ['home-feed'] })
      queryClient.invalidateQueries({ queryKey: ['my-orders'] })
      emit('resolved', state, props.orderId)
    }
  }
)

function handleResumePolling() {
  startedAt.value = Date.now()
  pollAttempt.value = 0
  slowQueueExceeded.value = false
  refetch()
}

function goPayNow() {
  const oid = props.orderId
  emit('update:open', false)
  if (oid) {
    router.push({ path: '/me/orders', query: { pay: oid } })
  } else {
    router.push('/me/orders')
  }
}

function goOrdersList() {
  emit('update:open', false)
  router.push('/me/orders')
}
</script>

<template>
  <UiDialog
    :open="props.open"
    title="限时礼遇席位锁单状态"
    description="Redis Lua 原子预占与 RocketMQ 异步落单实时反馈"
    content-class="max-w-md overflow-hidden p-0"
    @update:open="emit('update:open', $event)"
  >
    <div class="space-y-5 p-6">
      <!-- Top Editorial Header -->
      <div class="flex items-center justify-between border-b border-subtle pb-4">
        <div class="flex items-center gap-2">
          <UiBadge variant="terracotta" class="font-mono text-[10px]">
            CORNER SECKILL ENGINE
          </UiBadge>
          <span v-if="props.orderId" class="font-mono text-[11px] text-stone tabular-nums">
            #{{ props.orderId.slice(-8) }}
          </span>
        </div>
      </div>

      <!-- State 1: QUEUING -->
      <Motion
        v-if="effectiveState === 'QUEUING'"
        :initial="{ opacity: 0, y: 8 }"
        :animate="{ opacity: 1, y: 0 }"
        class="space-y-5 py-2 text-center"
      >
        <div class="relative mx-auto flex h-16 w-16 items-center justify-center">
          <span class="absolute inset-0 animate-ping rounded-full bg-terracotta/20" />
          <div
            class="relative flex h-14 w-14 items-center justify-center rounded-2xl bg-terracotta text-white shadow-md"
          >
            <Loader2 class="h-6 w-6 animate-spin" />
          </div>
        </div>

        <div class="space-y-1.5">
          <h3 class="font-serif text-xl font-bold text-ink">正在为您异步锁定礼遇席位</h3>
          <p class="text-xs leading-relaxed text-stone">
            Redis 库存预占已通过，正在经由 RocketMQ 队列完成最终订单落库...
          </p>
        </div>

        <div class="space-y-2 rounded-2xl border border-subtle bg-muted/60 p-4 text-left text-xs">
          <div class="flex items-center justify-between text-moss">
            <span class="inline-flex items-center gap-1.5 font-medium">
              <ShieldCheck class="h-4 w-4" />
              1. Redis Lua 原子资格与库存预扣
            </span>
            <span class="font-mono text-[11px] font-semibold">PASSED</span>
          </div>
          <div class="flex items-center justify-between text-terracotta">
            <span class="inline-flex items-center gap-1.5 font-medium">
              <Loader2 class="h-3.5 w-3.5 animate-spin" />
              2. RocketMQ 削峰队列排号出单
            </span>
            <span class="font-mono text-[11px] tabular-nums">POLL #{{ pollAttempt }}</span>
          </div>
          <div class="flex items-center justify-between text-stone">
            <span class="inline-flex items-center gap-1.5">
              <Ticket class="h-3.5 w-3.5" />
              3. 签发 15 分钟锁单收银凭证
            </span>
            <span class="font-mono text-[11px]">WAITING</span>
          </div>
        </div>
      </Motion>

      <!-- State 2: CREATED -->
      <Motion
        v-else-if="effectiveState === 'CREATED'"
        :initial="{ opacity: 0, scale: 0.96 }"
        :animate="{ opacity: 1, scale: 1 }"
        class="space-y-5 py-1 text-center"
      >
        <div
          class="mx-auto flex h-16 w-16 items-center justify-center rounded-2xl bg-moss/15 text-moss"
        >
          <CheckCircle2 class="h-9 w-9" />
        </div>

        <div class="space-y-1.5">
          <UiBadge variant="moss" class="font-mono text-[11px]">SEAT LOCKED · 抢购成功</UiBadge>
          <h3 class="font-serif text-2xl font-bold text-ink">恭喜，限定礼遇已为您锁定！</h3>
          <p class="text-xs leading-relaxed text-stone">
            席位将为您保留 <strong class="font-mono text-terracotta">15:00</strong> 分钟，超时未支付将自动释放库存。
          </p>
        </div>

        <div
          v-if="props.voucher"
          class="rounded-2xl border border-dashed border-subtle bg-muted/45 p-4 text-left"
        >
          <div class="text-xs text-stone">{{ props.voucher.shopName || '城隅严选好店' }}</div>
          <div class="mt-0.5 text-sm font-bold text-ink">{{ props.voucher.title }}</div>
          <div class="mt-2 flex items-baseline justify-between border-t border-subtle pt-2">
            <span class="font-mono text-[11px] text-stone tabular-nums">
              订单号 {{ props.orderId }}
            </span>
            <span class="font-mono text-lg font-bold text-terracotta tabular-nums">
              ¥{{ formatFenToYuan(props.voucher.payValue) }}
            </span>
          </div>
        </div>

        <div class="flex flex-col gap-2.5 sm:flex-row">
          <UiButton variant="outline" class="flex-1" @click="emit('update:open', false)">
            稍后在订单中支付
          </UiButton>
          <UiButton variant="primary" class="flex-1" @click="goPayNow">
            <Sparkles class="h-4 w-4" />
            <span>立即前往收银台支付</span>
          </UiButton>
        </div>
      </Motion>

      <!-- State 3: FAILED -->
      <Motion
        v-else-if="effectiveState === 'FAILED'"
        :initial="{ opacity: 0, y: 6 }"
        :animate="{ opacity: 1, y: 0 }"
        class="space-y-5 py-2 text-center"
      >
        <div
          class="mx-auto flex h-15 w-15 items-center justify-center rounded-2xl bg-terracotta/12 text-terracotta"
        >
          <AlertCircle class="h-8 w-8" />
        </div>

        <div class="space-y-1.5">
          <h3 class="font-serif text-xl font-bold text-ink">本场礼遇未能锁单成功</h3>
          <p class="text-xs leading-relaxed text-stone">
            {{ pollData?.reason || '手慢一步或不符合限购条件，预占库存已自动释放。' }}
          </p>
        </div>

        <UiButton variant="ink" class="w-full" @click="emit('update:open', false)">
          我知道了
        </UiButton>
      </Motion>

      <!-- State 4: ~10s Slow Queue Guidance -->
      <Motion
        v-else
        :initial="{ opacity: 0 }"
        :animate="{ opacity: 1 }"
        class="space-y-5 py-2 text-center"
      >
        <div
          class="mx-auto flex h-15 w-15 items-center justify-center rounded-2xl bg-amber/15 text-amber"
        >
          <Clock class="h-8 w-8" />
        </div>

        <div class="space-y-1.5">
          <h3 class="font-serif text-xl font-bold text-ink">高峰排队处理中，预占已受保护</h3>
          <p class="text-xs leading-relaxed text-stone">
            您的抢购预占凭证（单号 <span class="font-mono">{{ props.orderId }}</span>）已写入可靠消息表，后台完成后可在「我的订单与券包」中查看并支付。
          </p>
        </div>

        <div class="flex flex-col gap-2.5 sm:flex-row">
          <UiButton variant="outline" class="flex-1" @click="handleResumePolling">
            继续等待 10 秒
          </UiButton>
          <UiButton variant="primary" class="flex-1" @click="goOrdersList">
            前往我的订单查看
          </UiButton>
        </div>
      </Motion>
    </div>
  </UiDialog>
</template>
