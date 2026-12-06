<script setup lang="ts">
import { ref } from 'vue'
import { AlertTriangle } from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { orderApi } from '@/api/modules/order'
import type { VoucherOrderDetail } from '@/api/types'
import UiButton from '@/components/ui/UiButton.vue'
import UiDialog from '@/components/ui/UiDialog.vue'

const props = defineProps<{
  open: boolean
  order: VoucherOrderDetail | null
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  cancelled: [orderId: string]
}>()

const submitting = ref<boolean>(false)

async function handleConfirmCancel() {
  if (!props.order || submitting.value) return
  submitting.value = true
  try {
    await orderApi.cancelOrder(props.order.id)
    toast.success('订单已取消，限量库存已自动回补')
    emit('update:open', false)
    emit('cancelled', props.order.id)
  } catch (err: any) {
    toast.error(err?.message || '取消订单失败')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <UiDialog
    :open="props.open"
    title="确认取消未支付订单？"
    description="取消订单前请仔细确认平台限购规则"
    content-class="max-w-md"
    @update:open="emit('update:open', $event)"
  >
    <div v-if="props.order" class="mt-4 space-y-4">
      <div class="rounded-2xl border border-terracotta/30 bg-terracotta/10 p-4 text-xs leading-relaxed text-ink">
        <div class="flex items-center gap-2 font-semibold text-terracotta">
          <AlertTriangle class="h-4 w-4 shrink-0" />
          <span>重要提示：取消后不可再次抢购</span>
        </div>
        <p class="mt-1.5 text-ink/90">
          取消订单后，系统将自动释放并回补该礼遇库存供其他漫游者选购；但受「每人每券限购 1 张」防刷规则约束，<strong>取消后您将无法再次抢购或购买同一张礼遇券</strong>。
        </p>
      </div>

      <div class="rounded-2xl border border-subtle bg-muted/50 p-3.5 text-xs">
        <div class="font-medium text-ink">{{ props.order.voucherTitle }}</div>
        <div class="mt-1 font-mono text-[11px] text-stone tabular-nums">
          订单号：{{ props.order.id }}
        </div>
      </div>

      <div class="flex gap-2.5 pt-2">
        <UiButton
          variant="outline"
          class="flex-1"
          :disabled="submitting"
          @click="emit('update:open', false)"
        >
          我再想想
        </UiButton>
        <UiButton
          variant="ink"
          class="flex-1"
          :disabled="submitting"
          @click="handleConfirmCancel"
        >
          {{ submitting ? '正在取消...' : '确认取消（不再抢购）' }}
        </UiButton>
      </div>
    </div>
  </UiDialog>
</template>
