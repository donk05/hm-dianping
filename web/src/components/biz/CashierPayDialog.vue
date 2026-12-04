<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Check, CreditCard, ShieldCheck, Sparkles, Wallet } from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { orderApi } from '@/api/modules/order'
import type { VoucherOrderDetail } from '@/api/types'
import { formatFenToYuan } from '@/lib/utils'
import UiBadge from '@/components/ui/UiBadge.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiDialog from '@/components/ui/UiDialog.vue'

const props = defineProps<{
  open: boolean
  order: VoucherOrderDetail | null
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  paid: [orderId: string]
}>()

const selectedPayType = ref<number>(3)
const submitting = ref<boolean>(false)

watch(
  () => props.open,
  (isOpen) => {
    if (isOpen) {
      selectedPayType.value = 3
    }
  }
)

const payChannels = [
  { id: 3, name: '微信支付', desc: '推荐 · 免密快捷支付', badge: 'WECHAT PAY' },
  { id: 2, name: '支付宝', desc: '支持花呗与积分抵扣', badge: 'ALIPAY' },
  { id: 1, name: '城隅漫游金余额', desc: '会员模拟账户实时扣款', badge: 'BALANCE' },
]

const estimatedCredits = computed(() => {
  const fen = props.order?.payValue ?? 0
  if (fen <= 0) return 10
  return Math.max(1, Math.floor(fen / 100))
})

async function handleConfirmPay() {
  if (!props.order || submitting.value) return
  submitting.value = true
  try {
    await orderApi.payOrder(props.order.id, selectedPayType.value)
    toast.success(`支付成功！电子核销券已签发，获赠 +${estimatedCredits.value} 漫游积分`)
    emit('update:open', false)
    emit('paid', props.order.id)
  } catch (err: any) {
    toast.error(err?.message || '支付未成功，请刷新订单状态')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <UiDialog
    :open="props.open"
    title="城隅模拟收银台"
    description="完成支付后立即签发 HMAC-SHA256 动态核销电子券并赠送漫游积分"
    content-class="max-w-md"
    @update:open="emit('update:open', $event)"
  >
    <div v-if="props.order" class="mt-4 space-y-5">
      <!-- Amount Summary -->
      <div class="rounded-2xl border border-subtle bg-muted/55 p-4 text-center">
        <div class="text-xs text-stone">{{ props.order.voucherTitle }}</div>
        <div class="mt-2 flex items-baseline justify-center gap-1 tabular-nums">
          <span class="font-mono text-base font-bold text-terracotta">¥</span>
          <span class="font-mono text-4xl font-bold text-ink">
            {{ formatFenToYuan(props.order.payValue) }}
          </span>
        </div>
        <div class="mt-2 inline-flex items-center gap-1.5 text-[11px] text-moss">
          <Sparkles class="h-3.5 w-3.5" />
          <span>支付成功后立赠 +{{ estimatedCredits }} 城隅积分</span>
        </div>
      </div>

      <!-- Payment Channels -->
      <div class="space-y-2">
        <div class="text-xs font-medium text-stone">选择模拟支付方式</div>
        <button
          v-for="ch in payChannels"
          :key="ch.id"
          type="button"
          class="flex w-full cursor-pointer items-center justify-between rounded-2xl border p-3.5 text-left transition-all"
          :class="
            selectedPayType === ch.id
              ? 'border-terracotta bg-terracotta/8'
              : 'border-subtle bg-surface hover:bg-muted/60'
          "
          @click="selectedPayType = ch.id"
        >
          <div class="flex items-center gap-3">
            <div
              class="flex h-9 w-9 items-center justify-center rounded-xl"
              :class="selectedPayType === ch.id ? 'bg-terracotta text-white' : 'bg-muted text-ink'"
            >
              <Wallet v-if="ch.id === 1" class="h-4 w-4" />
              <CreditCard v-else class="h-4 w-4" />
            </div>
            <div>
              <div class="flex items-center gap-2">
                <span class="text-sm font-semibold text-ink">{{ ch.name }}</span>
                <UiBadge variant="default" class="font-mono text-[10px]">{{ ch.badge }}</UiBadge>
              </div>
              <p class="text-[11px] text-stone">{{ ch.desc }}</p>
            </div>
          </div>

          <div
            class="flex h-5 w-5 items-center justify-center rounded-full border"
            :class="
              selectedPayType === ch.id
                ? 'border-terracotta bg-terracotta text-white'
                : 'border-subtle'
            "
          >
            <Check v-if="selectedPayType === ch.id" class="h-3 w-3" />
          </div>
        </button>
      </div>

      <div class="flex items-center gap-1.5 text-[11px] text-stone">
        <ShieldCheck class="h-3.5 w-3.5 shrink-0 text-moss" />
        <span>当前为演示环境模拟收银台，不会产生任何真实扣款。</span>
      </div>

      <div class="flex gap-2.5 pt-1">
        <UiButton
          variant="outline"
          class="flex-1"
          :disabled="submitting"
          @click="emit('update:open', false)"
        >
          暂不支付
        </UiButton>
        <UiButton
          variant="primary"
          class="flex-1"
          :disabled="submitting"
          @click="handleConfirmPay"
        >
          {{
            submitting
              ? '正在确认支付...'
              : `确认支付 ¥${formatFenToYuan(props.order.payValue)}`
          }}
        </UiButton>
      </div>
    </div>
  </UiDialog>
</template>
