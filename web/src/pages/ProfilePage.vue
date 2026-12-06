<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  ArrowUpRight,
  Bookmark,
  BookOpen,
  CalendarCheck2,
  Eye,
  Heart,
  KeyRound,
  LogOut,
  MapPin,
  PenLine,
  Settings2,
  Sparkles,
  Star,
  Store,
  Ticket,
  Users,
} from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { useQuery, useQueryClient } from '@tanstack/vue-query'
import { blogApi } from '@/api/modules/blog'
import { favoriteApi } from '@/api/modules/favorite'
import { userApi } from '@/api/modules/user'
import type { Blog } from '@/api/types'
import { useNoteModal } from '@/composables/useNoteModal'
import { formatShopScore, resolveImage } from '@/lib/utils'
import { useAuthStore } from '@/stores/auth'
import { useUiStore } from '@/stores/ui'
import EditProfileDialog from '@/components/biz/EditProfileDialog.vue'
import MasonryWaterfall from '@/components/biz/MasonryWaterfall.vue'
import UpdatePasswordDialog from '@/components/biz/UpdatePasswordDialog.vue'
import UiAvatar from '@/components/ui/UiAvatar.vue'
import UiBadge from '@/components/ui/UiBadge.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiCard from '@/components/ui/UiCard.vue'
import UiEmptyState from '@/components/ui/UiEmptyState.vue'
import UiTabs from '@/components/ui/UiTabs.vue'

const route = useRoute()
const router = useRouter()
const queryClient = useQueryClient()
const authStore = useAuthStore()
const uiStore = useUiStore()
const { openNote } = useNoteModal()

const routeUserId = computed(() => (route.params.id ? String(route.params.id) : null))
const isSelfProfile = computed(
  () => !routeUserId.value || (authStore.user?.id && routeUserId.value === authStore.user.id)
)
const targetUserId = computed(() =>
  isSelfProfile.value ? authStore.user?.id || '' : routeUserId.value || ''
)

const isFollowing = ref(false)
const activeTab = ref<'blogs' | 'favorites' | 'fans' | 'followees'>('blogs')
const favSubTab = ref<'shop' | 'blog'>('shop')
const editDialogOpen = ref(false)
const passwordDialogOpen = ref(false)

watch(targetUserId, () => {
  activeTab.value = 'blogs'
})

const profileTabs = computed(() => {
  const base = [{ value: 'blogs', label: isSelfProfile.value ? '我的手记' : 'TA 的手记' }]
  if (isSelfProfile.value) {
    base.push({ value: 'favorites', label: '心愿收藏夹' })
  }
  base.push(
    { value: 'fans', label: `粉丝 (${profileInfo.value?.fans ?? 0})` },
    { value: 'followees', label: `关注 (${profileInfo.value?.followee ?? 0})` }
  )
  return base
})

const { data: targetUser } = useQuery({
  queryKey: computed(() => ['profile-user', targetUserId.value]),
  queryFn: () => userApi.getUserById(targetUserId.value),
  enabled: computed(() => Boolean(targetUserId.value)),
})

const { data: profileInfo } = useQuery({
  queryKey: computed(() => ['profile-info', targetUserId.value, authStore.isAuthenticated]),
  queryFn: () => userApi.getUserInfo(targetUserId.value),
  enabled: computed(() => Boolean(targetUserId.value)),
})

const { data: dashboard, refetch: refetchDashboard } = useQuery({
  queryKey: computed(() => ['creator-dashboard', authStore.user?.id]),
  queryFn: () => userApi.getCreatorDashboard(),
  enabled: computed(() => Boolean(isSelfProfile.value && authStore.isAuthenticated)),
})

const { data: signStatus, refetch: refetchSign } = useQuery({
  queryKey: computed(() => ['sign-status', authStore.user?.id]),
  queryFn: () => userApi.getSignStatus(),
  enabled: computed(() => Boolean(isSelfProfile.value && authStore.isAuthenticated)),
})

const { data: userBlogs, isLoading: blogsLoading } = useQuery({
  queryKey: computed(() => ['profile-blogs', targetUserId.value, isSelfProfile.value]),
  queryFn: () =>
    isSelfProfile.value ? blogApi.getMyBlogs(1) : blogApi.getBlogsOfUser(targetUserId.value, 1),
  enabled: computed(() => Boolean(targetUserId.value)),
})

const { data: favoriteShopsPage, isLoading: favShopsLoading } = useQuery({
  queryKey: computed(() => ['my-favorite-shops', authStore.user?.id]),
  queryFn: () => favoriteApi.getMyFavoriteShops(1),
  enabled: computed(
    () =>
      Boolean(
        isSelfProfile.value &&
          authStore.isAuthenticated &&
          activeTab.value === 'favorites' &&
          favSubTab.value === 'shop'
      )
  ),
})

const { data: favoriteBlogsPage, isLoading: favBlogsLoading } = useQuery({
  queryKey: computed(() => ['my-favorite-blogs', authStore.user?.id]),
  queryFn: () => favoriteApi.getMyFavoriteBlogs(1),
  enabled: computed(
    () =>
      Boolean(
        isSelfProfile.value &&
          authStore.isAuthenticated &&
          activeTab.value === 'favorites' &&
          favSubTab.value === 'blog'
      )
  ),
})

const { data: fansPage, isLoading: fansLoading } = useQuery({
  queryKey: computed(() => ['profile-fans', targetUserId.value]),
  queryFn: () => userApi.getFans(targetUserId.value, 1),
  enabled: computed(() => Boolean(targetUserId.value && activeTab.value === 'fans')),
})

const { data: followeesPage, isLoading: followeesLoading } = useQuery({
  queryKey: computed(() => ['profile-followees', targetUserId.value]),
  queryFn: () => userApi.getFollowees(targetUserId.value, 1),
  enabled: computed(() => Boolean(targetUserId.value && activeTab.value === 'followees')),
})

const { data: commonFollows } = useQuery({
  queryKey: computed(() => ['common-follows', targetUserId.value, authStore.user?.id]),
  queryFn: () => userApi.getCommonFollows(targetUserId.value),
  enabled: computed(
    () => Boolean(!isSelfProfile.value && targetUserId.value && authStore.isAuthenticated)
  ),
})

watch(
  () => [targetUserId.value, isSelfProfile.value, authStore.isAuthenticated] as const,
  async ([uid, self, authed]) => {
    if (!uid || self || !authed) {
      isFollowing.value = false
      return
    }
    try {
      isFollowing.value = await userApi.isFollowing(uid)
    } catch {
      isFollowing.value = false
    }
  },
  { immediate: true }
)

const heatmapCells = computed(() => {
  const now = new Date()
  const year = signStatus.value?.year || now.getFullYear()
  const month = signStatus.value?.month || now.getMonth() + 1
  const daysInMonth = signStatus.value?.daysInMonth || new Date(year, month, 0).getDate()
  const signedSet = new Set(signStatus.value?.signedDays || [])
  const firstWeekday = new Date(year, month - 1, 1).getDay() // 0=Sun..6=Sat
  const todayNum =
    now.getFullYear() === year && now.getMonth() + 1 === month ? now.getDate() : -1

  const leadingBlanks = Array.from({ length: firstWeekday }, (_, i) => ({
    key: `blank-${i}`,
    day: 0,
    signed: false,
    isToday: false,
  }))
  const dayCells = Array.from({ length: daysInMonth }, (_, i) => {
    const day = i + 1
    return {
      key: `day-${day}`,
      day,
      signed: signedSet.has(day),
      isToday: day === todayNum,
    }
  })
  return {
    year,
    month,
    cells: [...leadingBlanks, ...dayCells],
  }
})

async function handleSignToday() {
  try {
    const res = await userApi.signToday()
    if (res?.firstSignToday && res.creditsEarned > 0) {
      toast.success(`今日打卡成功！获赠 +${res.creditsEarned} 漫游积分`)
    } else {
      toast.success('今日已完成打卡签到')
    }
    refetchSign()
    refetchDashboard()
    queryClient.invalidateQueries({ queryKey: ['profile-info'] })
  } catch (err: any) {
    toast.error(err?.message || '签到失败')
  }
}

async function handleFollowToggle() {
  if (!targetUserId.value) return
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => handleFollowToggle())
    return
  }
  const next = !isFollowing.value
  try {
    await userApi.toggleFollow(targetUserId.value, next)
    isFollowing.value = next
    toast.success(next ? '已关注该创作者' : '已取消关注')
    queryClient.invalidateQueries({ queryKey: ['profile-info'] })
    queryClient.invalidateQueries({ queryKey: ['profile-fans'] })
    queryClient.invalidateQueries({ queryKey: ['profile-followees'] })
    queryClient.invalidateQueries({ queryKey: ['creator-dashboard'] })
  } catch (err: any) {
    toast.error(err?.message || '操作失败')
  }
}

async function handleToggleLike(blog: Blog) {
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => handleToggleLike(blog))
    return
  }
  try {
    await blogApi.likeBlog(blog.id)
    queryClient.invalidateQueries({ queryKey: ['profile-blogs'] })
    queryClient.invalidateQueries({ queryKey: ['my-favorite-blogs'] })
    queryClient.invalidateQueries({ queryKey: ['creator-dashboard'] })
  } catch (err: any) {
    toast.error(err?.message || '点赞失败')
  }
}
</script>

<template>
  <div class="space-y-8">
    <!-- Guest Prompt on /me -->
    <UiEmptyState
      v-if="isSelfProfile && !authStore.isAuthenticated"
      title="登录查看你的城隅数字名片"
      description="登录后可查看创作者数据看板、每月签到热力图、心愿收藏夹与关注动态。"
    >
      <template #action>
        <UiButton variant="primary" @click="uiStore.openLoginDrawer()">立即登录</UiButton>
      </template>
    </UiEmptyState>

    <template v-else-if="targetUserId">
      <!-- Curator Profile Header Card -->
      <UiCard class="p-6 sm:p-8">
        <div class="flex flex-col justify-between gap-6 lg:flex-row lg:items-center">
          <div class="flex items-center gap-4 sm:gap-5">
            <UiAvatar
              :src="isSelfProfile ? authStore.user?.icon || targetUser?.icon : targetUser?.icon"
              :alt="targetUser?.nickName || authStore.user?.nickName || '用户'"
              size="xl"
            />
            <div>
              <div class="flex flex-wrap items-center gap-2">
                <h1 class="font-serif text-2xl font-bold text-ink">
                  {{
                    isSelfProfile
                      ? authStore.user?.nickName || targetUser?.nickName || '城隅漫游者'
                      : targetUser?.nickName || '城隅漫游者'
                  }}
                </h1>
                <UiBadge v-if="profileInfo?.city" variant="default">
                  <MapPin class="h-3 w-3 text-terracotta" />
                  {{ profileInfo.city }}
                </UiBadge>
              </div>
              <p class="mt-1.5 max-w-xl text-xs leading-relaxed text-stone sm:text-sm">
                {{ profileInfo?.introduce || '热爱探索城市角落的独立咖啡与风味小馆。' }}
              </p>

              <div class="mt-3 flex flex-wrap items-center gap-5 text-xs text-stone tabular-nums">
                <button
                  type="button"
                  class="cursor-pointer transition-colors hover:text-terracotta"
                  @click="activeTab = 'fans'"
                >
                  粉丝 <strong class="text-sm text-ink">{{ profileInfo?.fans ?? 0 }}</strong>
                </button>
                <button
                  type="button"
                  class="cursor-pointer transition-colors hover:text-terracotta"
                  @click="activeTab = 'followees'"
                >
                  关注 <strong class="text-sm text-ink">{{ profileInfo?.followee ?? 0 }}</strong>
                </button>
                <span v-if="isSelfProfile && (dashboard || (profileInfo && 'credits' in profileInfo))">
                  漫游积分
                  <strong class="inline-flex items-center gap-0.5 text-sm text-amber">
                    <Sparkles class="h-3 w-3" />
                    {{ dashboard?.credits ?? (profileInfo as any)?.credits ?? 0 }}
                  </strong>
                </span>
                <span v-if="isSelfProfile && signStatus">
                  本月连签
                  <strong class="text-sm text-moss">{{ signStatus.consecutiveDays }} 天</strong>
                </span>
              </div>
            </div>
          </div>

          <div class="flex flex-wrap items-center gap-2">
            <template v-if="isSelfProfile">
              <UiButton variant="primary" size="sm" @click="router.push('/publish')">
                <PenLine class="h-3.5 w-3.5" />
                <span>发布手记</span>
              </UiButton>

              <UiButton variant="ink" size="sm" @click="router.push('/me/orders')">
                <Ticket class="h-3.5 w-3.5 text-amber" />
                <span>我的券包</span>
              </UiButton>

              <UiButton variant="outline" size="sm" @click="editDialogOpen = true">
                <Settings2 class="h-3.5 w-3.5" />
                <span>编辑资料</span>
              </UiButton>

              <UiButton variant="outline" size="sm" @click="passwordDialogOpen = true">
                <KeyRound class="h-3.5 w-3.5" />
                <span>设置密码</span>
              </UiButton>

              <UiButton
                variant="ghost"
                size="sm"
                @click="
                  async () => {
                    await authStore.logout()
                    toast.success('已退出登录')
                  }
                "
              >
                <LogOut class="h-3.5 w-3.5" />
                <span>退出</span>
              </UiButton>
            </template>

            <UiButton
              v-else
              :variant="isFollowing ? 'outline' : 'primary'"
              size="md"
              @click="handleFollowToggle"
            >
              {{ isFollowing ? '已关注' : '+ 关注 TA' }}
            </UiButton>
          </div>
        </div>

        <div
          v-if="!isSelfProfile && commonFollows && commonFollows.length > 0"
          class="mt-5 flex items-center gap-2 border-t border-subtle pt-4 text-xs text-stone"
        >
          <Users class="h-3.5 w-3.5 text-amber" />
          <span>
            你们共同关注了
            <strong class="text-ink">
              {{ commonFollows.map((u) => u.nickName).join('、') }}
            </strong>
          </span>
        </div>
      </UiCard>

      <!-- Self Creator Dashboard + Monthly Check-in Heatmap Calendar -->
      <section v-if="isSelfProfile" class="grid gap-5 lg:grid-cols-12">
        <!-- Creator Stats Dashboard -->
        <UiCard class="flex flex-col justify-between p-5 sm:p-6 lg:col-span-7">
          <div>
            <div class="flex items-center justify-between">
              <h2 class="font-serif text-lg font-bold text-ink">创作者数据看板</h2>
              <span class="font-mono text-[10px] tracking-wider text-stone uppercase">
                HYPERLOGLOG UV · REALTIME
              </span>
            </div>

            <div class="mt-4 grid grid-cols-2 gap-3 sm:grid-cols-4">
              <div class="rounded-2xl bg-muted/55 p-3.5">
                <div class="flex items-center gap-1 text-[11px] text-stone">
                  <BookOpen class="h-3.5 w-3.5 text-ink" />
                  <span>发布手记</span>
                </div>
                <div class="mt-2 font-mono text-2xl font-bold text-ink tabular-nums">
                  {{ dashboard?.blogCount ?? userBlogs?.length ?? 0 }}
                </div>
              </div>

              <div class="rounded-2xl bg-muted/55 p-3.5">
                <div class="flex items-center gap-1 text-[11px] text-stone">
                  <Heart class="h-3.5 w-3.5 text-terracotta" />
                  <span>累计获赞</span>
                </div>
                <div class="mt-2 font-mono text-2xl font-bold text-terracotta tabular-nums">
                  {{ dashboard?.totalLikes ?? 0 }}
                </div>
              </div>

              <div class="rounded-2xl bg-muted/55 p-3.5">
                <div class="flex items-center gap-1 text-[11px] text-stone">
                  <Bookmark class="h-3.5 w-3.5 text-amber" />
                  <span>被收藏数</span>
                </div>
                <div class="mt-2 font-mono text-2xl font-bold text-amber tabular-nums">
                  {{ dashboard?.totalFavorites ?? 0 }}
                </div>
              </div>

              <div class="rounded-2xl bg-muted/55 p-3.5">
                <div class="flex items-center gap-1 text-[11px] text-stone">
                  <Eye class="h-3.5 w-3.5 text-moss" />
                  <span>总阅读 UV</span>
                </div>
                <div class="mt-2 font-mono text-2xl font-bold text-moss tabular-nums">
                  {{ dashboard?.totalViews ?? 0 }}
                </div>
              </div>
            </div>
          </div>

          <div
            class="mt-4 flex flex-wrap items-center justify-between gap-2 border-t border-subtle pt-3.5 text-xs text-stone"
          >
            <span>每日首次打卡获赠 <strong class="text-amber">+10 漫游积分</strong>，消费订单同样累计积分</span>
            <span class="font-mono text-ink tabular-nums">
              当前积分：{{ dashboard?.credits ?? 0 }}
            </span>
          </div>
        </UiCard>

        <!-- Monthly Sign-in Heatmap Calendar -->
        <UiCard class="p-5 sm:p-6 lg:col-span-5">
          <div class="flex items-center justify-between gap-2">
            <div>
              <h2 class="font-serif text-lg font-bold text-ink">
                {{ heatmapCells.year }}年{{ heatmapCells.month }}月签到热力图
              </h2>
              <p class="mt-0.5 text-[11px] text-stone tabular-nums">
                当月已打卡 {{ signStatus?.monthTotalDays ?? 0 }} 天 · 连续
                {{ signStatus?.consecutiveDays ?? 0 }} 天
              </p>
            </div>

            <UiButton
              :variant="signStatus?.signedToday ? 'moss' : 'primary'"
              size="sm"
              :disabled="signStatus?.signedToday"
              @click="handleSignToday"
            >
              <CalendarCheck2 class="h-3.5 w-3.5" />
              <span>{{ signStatus?.signedToday ? '今日已签' : '打卡 +10分' }}</span>
            </UiButton>
          </div>

          <div class="mt-3.5 grid grid-cols-7 gap-1.5 text-center text-[10px] font-medium text-stone">
            <span v-for="w in ['日', '一', '二', '三', '四', '五', '六']" :key="w">{{ w }}</span>
          </div>

          <div class="mt-1.5 grid grid-cols-7 gap-1.5">
            <div
              v-for="cell in heatmapCells.cells"
              :key="cell.key"
              class="flex h-7 items-center justify-center rounded-lg font-mono text-[11px] tabular-nums transition-colors"
              :class="
                cell.day === 0
                  ? 'bg-transparent'
                  : cell.signed
                    ? 'bg-moss text-white font-semibold shadow-2xs'
                    : cell.isToday
                      ? 'border border-terracotta bg-terracotta/10 text-terracotta font-semibold'
                      : 'bg-muted/60 text-stone'
              "
            >
              <span v-if="cell.day > 0">{{ cell.day }}</span>
            </div>
          </div>
        </UiCard>
      </section>

      <!-- Profile Content Tabs -->
      <section class="space-y-5">
        <div class="flex flex-wrap items-center justify-between gap-3">
          <UiTabs
            :model-value="activeTab"
            :options="profileTabs"
            @update:model-value="activeTab = $event as 'blogs' | 'favorites' | 'fans' | 'followees'"
          />

          <div v-if="activeTab === 'favorites' && isSelfProfile" class="flex items-center gap-1.5">
            <button
              type="button"
              class="inline-flex cursor-pointer items-center gap-1.5 rounded-full border px-3 py-1 text-xs font-medium transition-colors"
              :class="
                favSubTab === 'shop'
                  ? 'border-ink bg-ink text-paper'
                  : 'border-subtle bg-surface text-stone hover:text-ink'
              "
              @click="favSubTab = 'shop'"
            >
              <Store class="h-3.5 w-3.5" />
              <span>心愿好店 ({{ favoriteShopsPage?.total ?? 0 }})</span>
            </button>
            <button
              type="button"
              class="inline-flex cursor-pointer items-center gap-1.5 rounded-full border px-3 py-1 text-xs font-medium transition-colors"
              :class="
                favSubTab === 'blog'
                  ? 'border-ink bg-ink text-paper'
                  : 'border-subtle bg-surface text-stone hover:text-ink'
              "
              @click="favSubTab = 'blog'"
            >
              <BookOpen class="h-3.5 w-3.5" />
              <span>收藏手记 ({{ favoriteBlogsPage?.total ?? 0 }})</span>
            </button>
          </div>
        </div>

        <!-- Tab 1: Published Notes -->
        <template v-if="activeTab === 'blogs'">
          <UiEmptyState
            v-if="!blogsLoading && (!userBlogs || userBlogs.length === 0)"
            title="暂未发布探店手记"
            description="走过的好店与好味道，都值得被认真记录下来。"
          >
            <template v-if="isSelfProfile" #action>
              <UiButton variant="primary" size="sm" @click="router.push('/publish')">
                去写第一篇手记
              </UiButton>
            </template>
          </UiEmptyState>

          <MasonryWaterfall
            v-else
            :items="userBlogs || []"
            :loading="blogsLoading"
            :max-cols="4"
            @select="openNote($event.id)"
            @toggle-like="handleToggleLike"
          />
        </template>

        <!-- Tab 2: Wishlist Favorites (Self) -->
        <template v-else-if="activeTab === 'favorites' && isSelfProfile">
          <template v-if="favSubTab === 'shop'">
            <UiEmptyState
              v-if="!favShopsLoading && (!favoriteShopsPage?.data || favoriteShopsPage.data.length === 0)"
              title="心愿好店列表还是空的"
              description="逛附近探索或店铺主页时点击「收藏好店」，把想去的角落存起来吧。"
            />
            <div v-else class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
              <UiCard
                v-for="shop in favoriteShopsPage?.data || []"
                :key="shop.id"
                hoverable
                class="flex cursor-pointer gap-3.5 p-3.5"
                @click="router.push(`/shop/${shop.id}`)"
              >
                <img
                  :src="resolveImage(shop.cover || shop.images.split(',')[0])"
                  :alt="shop.name"
                  loading="lazy"
                  decoding="async"
                  class="h-20 w-24 shrink-0 rounded-xl object-cover"
                />
                <div class="flex min-w-0 flex-1 flex-col justify-between">
                  <div>
                    <div class="truncate font-serif text-sm font-bold text-ink">{{ shop.name }}</div>
                    <div class="mt-1 flex items-center gap-1 text-xs text-stone">
                      <MapPin class="h-3 w-3 text-terracotta" />
                      <span class="truncate">{{ shop.area || shop.address }}</span>
                    </div>
                  </div>
                  <div class="flex items-center justify-between text-xs">
                    <span class="inline-flex items-center gap-0.5 font-medium text-moss tabular-nums">
                      <Star class="h-3 w-3 fill-current" />
                      {{ formatShopScore(shop.score) }}
                    </span>
                    <span v-if="shop.avgPrice" class="font-mono text-ink tabular-nums">
                      ¥{{ shop.avgPrice }}/人
                    </span>
                  </div>
                </div>
              </UiCard>
            </div>
          </template>

          <template v-else>
            <UiEmptyState
              v-if="!favBlogsLoading && (!favoriteBlogsPage?.data || favoriteBlogsPage.data.length === 0)"
              title="暂未收藏探店手记"
              description="在笔记详情底部点击书签图标，收藏喜欢的光影灵感与攻略。"
            />
            <MasonryWaterfall
              v-else
              :items="favoriteBlogsPage?.data || []"
              :loading="favBlogsLoading"
              :max-cols="4"
              @select="openNote($event.id)"
              @toggle-like="handleToggleLike"
            />
          </template>
        </template>

        <!-- Tab 3: Fans List -->
        <template v-else-if="activeTab === 'fans'">
          <UiEmptyState
            v-if="!fansLoading && (!fansPage?.data || fansPage.data.length === 0)"
            title="暂无粉丝关注"
            description="持续分享优质探店手记，吸引同频的城市漫游者。"
          />
          <div v-else class="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
            <button
              v-for="u in fansPage?.data || []"
              :key="`fan-${u.id}`"
              type="button"
              class="group flex cursor-pointer items-center justify-between rounded-2xl border border-subtle bg-surface p-3.5 text-left transition-colors hover:border-terracotta/50 hover:bg-muted/40"
              @click="router.push(`/user/${u.id}`)"
            >
              <div class="flex min-w-0 items-center gap-3">
                <UiAvatar :src="u.icon" :alt="u.nickName" size="md" />
                <div class="min-w-0">
                  <div class="truncate text-sm font-semibold text-ink group-hover:text-terracotta">
                    {{ u.nickName }}
                  </div>
                  <div class="text-[11px] text-stone">点击查看 TA 的主页</div>
                </div>
              </div>
              <ArrowUpRight class="h-4 w-4 shrink-0 text-stone group-hover:text-terracotta" />
            </button>
          </div>
        </template>

        <!-- Tab 4: Followees List -->
        <template v-else-if="activeTab === 'followees'">
          <UiEmptyState
            v-if="!followeesLoading && (!followeesPage?.data || followeesPage.data.length === 0)"
            title="暂未关注任何创作者"
            description="在发现页关注你喜欢的探店达人，实时接收他们的新作推送。"
          />
          <div v-else class="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
            <button
              v-for="u in followeesPage?.data || []"
              :key="`followee-${u.id}`"
              type="button"
              class="group flex cursor-pointer items-center justify-between rounded-2xl border border-subtle bg-surface p-3.5 text-left transition-colors hover:border-terracotta/50 hover:bg-muted/40"
              @click="router.push(`/user/${u.id}`)"
            >
              <div class="flex min-w-0 items-center gap-3">
                <UiAvatar :src="u.icon" :alt="u.nickName" size="md" />
                <div class="min-w-0">
                  <div class="truncate text-sm font-semibold text-ink group-hover:text-terracotta">
                    {{ u.nickName }}
                  </div>
                  <div class="text-[11px] text-stone">点击查看 TA 的主页</div>
                </div>
              </div>
              <ArrowUpRight class="h-4 w-4 shrink-0 text-stone group-hover:text-terracotta" />
            </button>
          </div>
        </template>
      </section>

      <!-- Modals (Self Only) -->
      <EditProfileDialog
        v-if="isSelfProfile"
        v-model:open="editDialogOpen"
        :user="authStore.user || targetUser"
        :info="profileInfo"
      />
      <UpdatePasswordDialog
        v-if="isSelfProfile"
        v-model:open="passwordDialogOpen"
      />
    </template>
  </div>
</template>
