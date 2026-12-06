<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import dayjs from 'dayjs'
import {
  ArrowLeft,
  ChevronLeft,
  ChevronRight,
  Clock,
  CreditCard,
  Flame,
  QrCode,
  Sparkles,
  Store,
  Ticket,
} from 'lucide-vue-next'
import { useQuery, useQueryClient } from '@tanstack/vue-query'
import { orderApi } from '@/api/modules/order'
import type { VoucherOrderDetail } from '@/api/types'
import { formatFenToYuan, resolveImage } from '@/lib/utils'
import { useAuthStore } from '@/stores/auth'
import { useServerClockStore } from '@/stores/serverClock'
import { useUiStore } from '@/stores/ui'
import CancelOrderDialog from '@/components/biz/CancelOrderDialog.vue'
import CashierPayDialog from '@/components/biz/CashierPayDialog.vue'
import ElectronicTicketDialog from '@/components/biz/ElectronicTicketDialog.vue'
import UiBadge from '@/components/ui/UiBadge.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiCard from '@/components/ui/UiCard.vue'
import UiEmptyState from '@/components/ui/UiEmptyState.vue'
import UiSkeleton from '@/components/ui/UiSkeleton.vue'
import UiTabs, { type TabOption } from '@/components/ui/UiTabs.vue'

const route = useRoute()
const router = useRouter()
const queryClient = useQueryClient()
const authStore = useAuthStore()
const uiStore = useUiStore()
const clockStore = useServerClockStore()

const activeTab = ref<string>('all')
const currentPage = ref<number>(1)

const cashierOpen = ref<boolean>(false)
const cashierOrder = ref<VoucherOrderDetail | null>(null)

const cancelOpen = ref<boolean>(false)
const cancelTargetOrder = ref<VoucherOrderDetail | null>(null)

const ticketOpen = ref<boolean>(false)
const ticketOrderId = ref<string | null>(null)
const ticketInitialOrder = ref<VoucherOrderDetail | null>(null)

const expiredTriggeredIds = new Set<string>()

const tabOptions: TabOption[] = [
  { value: 'all', label: '全部订单' },
  { value: '1', label: '待支付' },
  { value: '2', label: '待核销券包' },
  { value: '3', label: '已核销' },
  { value: '4', label: '已取消' },
]

const statusFilter = computed<number | null>(() => {
  if (activeTab.value === 'all') return null
  const parsed = Number(activeTab.value)
  return Number.isNaN(parsed) ? null : parsed
})

watch(activeTab, () => {
  currentPage.value = 1
})

const {
  data: orderPage,
  isLoading,
  refetch,
} = useQuery({
  queryKey: computed(() => [
    'my-orders',
    authStore.user?.id,
    statusFilter.value,
    currentPage.value,
  ]),
  queryFn: () =>
    orderApi.getMyOrders({
      status: statusFilter.value,
      current: currentPage.value,
    }),
  enabled: computed(() => authStore.isAuthenticated),
})

const orders = computed(() => orderPage.value?.data || [])
const totalCount = computed(() => orderPage.value?.total ?? 0)
const totalPages = computed(() => Math.max(1, Math.ceil(totalCount.value / 10)))

onMounted(() => {
  clockStore.syncWithServer()
})

// 处理从抢购成功弹窗或礼遇卡片跳转过来的 ?pay=orderId / ?ticket=orderId 深链
watch(
  () => [authStore.isAuthenticated, route.query.pay, route.query.ticket] as const,
  async ([authed, payId, ticketId]) => {
    if (!authed) return
    if (typeof payId === 'string' && payId) {
      const nextQuery = { ...route.query }
      delete nextQuery.pay
      router.replace({ path: route.path, query: nextQuery })
      try {
        const detail = await orderApi.getOrderById(payId)
        if (detail.status === 1) {
          openCashier(detail)
        } else if (detail.status === 2 || detail.status === 3) {
          openTicket(detail)
        }
      } catch {
        // 忽略深链预加载异常
      }
    } else if (typeof ticketId === 'string' && ticketId) {
      const nextQuery = { ...route.query }
      delete nextQuery.ticket
      router.replace({ path: route.path, query: nextQuery })
      ticketOrderId.value = ticketId
      ticketInitialOrder.value = null
      ticketOpen.value = true
    }
  },
  { immediate: true }
)

function getRemainPaySeconds(order: VoucherOrderDetail): number {
  const expireMs = order.expireTime
    ? dayjs(order.expireTime).valueOf()
    : dayjs(order.createTime).add(15, 'minute').valueOf()
  const diff = Math.floor((expireMs - clockStore.nowMillis) / 1000)
  if (diff <= 0 && order.status === 1 && !expiredTriggeredIds.has(order.id)) {
    expiredTriggeredIds.add(order.id)
    window.setTimeout(() => {
      refetch()
    }, 1500)
  }
  return Math.max(0, diff)
}

function formatPayCountdown(order: VoucherOrderDetail): string {
  const sec = getRemainPaySeconds(order)
  const mm = String(Math.floor(sec / 60)).padStart(2, '0')
  const ss = String(sec % 60).padStart(2, '0')
  return `${mm}:${ss}`
}

function getStatusMeta(status: number) {
  switch (status) {
    case 1:
      return { label: '待支付', badgeVariant: 'terracotta' as const }
    case 2:
      return { label: '待到店核销', badgeVariant: 'moss' as const }
    case 3:
      return { label: '已核销使用', badgeVariant: 'default' as const }
    case 4:
      return { label: '已取消 / 关闭', badgeVariant: 'default' as const }
    default:
      return { label: '处理中', badgeVariant: 'amber' as const }
  }
}

function openCashier(order: VoucherOrderDetail) {
  cashierOrder.value = order
  cashierOpen.value = true
}

function openCancelConfirm(order: VoucherOrderDetail) {
  cancelTargetOrder.value = order
  cancelOpen.value = true
}

function openTicket(order: VoucherOrderDetail) {
  ticketOrderId.value = order.id
  ticketInitialOrder.value = order
  ticketOpen.value = true
}

async function handleOrderPaid(orderId: string) {
  await refetch()
  queryClient.invalidateQueries({ queryKey: ['profile-info'] })
  queryClient.invalidateQueries({ queryKey: ['drops'] })
  queryClient.invalidateQueries({ queryKey: ['shop-vouchers'] })
  // 支付完成后立即弹出新鲜签发的打孔电子核销票根
  ticketOrderId.value = orderId
  ticketInitialOrder.value = null
  ticketOpen.value = true
}

function handleOrderMutated() {
  refetch()
  queryClient.invalidateQueries({ queryKey: ['drops'] })
  queryClient.invalidateQueries({ queryKey: ['shop-vouchers'] })
}
</script>

<template>
  <div class="space-y-8">
    <!-- Top Editorial Breadcrumb & Masthead -->
    <div class="flex flex-wrap items-center justify-between gap-4">
      <div class="space-y-1">
        <button
          type="button"
          class="inline-flex cursor-pointer items-center gap-1.5 text-xs font-medium text-stone transition-colors hover:text-ink"
          @click="router.push('/me')"
        >
          <ArrowLeft class="h-3.5 w-3.5" />
          <span>返回个人主页</span>
        </button>
        <div class="flex items-center gap-2.5 pt-1">
          <h1 class="font-serif text-2xl font-bold text-ink sm:text-3xl">我的订单与电子券包</h1>
          <UiBadge variant="amber" class="font-mono text-[10px]">PASS WALLET</UiBadge>
        </div>
        <p class="text-xs text-stone">
          管理您的限时好价抢购订单、15 分钟锁单收银与到店二维码核销票根。
        </p>
      </div>

      <UiButton variant="outline" size="sm" @click="router.push('/drops')">
        <Flame class="h-3.5 w-3.5 text-terracotta" />
        <span>去逛限时好价</span>
      </UiButton>
    </div>

    <!-- Guest Empty Guard -->
    <UiEmptyState
      v-if="!authStore.isAuthenticated"
      title="登录后查看您的电子礼遇券包"
      description="登录后即可随时调取已购好价礼遇的动态核销二维码与订单流水。"
    >
      <template #action>
        <UiButton variant="primary" @click="uiStore.openLoginDrawer()">立即登录</UiButton>
      </template>
    </UiEmptyState>

    <template v-else>
      <!-- Filter Tabs -->
      <div class="overflow-x-auto pb-1 no-scrollbar">
        <UiTabs v-model="activeTab" :options="tabOptions" />
      </div>

      <!-- Loading Skeletons -->
      <div v-if="isLoading" class="space-y-4">
        <UiSkeleton v-for="n in 3" :key="n" class="h-44 w-full rounded-3xl" />
      </div>

      <!-- Empty List -->
      <UiEmptyState
        v-else-if="orders.length === 0"
        title="当前分类下暂无礼遇订单"
        description="去「限时好价 Drops」或精选小店看看主理人准备的当季赏味套餐吧。"
      >
        <template #action>
          <UiButton variant="primary" size="sm" @click="router.push('/drops')">
            探索今日发售日历
          </UiButton>
        </template>
      </UiEmptyState>

      <!-- Perforated Ticket Order Cards -->
      <div v-else class="space-y-4">
        <UiCard
          v-for="order in orders"
          :key="order.id"
          class="relative overflow-hidden p-0 transition-shadow hover:shadow-md"
        >
          <!-- Upper Section: Shop & Voucher Info -->
          <div class="p-5 sm:p-6">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <div class="flex items-center gap-2">
                <button
                  v-if="order.shopId"
                  type="button"
                  class="inline-flex cursor-pointer items-center gap-1.5 text-xs font-semibold text-ink hover:text-terracotta"
                  @click="router.push(`/shop/${order.shopId}`)"
                >
                  <Store class="h-3.5 w-3.5 text-amber" />
                  <span>{{ order.shopName || '城隅特约商户' }}</span>
                  <span v-if="order.shopArea" class="font-normal text-stone">
                    · {{ order.shopArea }}
                  </span>
                </button>
                <UiBadge :variant="order.voucherType === 1 ? 'terracotta' : 'amber'">
                  {{ order.voucherType === 1 ? '秒杀限定' : '日常好价' }}
                </UiBadge>
              </div>

              <div class="flex items-center gap-2.5">
                <span
                  v-if="order.status === 1"
                  class="inline-flex items-center gap-1 rounded-full bg-terracotta/12 px-2.5 py-0.5 font-mono text-xs font-bold text-terracotta tabular-nums"
                >
                  <Clock class="h-3.5 w-3.5" />
                  {{
                    getRemainPaySeconds(order) > 0
                      ? `剩余支付 ${formatPayCountdown(order)}`
                      : '超时关单处理中'
                  }}
                </span>
                <UiBadge :variant="getStatusMeta(order.status).badgeVariant">
                  {{ getStatusMeta(order.status).label }}
                </UiBadge>
              </div>
            </div>

            <div class="mt-4 flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
              <div class="flex items-start gap-4">
                <img
                  :src="resolveImage(order.voucherCover)"
                  :alt="order.voucherTitle"
                  class="h-18 w-18 shrink-0 rounded-2xl border border-subtle object-cover"
                  loading="lazy"
                  decoding="async"
                />
                <div class="min-w-0 space-y-1">
                  <h2 class="font-serif text-lg font-bold text-ink">
                    {{ order.voucherTitle || '城隅精选礼遇券' }}
                  </h2>
                  <p v-if="order.voucherSubTitle" class="text-xs text-stone">
                    {{ order.voucherSubTitle }}
                  </p>
                  <div class="flex flex-wrap items-center gap-x-4 gap-y-1 pt-1 font-mono text-[11px] text-stone tabular-nums">
                    <span>单号 {{ order.id }}</span>
                    <span v-if="order.createTime">
                      下单 {{ dayjs(order.createTime).format('YYYY-MM-DD HH:mm') }}
                    </span>
                  </div>
                </div>
              </div>

              <div class="flex items-baseline gap-2 sm:flex-col sm:items-end sm:gap-0.5 tabular-nums">
                <div class="flex items-baseline gap-1">
                  <span class="text-xs text-stone">实付</span>
                  <span class="font-mono text-2xl font-bold text-ink">
                    ¥{{ formatFenToYuan(order.payValue) }}
                  </span>
                </div>
                <span class="font-mono text-xs text-stone line-through">
                  面值 ¥{{ formatFenToYuan(order.actualValue) }}
                </span>
              </div>
            </div>
          </div>

          <!-- Perforation Line -->
          <div class="relative flex items-center">
            <span
              class="absolute -left-2.5 h-5 w-5 rounded-full border border-subtle bg-paper"
              aria-hidden="true"
            />
            <div class="w-full border-t border-dashed border-subtle" />
            <span
              class="absolute -right-2.5 h-5 w-5 rounded-full border border-subtle bg-paper"
              aria-hidden="true"
            />
          </div>

          <!-- Lower Action Bar -->
          <div
            class="flex flex-wrap items-center justify-between gap-3 bg-muted/35 px-5 py-3.5 sm:px-6"
          >
            <div class="text-xs text-stone">
              <template v-if="order.status === 1">
                锁单期间库存已为您保留，支付成功立赠漫游积分。
              </template>
              <template v-else-if="order.status === 2">
                <span class="inline-flex items-center gap-1.5 font-medium text-moss">
                  <Sparkles class="h-3.5 w-3.5" />
                  电子核销码已就绪：
                  <strong class="font-mono tracking-wider">{{ order.verifyCode }}</strong>
                </span>
              </template>
              <template v-else-if="order.status === 3">
                核销时间：
                <span class="font-mono tabular-nums">
                  {{ order.useTime ? dayjs(order.useTime).format('YYYY-MM-DD HH:mm') : '已完成' }}
                </span>
              </template>
              <template v-else>
                订单已取消并回补库存（根据每人限购 1 张规则，不再恢复抢购资格）。
              </template>
            </div>

            <div class="flex items-center gap-2.5">
              <!-- Unpaid Actions -->
              <template v-if="order.status === 1">
                <UiButton variant="outline" size="sm" @click="openCancelConfirm(order)">
                  取消订单
                </UiButton>
                <UiButton
                  variant="primary"
                  size="sm"
                  :disabled="getRemainPaySeconds(order) <= 0"
                  @click="openCashier(order)"
                >
                  <CreditCard class="h-3.5 w-3.5" />
                  <span>立即支付</span>
                </UiButton>
              </template>

              <!-- Paid -> Show QR & Verify -->
              <template v-else-if="order.status === 2">
                <UiButton variant="moss" size="sm" @click="openTicket(order)">
                  <QrCode class="h-3.5 w-3.5" />
                  <span>出示核销券码</span>
                </UiButton>
              </template>

              <!-- Used -> View Stub -->
              <template v-else-if="order.status === 3">
                <UiButton variant="outline" size="sm" @click="openTicket(order)">
                  <Ticket class="h-3.5 w-3.5" />
                  <span>查看电子票根</span>
                </UiButton>
              </template>

              <!-- Cancelled -> Browse Shop -->
              <template v-else-if="order.shopId">
                <UiButton
                  variant="ghost"
                  size="sm"
                  @click="router.push(`/shop/${order.shopId}`)"
                >
                  进店看看
                </UiButton>
              </template>
            </div>
          </div>
        </UiCard>

        <!-- Pagination -->
        <div
          v-if="totalPages > 1"
          class="flex items-center justify-center gap-3 pt-4 font-mono text-xs tabular-nums"
        >
          <UiButton
            variant="outline"
            size="sm"
            :disabled="currentPage <= 1"
            @click="currentPage -= 1"
          >
            <ChevronLeft class="h-4 w-4" />
            <span>上一页</span>
          </UiButton>
          <span class="text-stone">第 {{ currentPage }} / {{ totalPages }} 页</span>
          <UiButton
            variant="outline"
            size="sm"
            :disabled="currentPage >= totalPages"
            @click="currentPage += 1"
          >
            <span>下一页</span>
            <ChevronRight class="h-4 w-4" />
          </UiButton>
        </div>
      </div>
    </template>

    <!-- Modals -->
    <CashierPayDialog
      v-model:open="cashierOpen"
      :order="cashierOrder"
      @paid="handleOrderPaid"
    />

    <CancelOrderDialog
      v-model:open="cancelOpen"
      :order="cancelTargetOrder"
      @cancelled="handleOrderMutated"
    />

    <ElectronicTicketDialog
      v-model:open="ticketOpen"
      :order-id="ticketOrderId"
      :initial-order="ticketInitialOrder"
      @verified="handleOrderMutated"
    />
  </div>
</template>
