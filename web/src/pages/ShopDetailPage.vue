<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import dayjs from 'dayjs'
import {
  ArrowLeft,
  ArrowRight,
  Bookmark,
  CheckCircle2,
  Clock,
  Eye,
  Flame,
  Images,
  Loader2,
  MapPin,
  PenLine,
  Phone,
  QrCode,
  Quote,
  Sparkles,
  Star,
  Ticket,
  Timer,
  X,
} from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { useQuery, useQueryClient } from '@tanstack/vue-query'
import { blogApi } from '@/api/modules/blog'
import { favoriteApi } from '@/api/modules/favorite'
import { orderApi } from '@/api/modules/order'
import { shopApi } from '@/api/modules/shop'
import type { Blog, Voucher } from '@/api/types'
import { formatFenToYuan, formatShopScore, splitImages } from '@/lib/utils'
import { useNoteModal } from '@/composables/useNoteModal'
import { useAuthStore } from '@/stores/auth'
import { useServerClockStore } from '@/stores/serverClock'
import { useUiStore } from '@/stores/ui'
import MasonryWaterfall from '@/components/biz/MasonryWaterfall.vue'
import SeckillResultDialog from '@/components/biz/SeckillResultDialog.vue'
import UiBadge from '@/components/ui/UiBadge.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiCard from '@/components/ui/UiCard.vue'
import UiEmptyState from '@/components/ui/UiEmptyState.vue'
import UiProgress from '@/components/ui/UiProgress.vue'
import UiSkeleton from '@/components/ui/UiSkeleton.vue'

const route = useRoute()
const router = useRouter()
const queryClient = useQueryClient()
const authStore = useAuthStore()
const uiStore = useUiStore()
const clockStore = useServerClockStore()
const { openNote } = useNoteModal()

const shopId = computed(() => String(route.params.id || ''))
const claimingVoucherId = ref<string | null>(null)
const queuingOrders = reactive<Record<string, string>>({})

const pollDialogOpen = ref<boolean>(false)
const pollOrderId = ref<string | null>(null)
const pollVoucher = ref<Voucher | null>(null)

const lightboxOpen = ref(false)
const lightboxIdx = ref(0)
const isShopFavorited = ref(false)
const togglingFav = ref(false)

function handleLightboxKeydown(e: KeyboardEvent) {
  if (!lightboxOpen.value) return
  if (e.key === 'Escape') {
    lightboxOpen.value = false
  } else if (e.key === 'ArrowLeft') {
    prevLightboxImg()
  } else if (e.key === 'ArrowRight') {
    nextLightboxImg()
  }
}

onMounted(() => {
  clockStore.syncWithServer()
  window.addEventListener('keydown', handleLightboxKeydown)
})

onUnmounted(() => {
  window.removeEventListener('keydown', handleLightboxKeydown)
})

const { data: shop, isLoading: shopLoading } = useQuery({
  queryKey: computed(() => ['shop-detail', shopId.value, authStore.user?.id || 'guest']),
  queryFn: () => shopApi.getShopById(shopId.value),
  enabled: computed(() => Boolean(shopId.value)),
})

watch(
  () => shop.value?.isFavorite,
  (val) => {
    isShopFavorited.value = Boolean(val)
  },
  { immediate: true }
)

const { data: vouchers, refetch: refetchVouchers } = useQuery({
  queryKey: computed(() => ['shop-vouchers', shopId.value, authStore.user?.id || 'guest']),
  queryFn: () => shopApi.getVouchersOfShop(shopId.value),
  enabled: computed(() => Boolean(shopId.value)),
})

const { data: shopBlogPage, isLoading: blogsLoading } = useQuery({
  queryKey: computed(() => ['shop-blogs', shopId.value]),
  queryFn: () => blogApi.getBlogsOfShop(shopId.value, 1),
  enabled: computed(() => Boolean(shopId.value)),
})

const gallery = computed(() => splitImages(shop.value?.images, shop.value?.cover))
const tags = computed(() =>
  (shop.value?.tags || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean)
)

function getVoucherPhase(v: Voucher) {
  if (queuingOrders[v.id] || v.userOrderStatus === 0) return 'QUEUING'
  if (v.claimed) {
    if (v.userOrderStatus === 1) return 'CLAIMED_UNPAID'
    if (v.userOrderStatus === 2) return 'CLAIMED_PAID'
    if (v.userOrderStatus === 3) return 'CLAIMED_USED'
    if (v.userOrderStatus === 4) return 'CLAIMED_CANCELLED'
    return 'CLAIMED_UNPAID'
  }
  if (v.type !== 1) return 'ORDINARY'
  const now = clockStore.nowMillis
  const begin = v.beginTime ? dayjs(v.beginTime).valueOf() : 0
  const end = v.endTime ? dayjs(v.endTime).valueOf() : Number.MAX_SAFE_INTEGER
  if (begin > now) return 'UPCOMING'
  if (end <= now || v.status === 3) return 'ENDED'
  if ((v.stock ?? 0) <= 0) return 'SOLD_OUT'
  return 'LIVE'
}

function formatVoucherCountdown(v: Voucher): string {
  const now = clockStore.nowMillis
  const begin = v.beginTime ? dayjs(v.beginTime).valueOf() : 0
  const end = v.endTime ? dayjs(v.endTime).valueOf() : 0
  const isUpcoming = begin > now
  const target = isUpcoming ? begin : end
  const diffSec = Math.max(0, Math.floor((target - now) / 1000))
  const h = String(Math.floor(diffSec / 3600)).padStart(2, '0')
  const m = String(Math.floor((diffSec % 3600) / 60)).padStart(2, '0')
  const s = String(diffSec % 60).padStart(2, '0')
  return `${isUpcoming ? '距开售' : '距结束'} ${h}:${m}:${s}`
}

function calcSoldPercent(v: Voucher): number {
  const init = v.initStock && v.initStock > 0 ? v.initStock : (v.stock ?? 0)
  if (init <= 0) return (v.stock ?? 0) <= 0 ? 100 : 0
  const remain = Math.max(0, v.stock ?? 0)
  return Math.min(100, Math.max(0, Math.round(((init - remain) / init) * 100)))
}

function handlePollResolved(_state: 'CREATED' | 'FAILED', _orderId: string) {
  if (pollVoucher.value) {
    delete queuingOrders[pollVoucher.value.id]
  }
  refetchVouchers()
}

async function handleClaimVoucher(v: Voucher) {
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => handleClaimVoucher(v))
    return
  }

  const phase = getVoucherPhase(v)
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
  if (
    phase === 'CLAIMED_CANCELLED' ||
    phase === 'UPCOMING' ||
    phase === 'SOLD_OUT' ||
    phase === 'ENDED'
  ) {
    return
  }

  claimingVoucherId.value = v.id
  try {
    if (v.type === 1) {
      const orderId = await orderApi.seckillVoucher(v.id)
      queuingOrders[v.id] = orderId
      pollVoucher.value = v
      pollOrderId.value = orderId
      pollDialogOpen.value = true
      queryClient.invalidateQueries({ queryKey: ['shop-vouchers', shopId.value] })
      queryClient.invalidateQueries({ queryKey: ['drops'] })
      queryClient.invalidateQueries({ queryKey: ['home-feed'] })
    } else {
      const orderId = await orderApi.claimOrdinaryVoucher(v.id)
      toast.success('礼遇领购成功，正在跳转收银台完成支付...')
      await refetchVouchers()
      router.push({ path: '/me/orders', query: { pay: orderId } })
    }
  } catch (err: any) {
    toast.error(err?.message || '操作未成功')
    refetchVouchers()
  } finally {
    claimingVoucherId.value = null
  }
}

async function handleToggleLike(blog: Blog) {
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => handleToggleLike(blog))
    return
  }
  try {
    await blogApi.likeBlog(blog.id)
    queryClient.invalidateQueries({ queryKey: ['shop-blogs', shopId.value] })
  } catch (err: any) {
    toast.error(err?.message || '点赞失败')
  }
}

function openLightbox(index: number) {
  if (gallery.value.length === 0) return
  lightboxIdx.value = Math.max(0, Math.min(index, gallery.value.length - 1))
  lightboxOpen.value = true
}

function prevLightboxImg() {
  if (gallery.value.length <= 1) return
  lightboxIdx.value = (lightboxIdx.value - 1 + gallery.value.length) % gallery.value.length
}

function nextLightboxImg() {
  if (gallery.value.length <= 1) return
  lightboxIdx.value = (lightboxIdx.value + 1) % gallery.value.length
}

async function handleToggleShopFavorite() {
  if (!shop.value) return
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => handleToggleShopFavorite())
    return
  }
  if (togglingFav.value) return
  togglingFav.value = true
  try {
    const res = await favoriteApi.toggleFavorite(1, shop.value.id)
    isShopFavorited.value = res.isFavorite
    toast.success(res.isFavorite ? '已加入心愿单收藏夹' : '已从心愿单移除')
    queryClient.invalidateQueries({ queryKey: ['my-favorite-shops'] })
    queryClient.invalidateQueries({ queryKey: ['shop-detail', shopId.value] })
  } catch (err: any) {
    toast.error(err?.message || '收藏操作失败')
  } finally {
    togglingFav.value = false
  }
}

function goWriteNoteForShop() {
  if (!shop.value) return
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => goWriteNoteForShop())
    return
  }
  router.push({ path: '/publish', query: { shopId: shop.value.id, shopName: shop.value.name } })
}
</script>

<template>
  <div class="space-y-10">
    <!-- Top Breadcrumb -->
    <div class="flex items-center justify-between">
      <button
        type="button"
        class="inline-flex cursor-pointer items-center gap-1.5 text-xs font-medium text-stone transition-colors hover:text-ink"
        @click="router.back()"
      >
        <ArrowLeft class="h-4 w-4" />
        <span>返回上一页</span>
      </button>

      <button
        v-if="authStore.isAuthenticated"
        type="button"
        class="inline-flex cursor-pointer items-center gap-1.5 text-xs font-semibold text-terracotta hover:underline"
        @click="router.push('/me/orders')"
      >
        <Ticket class="h-3.5 w-3.5" />
        <span>我的电子券包</span>
      </button>
    </div>

    <div v-if="shopLoading" class="space-y-6">
      <UiSkeleton class="h-80 w-full rounded-3xl" />
      <UiSkeleton class="h-40 w-full rounded-3xl" />
    </div>

    <UiEmptyState
      v-else-if="!shop"
      title="未找到该店铺"
      description="这家角落小店可能已迁址或暂未收录。"
    />

    <template v-else>
      <!-- Bento Header Photo Gallery + Editorial Shop Card -->
      <section class="grid gap-6 lg:grid-cols-12">
        <div class="relative grid gap-3 sm:grid-cols-4 lg:col-span-7">
          <button
            type="button"
            class="group relative overflow-hidden rounded-3xl border border-subtle bg-muted sm:col-span-3 sm:row-span-2 aspect-[16/11] cursor-pointer text-left"
            @click="openLightbox(0)"
          >
            <img
              :src="gallery[0]"
              :alt="shop.name"
              class="h-full w-full object-cover transition-transform duration-500 group-hover:scale-103"
            />
            <span
              class="absolute right-3 bottom-3 inline-flex items-center gap-1.5 rounded-full bg-black/55 px-3 py-1.5 text-xs font-medium text-white backdrop-blur-md"
            >
              <Images class="h-3.5 w-3.5" />
              <span>查看画廊 ({{ gallery.length }} 张)</span>
            </span>
          </button>
          <button
            v-for="(img, idx) in gallery.slice(1, 3)"
            :key="idx"
            type="button"
            class="group hidden overflow-hidden rounded-2xl border border-subtle bg-muted sm:block aspect-[4/3] cursor-pointer"
            @click="openLightbox(idx + 1)"
          >
            <img
              :src="img"
              :alt="`${shop.name} ${idx + 2}`"
              class="h-full w-full object-cover transition-transform duration-500 group-hover:scale-105"
            />
          </button>
        </div>

        <UiCard class="flex flex-col justify-between p-6 sm:p-8 lg:col-span-5">
          <div>
            <div class="flex flex-wrap items-center justify-between gap-2">
              <div class="flex flex-wrap items-center gap-2">
                <UiBadge v-if="shop.featured" variant="amber">CORNER SELECT 编辑精选</UiBadge>
                <UiBadge variant="moss" class="tabular-nums">
                  <Star class="h-3 w-3 fill-current" />
                  {{ formatShopScore(shop.score) }} 分
                </UiBadge>
                <span v-if="shop.avgPrice" class="font-mono text-xs text-stone tabular-nums">
                  人均 ¥{{ shop.avgPrice }}
                </span>
              </div>

              <button
                type="button"
                :disabled="togglingFav"
                class="inline-flex cursor-pointer items-center gap-1.5 rounded-full border px-3 py-1.5 text-xs font-semibold transition-all"
                :class="
                  isShopFavorited
                    ? 'border-terracotta/50 bg-terracotta/12 text-terracotta'
                    : 'border-subtle bg-muted/60 text-ink hover:border-terracotta/40 hover:text-terracotta'
                "
                @click="handleToggleShopFavorite"
              >
                <Bookmark class="h-3.5 w-3.5" :class="isShopFavorited ? 'fill-current' : ''" />
                <span>{{ isShopFavorited ? '已收藏心愿单' : '收藏好店' }}</span>
              </button>
            </div>

            <h1 class="mt-3 font-serif text-2xl font-bold text-ink sm:text-3xl">
              {{ shop.name }}
            </h1>

            <div
              v-if="shop.intro"
              class="mt-4 rounded-2xl border-l-2 border-terracotta bg-muted/55 p-3.5 text-xs leading-relaxed text-ink/90 sm:text-sm"
            >
              <Quote class="mb-1 h-3.5 w-3.5 text-terracotta" />
              {{ shop.intro }}
            </div>

            <div v-if="tags.length > 0" class="mt-4 flex flex-wrap gap-1.5">
              <UiBadge v-for="t in tags" :key="t" variant="default">{{ t }}</UiBadge>
            </div>
          </div>

          <div class="mt-6 space-y-2.5 border-t border-subtle pt-5 text-xs text-stone sm:text-sm">
            <div class="flex items-start gap-2">
              <MapPin class="mt-0.5 h-4 w-4 shrink-0 text-terracotta" />
              <span class="text-ink">
                {{ shop.city || '杭州' }} · {{ shop.area ? `${shop.area} · ` : '' }}{{ shop.address }}
              </span>
            </div>
            <div v-if="shop.openHours" class="flex items-center gap-2">
              <Clock class="h-4 w-4 shrink-0 text-moss" />
              <span>营业时间：{{ shop.openHours }}</span>
            </div>
            <div v-if="shop.phone" class="flex items-center gap-2">
              <Phone class="h-4 w-4 shrink-0 text-stone" />
              <span class="font-mono tabular-nums">{{ shop.phone }}</span>
            </div>
            <div class="flex items-center justify-between pt-2">
              <span
                v-if="shop.viewCount != null"
                class="inline-flex items-center gap-1 text-xs text-stone tabular-nums"
              >
                <Eye class="h-3.5 w-3.5" />
                {{ shop.viewCount }} 位漫游者到访关注
              </span>
              <span v-else />
              <UiButton variant="outline" size="sm" @click="goWriteNoteForShop">
                <PenLine class="h-3.5 w-3.5 text-terracotta" />
                <span>写本店探店手记</span>
              </UiButton>
            </div>
          </div>
        </UiCard>
      </section>

      <!-- In-Shop Vouchers & Limited Drops -->
      <section v-if="vouchers && vouchers.length > 0" class="space-y-4">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div class="flex items-center gap-2">
            <Ticket class="h-5 w-5 text-terracotta" />
            <h2 class="font-serif text-xl font-bold text-ink">店内好价礼遇</h2>
          </div>
          <span class="text-xs text-stone">每人每券限购 1 张 · 支持到店出示动态码即时核销</span>
        </div>

        <div class="grid gap-4 md:grid-cols-2">
          <UiCard
            v-for="v in vouchers"
            :key="v.id"
            class="flex flex-col justify-between p-5"
          >
            <div>
              <div class="flex flex-wrap items-center justify-between gap-2">
                <UiBadge :variant="v.type === 1 ? 'solidTerracotta' : 'amber'">
                  <Flame v-if="v.type === 1" class="h-3 w-3" />
                  <span>{{ v.tag || (v.type === 1 ? '限量秒杀' : '日常到店礼遇') }}</span>
                </UiBadge>

                <span
                  v-if="v.type === 1"
                  class="inline-flex items-center gap-1 font-mono text-xs text-ink tabular-nums"
                >
                  <Timer class="h-3.5 w-3.5 text-terracotta" />
                  {{ formatVoucherCountdown(v) }}
                </span>
                <span v-else class="font-mono text-[11px] text-stone">每人限购 1 张</span>
              </div>

              <h3 class="mt-3 text-base font-bold text-ink">{{ v.title }}</h3>
              <p v-if="v.subTitle" class="mt-1 text-xs text-stone">{{ v.subTitle }}</p>

              <div v-if="v.type === 1" class="mt-3 space-y-1">
                <div class="flex justify-between font-mono text-[11px] text-stone tabular-nums">
                  <span>已抢 {{ calcSoldPercent(v) }}%</span>
                  <span>剩余 {{ v.stock ?? 0 }} / {{ v.initStock ?? v.stock ?? 0 }} 份</span>
                </div>
                <UiProgress :value="calcSoldPercent(v)" tone="terracotta" />
              </div>
            </div>

            <div class="mt-5 flex items-center justify-between border-t border-dashed border-subtle pt-4">
              <div class="flex items-baseline gap-2 tabular-nums">
                <span class="font-mono text-2xl font-bold text-terracotta">
                  ¥{{ formatFenToYuan(v.payValue) }}
                </span>
                <span class="font-mono text-xs text-stone line-through">
                  抵 ¥{{ formatFenToYuan(v.actualValue) }}
                </span>
              </div>

              <!-- Shop Voucher CTA State Machine -->
              <UiButton
                v-if="getVoucherPhase(v) === 'QUEUING'"
                variant="outline"
                size="sm"
                @click="handleClaimVoucher(v)"
              >
                <Loader2 class="h-3.5 w-3.5 animate-spin text-terracotta" />
                <span>排队中 · 看进度</span>
              </UiButton>

              <UiButton
                v-else-if="getVoucherPhase(v) === 'CLAIMED_UNPAID'"
                variant="primary"
                size="sm"
                @click="handleClaimVoucher(v)"
              >
                去支付锁单
              </UiButton>

              <UiButton
                v-else-if="getVoucherPhase(v) === 'CLAIMED_PAID'"
                variant="moss"
                size="sm"
                @click="handleClaimVoucher(v)"
              >
                <QrCode class="h-3.5 w-3.5" />
                <span>查看核销码</span>
              </UiButton>

              <UiButton
                v-else-if="getVoucherPhase(v) === 'CLAIMED_USED'"
                variant="outline"
                size="sm"
                @click="handleClaimVoucher(v)"
              >
                <CheckCircle2 class="h-3.5 w-3.5 text-moss" />
                <span>已核销票根</span>
              </UiButton>

              <UiButton
                v-else-if="getVoucherPhase(v) === 'CLAIMED_CANCELLED'"
                variant="subtle"
                size="sm"
                disabled
              >
                已取消 · 限购1张
              </UiButton>

              <UiButton
                v-else
                :variant="v.type === 1 ? 'primary' : 'ink'"
                size="sm"
                :disabled="
                  claimingVoucherId === v.id ||
                  getVoucherPhase(v) === 'UPCOMING' ||
                  getVoucherPhase(v) === 'SOLD_OUT' ||
                  getVoucherPhase(v) === 'ENDED'
                "
                @click="handleClaimVoucher(v)"
              >
                {{
                  claimingVoucherId === v.id
                    ? '受理中...'
                    : v.type === 1
                      ? getVoucherPhase(v) === 'UPCOMING'
                        ? '即将开售'
                        : getVoucherPhase(v) === 'SOLD_OUT'
                          ? '已抢光'
                          : getVoucherPhase(v) === 'ENDED'
                            ? '已结束'
                            : '立即抢购'
                      : '一键领购'
                }}
              </UiButton>
            </div>
          </UiCard>
        </div>
      </section>

      <!-- Related Shop Notes -->
      <section class="space-y-4">
        <div class="flex items-center justify-between">
          <div class="flex items-center gap-2">
            <Sparkles class="h-5 w-5 text-amber" />
            <h2 class="font-serif text-xl font-bold text-ink">
              本店真实探店手记
              <span class="ml-1 font-mono text-sm font-normal text-stone tabular-nums">
                ({{ shopBlogPage?.total ?? 0 }})
              </span>
            </h2>
          </div>
        </div>

        <UiEmptyState
          v-if="!blogsLoading && (!shopBlogPage?.data || shopBlogPage.data.length === 0)"
          title="暂未收录本店手记"
          description="去店里坐坐，成为第一位记录这里光影与风味的人吧。"
        />

        <MasonryWaterfall
          v-else
          :items="shopBlogPage?.data || []"
          :loading="blogsLoading"
          :max-cols="4"
          @select="openNote($event.id)"
          @toggle-like="handleToggleLike"
        />
      </section>
    </template>

    <!-- Seckill Exponential Backoff Result Dialog -->
    <SeckillResultDialog
      v-model:open="pollDialogOpen"
      :order-id="pollOrderId"
      :voucher="pollVoucher"
      @resolved="handlePollResolved"
    />

    <!-- Fullscreen Editorial Photo Lightbox -->
    <Teleport to="body">
      <div
        v-if="lightboxOpen && gallery.length > 0"
        class="fixed inset-0 z-50 flex flex-col items-center justify-center bg-black/92 p-4 backdrop-blur-md"
        role="dialog"
        aria-modal="true"
        aria-label="店铺图片画廊预览"
        @click.self="lightboxOpen = false"
      >
        <div class="flex w-full max-w-5xl items-center justify-between pb-3 text-white">
          <div class="flex items-center gap-2 text-sm font-medium">
            <span class="font-serif">{{ shop?.name }}</span>
            <span class="font-mono text-xs text-white/65 tabular-nums">
              {{ lightboxIdx + 1 }} / {{ gallery.length }}
            </span>
          </div>
          <button
            type="button"
            aria-label="关闭灯箱"
            class="inline-flex h-9 w-9 cursor-pointer items-center justify-center rounded-full bg-white/15 text-white transition-colors hover:bg-white/25"
            @click="lightboxOpen = false"
          >
            <X class="h-5 w-5" />
          </button>
        </div>

        <div class="relative flex max-h-[75vh] w-full max-w-5xl flex-1 items-center justify-center">
          <img
            :src="gallery[lightboxIdx]"
            :alt="`${shop?.name} 实拍 ${lightboxIdx + 1}`"
            class="max-h-[75vh] max-w-full rounded-2xl object-contain select-none"
          />

          <template v-if="gallery.length > 1">
            <button
              type="button"
              aria-label="上一张"
              class="absolute left-2 inline-flex h-11 w-11 cursor-pointer items-center justify-center rounded-full bg-black/55 text-white transition-colors hover:bg-black/80"
              @click="prevLightboxImg"
            >
              <ArrowLeft class="h-5 w-5" />
            </button>
            <button
              type="button"
              aria-label="下一张"
              class="absolute right-2 inline-flex h-11 w-11 cursor-pointer items-center justify-center rounded-full bg-black/55 text-white transition-colors hover:bg-black/80"
              @click="nextLightboxImg"
            >
              <ArrowRight class="h-5 w-5" />
            </button>
          </template>
        </div>

        <div
          v-if="gallery.length > 1"
          class="mt-4 flex max-w-full items-center gap-2 overflow-x-auto pb-1"
        >
          <button
            v-for="(thumb, idx) in gallery"
            :key="idx"
            type="button"
            class="h-14 w-20 shrink-0 cursor-pointer overflow-hidden rounded-lg border-2 transition-all"
            :class="idx === lightboxIdx ? 'border-terracotta opacity-100' : 'border-transparent opacity-55 hover:opacity-85'"
            @click="lightboxIdx = idx"
          >
            <img :src="thumb" :alt="`缩略图 ${idx + 1}`" class="h-full w-full object-cover" />
          </button>
        </div>
      </div>
    </Teleport>
  </div>
</template>
