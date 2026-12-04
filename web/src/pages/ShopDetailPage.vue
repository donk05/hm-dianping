<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import dayjs from 'dayjs'
import {
  ArrowLeft,
  Clock,
  Flame,
  MapPin,
  Phone,
  Quote,
  Sparkles,
  Star,
  Ticket,
} from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { useQuery, useQueryClient } from '@tanstack/vue-query'
import { shopApi } from '@/api/modules/shop'
import { blogApi } from '@/api/modules/blog'
import type { Blog, Voucher } from '@/api/types'
import { formatFenToYuan, formatShopScore, splitImages } from '@/lib/utils'
import { useNoteModal } from '@/composables/useNoteModal'
import { useAuthStore } from '@/stores/auth'
import { useUiStore } from '@/stores/ui'
import { useServerClockStore } from '@/stores/serverClock'
import MasonryWaterfall from '@/components/biz/MasonryWaterfall.vue'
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

const { data: shop, isLoading: shopLoading } = useQuery({
  queryKey: computed(() => ['shop-detail', shopId.value]),
  queryFn: () => shopApi.getShopById(shopId.value),
  enabled: computed(() => Boolean(shopId.value)),
})

const { data: vouchers } = useQuery({
  queryKey: computed(() => ['shop-vouchers', shopId.value]),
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

function getVoucherState(v: Voucher) {
  if (v.type !== 1) return 'ORDINARY'
  const now = clockStore.nowMillis
  const begin = v.beginTime ? dayjs(v.beginTime).valueOf() : 0
  const end = v.endTime ? dayjs(v.endTime).valueOf() : Number.MAX_SAFE_INTEGER
  if (begin > now) return 'UPCOMING'
  if (end <= now) return 'ENDED'
  if ((v.stock ?? 0) <= 0) return 'SOLD_OUT'
  return 'LIVE'
}

function calcSoldPercent(v: Voucher): number {
  const init = v.initStock && v.initStock > 0 ? v.initStock : (v.stock ?? 0)
  if (init <= 0) return 0
  const remain = Math.max(0, v.stock ?? 0)
  return Math.min(100, Math.max(0, Math.round(((init - remain) / init) * 100)))
}

async function handleClaimVoucher(v: Voucher) {
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => handleClaimVoucher(v))
    return
  }
  if (v.type !== 1) {
    toast.info('日常到店礼遇券在线直购与核销票夹将在阶段二完整开放')
    return
  }
  const state = getVoucherState(v)
  if (state === 'UPCOMING') {
    toast.info('该场次尚未开售，请留意倒计时')
    return
  }
  if (state === 'SOLD_OUT' || state === 'ENDED') {
    toast.error('本场次礼遇已售罄或结束')
    return
  }

  claimingVoucherId.value = v.id
  try {
    const orderId = await shopApi.seckillVoucher(v.id)
    toast.success(`抢购预占受理成功！订单号：${orderId}`)
    queryClient.invalidateQueries({ queryKey: ['shop-vouchers', shopId.value] })
    queryClient.invalidateQueries({ queryKey: ['home-feed'] })
  } catch (err: any) {
    toast.error(err?.message || '抢购未成功')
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
</script>

<template>
  <div class="space-y-10">
    <!-- Top Breadcrumb -->
    <div>
      <button
        type="button"
        class="inline-flex cursor-pointer items-center gap-1.5 text-xs font-medium text-stone transition-colors hover:text-ink"
        @click="router.back()"
      >
        <ArrowLeft class="h-4 w-4" />
        <span>返回上一页</span>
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
        <div class="grid gap-3 sm:grid-cols-4 lg:col-span-7">
          <div
            class="overflow-hidden rounded-3xl border border-subtle bg-muted sm:col-span-3 sm:row-span-2 aspect-[16/11]"
          >
            <img :src="gallery[0]" :alt="shop.name" class="h-full w-full object-cover" />
          </div>
          <div
            v-for="(img, idx) in gallery.slice(1, 3)"
            :key="idx"
            class="hidden overflow-hidden rounded-2xl border border-subtle bg-muted sm:block aspect-[4/3]"
          >
            <img :src="img" :alt="`${shop.name} ${idx + 2}`" class="h-full w-full object-cover" />
          </div>
        </div>

        <UiCard class="flex flex-col justify-between p-6 sm:p-8 lg:col-span-5">
          <div>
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
          </div>
        </UiCard>
      </section>

      <!-- In-Shop Vouchers & Limited Drops -->
      <section v-if="vouchers && vouchers.length > 0" class="space-y-4">
        <div class="flex items-center gap-2">
          <Ticket class="h-5 w-5 text-terracotta" />
          <h2 class="font-serif text-xl font-bold text-ink">店内好价礼遇</h2>
        </div>

        <div class="grid gap-4 md:grid-cols-2">
          <UiCard
            v-for="v in vouchers"
            :key="v.id"
            class="flex flex-col justify-between p-5"
          >
            <div>
              <div class="flex items-center justify-between gap-2">
                <UiBadge :variant="v.type === 1 ? 'solidTerracotta' : 'amber'">
                  <Flame v-if="v.type === 1" class="h-3 w-3" />
                  <span>{{ v.tag || (v.type === 1 ? '限量秒杀' : '日常礼遇') }}</span>
                </UiBadge>
                <span v-if="v.type === 1" class="font-mono text-xs text-stone tabular-nums">
                  剩余 {{ v.stock ?? 0 }} / {{ v.initStock ?? v.stock ?? 0 }} 份
                </span>
              </div>

              <h3 class="mt-3 text-base font-bold text-ink">{{ v.title }}</h3>
              <p v-if="v.subTitle" class="mt-1 text-xs text-stone">{{ v.subTitle }}</p>

              <div v-if="v.type === 1" class="mt-3">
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

              <UiButton
                :variant="v.type === 1 ? 'primary' : 'ink'"
                size="sm"
                :disabled="claimingVoucherId === v.id || getVoucherState(v) === 'SOLD_OUT'"
                @click="handleClaimVoucher(v)"
              >
                {{
                  claimingVoucherId === v.id
                    ? '受理中...'
                    : v.type === 1
                      ? getVoucherState(v) === 'UPCOMING'
                        ? '即将开售'
                        : getVoucherState(v) === 'SOLD_OUT'
                          ? '已抢光'
                          : '立即抢购'
                      : '领购礼遇'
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
  </div>
</template>
