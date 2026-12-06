<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import QRCode from 'qrcode'
import dayjs from 'dayjs'
import { CheckCircle2, Copy, MapPin, QrCode, ScanLine, Store } from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { useQuery, useQueryClient } from '@tanstack/vue-query'
import { orderApi } from '@/api/modules/order'
import type { VoucherOrderDetail } from '@/api/types'
import { formatFenToYuan } from '@/lib/utils'
import UiBadge from '@/components/ui/UiBadge.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiDialog from '@/components/ui/UiDialog.vue'
import UiSkeleton from '@/components/ui/UiSkeleton.vue'

const props = defineProps<{
  open: boolean
  orderId: string | null
  initialOrder?: VoucherOrderDetail | null
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  verified: [orderId: string]
}>()

const queryClient = useQueryClient()
const qrDataUrl = ref<string>('')
const verifying = ref<boolean>(false)

const { data: fetchedDetail, isLoading, refetch } = useQuery({
  queryKey: computed(() => ['order-detail', props.orderId]),
  queryFn: () => orderApi.getOrderById(props.orderId!),
  enabled: computed(() => Boolean(props.open && props.orderId)),
})

const ticket = computed(() => fetchedDetail.value || props.initialOrder || null)

const formattedVerifyCode = computed(() => {
  const raw = ticket.value?.verifyCode || ''
  if (raw.length === 8) {
    return `${raw.slice(0, 4)} · ${raw.slice(4)}`
  }
  return raw || '---- · ----'
})

const ruleLines = computed(() => {
  const raw = ticket.value?.voucherRules || ''
  return raw
    .replace(/\\n/g, '\n')
    .split('\n')
    .map((line) => line.trim())
    .filter(Boolean)
})

watch(
  () => [props.open, ticket.value?.id, ticket.value?.verifyCode] as const,
  async ([isOpen, id, code]) => {
    if (!isOpen || !id || !code) {
      qrDataUrl.value = ''
      return
    }
    try {
      const payload = `CORNER://VERIFY?orderId=${id}&code=${code}`
      qrDataUrl.value = await QRCode.toDataURL(payload, {
        width: 220,
        margin: 1,
        color: {
          dark: '#1C1B19',
          light: '#FFFFFF',
        },
      })
    } catch {
      qrDataUrl.value = ''
    }
  },
  { immediate: true }
)

async function handleCopyCode() {
  if (!ticket.value?.verifyCode) return
  try {
    await navigator.clipboard.writeText(ticket.value.verifyCode)
    toast.success('8 位核销码已复制到剪贴板')
  } catch {
    toast.info(`核销码：${ticket.value.verifyCode}`)
  }
}

async function handleSimulateVerify() {
  if (!ticket.value || verifying.value) return
  verifying.value = true
  try {
    await orderApi.verifyOrder(ticket.value.id, ticket.value.verifyCode || undefined)
    toast.success('到店扫码核销成功！祝您享受美好的城隅时光')
    await refetch()
    queryClient.invalidateQueries({ queryKey: ['my-orders'] })
    queryClient.invalidateQueries({ queryKey: ['drops'] })
    queryClient.invalidateQueries({ queryKey: ['shop-vouchers'] })
    emit('verified', ticket.value.id)
  } catch (err: any) {
    toast.error(err?.message || '核销失败')
  } finally {
    verifying.value = false
  }
}
</script>

<template>
  <UiDialog
    :open="props.open"
    title="城隅电子礼遇票根"
    description="到店向主理人或店员出示此二维码或 8 位动态核销码即可核销"
    content-class="max-w-md p-0 overflow-hidden bg-paper"
    @update:open="emit('update:open', $event)"
  >
    <div v-if="isLoading && !ticket" class="space-y-4 p-6">
      <UiSkeleton class="h-28 w-full rounded-2xl" />
      <UiSkeleton class="h-56 w-full rounded-2xl" />
    </div>

    <div v-else-if="ticket" class="p-5 sm:p-6">
      <!-- Perforated Editorial Ticket Stub -->
      <div class="relative overflow-hidden rounded-3xl border border-subtle bg-surface shadow-lg">
        <!-- Ticket Upper Header -->
        <div class="bg-[#181715] px-6 py-5 text-[#F5F3EE]">
          <div class="flex items-center justify-between gap-2">
            <UiBadge
              :variant="ticket.status === 3 ? 'moss' : 'solidTerracotta'"
              class="font-mono text-[10px] tracking-wider"
            >
              {{ ticket.status === 3 ? 'VERIFIED · 已到店核销' : 'VALID PASS · 待到店核销' }}
            </UiBadge>
            <span class="font-mono text-[11px] text-[#B8B2A8] tabular-nums">
              WORTH ¥{{ formatFenToYuan(ticket.actualValue) }}
            </span>
          </div>

          <h3 class="mt-3 font-serif text-lg leading-snug font-bold">
            {{ ticket.voucherTitle }}
          </h3>
          <div class="mt-2 flex items-center gap-1.5 text-xs text-[#C8C2B8]">
            <Store class="h-3.5 w-3.5 text-amber" />
            <span>{{ ticket.shopName || '城隅特约门店' }}</span>
            <span v-if="ticket.shopArea">· {{ ticket.shopArea }}</span>
          </div>
        </div>

        <!-- Perforation Divider with Semicircular Cutouts -->
        <div class="relative flex items-center py-1">
          <span
            class="absolute -left-3 h-6 w-6 rounded-full border border-subtle bg-paper"
            aria-hidden="true"
          />
          <div class="mx-4 w-full border-t-2 border-dashed border-subtle" />
          <span
            class="absolute -right-3 h-6 w-6 rounded-full border border-subtle bg-paper"
            aria-hidden="true"
          />
        </div>

        <!-- QR Code & 8-Char HMAC Verify Code Body -->
        <div class="space-y-4 px-6 py-5 text-center">
          <div class="relative mx-auto inline-flex rounded-2xl border border-subtle bg-white p-3 shadow-xs">
            <img
              v-if="qrDataUrl"
              :src="qrDataUrl"
              alt="电子核销二维码"
              class="h-44 w-44 rounded-lg transition-opacity"
              :class="ticket.status === 3 ? 'opacity-30 grayscale' : ''"
            />
            <div v-else class="flex h-44 w-44 items-center justify-center text-stone">
              <QrCode class="h-10 w-10" />
            </div>

            <!-- Used Stamp Overlay -->
            <div
              v-if="ticket.status === 3"
              class="absolute inset-0 flex flex-col items-center justify-center"
            >
              <div
                class="-rotate-12 rounded-xl border-2 border-moss bg-surface/95 px-4 py-1.5 font-mono text-sm font-bold tracking-widest text-moss shadow-sm"
              >
                USED · 已核销
              </div>
              <span v-if="ticket.useTime" class="mt-2 font-mono text-[11px] text-stone tabular-nums">
                {{ dayjs(ticket.useTime).format('YYYY-MM-DD HH:mm') }}
              </span>
            </div>
          </div>

          <!-- 8-char HMAC Code Pill -->
          <div class="space-y-1">
            <div class="text-[11px] tracking-widest text-stone uppercase">
              HMAC-SHA256 电子核销码
            </div>
            <div class="inline-flex items-center gap-2 rounded-full border border-subtle bg-muted/70 px-4 py-1.5">
              <span
                class="font-mono text-lg font-bold tracking-[0.18em] text-ink tabular-nums"
                :class="ticket.status === 3 ? 'line-through text-stone' : ''"
              >
                {{ formattedVerifyCode }}
              </span>
              <button
                v-if="ticket.status === 2"
                type="button"
                aria-label="复制核销码"
                class="cursor-pointer rounded-full p-1 text-stone transition-colors hover:bg-surface hover:text-ink"
                @click="handleCopyCode"
              >
                <Copy class="h-3.5 w-3.5" />
              </button>
            </div>
          </div>

          <!-- Address & Usage Rules -->
          <div class="space-y-2 border-t border-subtle pt-4 text-left text-xs text-stone">
            <div v-if="ticket.shopAddress" class="flex items-start gap-1.5 text-ink">
              <MapPin class="mt-0.5 h-3.5 w-3.5 shrink-0 text-terracotta" />
              <span>{{ ticket.shopAddress }}</span>
            </div>
            <ul v-if="ruleLines.length > 0" class="list-disc space-y-1 pl-4 text-[11px]">
              <li v-for="(line, idx) in ruleLines" :key="idx">{{ line }}</li>
            </ul>
            <div class="pt-1 font-mono text-[11px] text-stone/80 tabular-nums">
              订单编号：{{ ticket.id }}
            </div>
          </div>

          <!-- Simulated In-Store Scan Verification CTA -->
          <div class="pt-2">
            <UiButton
              v-if="ticket.status === 2"
              variant="moss"
              class="w-full"
              :disabled="verifying"
              @click="handleSimulateVerify"
            >
              <ScanLine class="h-4 w-4" />
              <span>{{ verifying ? '门店终端核销中...' : '一键模拟到店扫码核销' }}</span>
            </UiButton>

            <div
              v-else-if="ticket.status === 3"
              class="inline-flex items-center gap-1.5 text-xs font-medium text-moss"
            >
              <CheckCircle2 class="h-4 w-4" />
              <span>该礼遇已完成核销，期待您的探店手记分享</span>
            </div>
          </div>
        </div>
      </div>
    </div>
  </UiDialog>
</template>
