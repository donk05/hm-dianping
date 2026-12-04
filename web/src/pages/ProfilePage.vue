<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { CalendarCheck2, LogOut, MapPin, Sparkles, Ticket, Users } from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { useQuery, useQueryClient } from '@tanstack/vue-query'
import { userApi } from '@/api/modules/user'
import { blogApi } from '@/api/modules/blog'
import type { Blog } from '@/api/types'
import { useNoteModal } from '@/composables/useNoteModal'
import { useAuthStore } from '@/stores/auth'
import { useUiStore } from '@/stores/ui'
import MasonryWaterfall from '@/components/biz/MasonryWaterfall.vue'
import UiAvatar from '@/components/ui/UiAvatar.vue'
import UiBadge from '@/components/ui/UiBadge.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiCard from '@/components/ui/UiCard.vue'
import UiEmptyState from '@/components/ui/UiEmptyState.vue'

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

async function handleSignToday() {
  try {
    await userApi.signToday()
    toast.success('今日打卡成功！')
    refetchSign()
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
    toast.success(next ? '已关注' : '已取消关注')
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
      description="登录后可同步你的探店手记、每日签到记录与关注动态。"
    >
      <template #action>
        <UiButton variant="primary" @click="uiStore.openLoginDrawer()">立即登录</UiButton>
      </template>
    </UiEmptyState>

    <template v-else-if="targetUserId">
      <!-- Curator Profile Header Card -->
      <UiCard class="p-6 sm:p-8">
        <div class="flex flex-col justify-between gap-6 sm:flex-row sm:items-center">
          <div class="flex items-center gap-4 sm:gap-5">
            <UiAvatar
              :src="targetUser?.icon || authStore.user?.icon"
              :alt="targetUser?.nickName || authStore.user?.nickName || '用户'"
              size="xl"
            />
            <div>
              <div class="flex flex-wrap items-center gap-2">
                <h1 class="font-serif text-2xl font-bold text-ink">
                  {{ targetUser?.nickName || authStore.user?.nickName || '城隅漫游者' }}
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
                <span>
                  粉丝 <strong class="text-sm text-ink">{{ profileInfo?.fans ?? 0 }}</strong>
                </span>
                <span>
                  关注 <strong class="text-sm text-ink">{{ profileInfo?.followee ?? 0 }}</strong>
                </span>
                <span v-if="isSelfProfile && profileInfo && 'credits' in profileInfo">
                  漫游积分
                  <strong class="inline-flex items-center gap-0.5 text-sm text-amber">
                    <Sparkles class="h-3 w-3" />
                    {{ (profileInfo as any).credits ?? 0 }}
                  </strong>
                </span>
                <span v-if="isSelfProfile && signStatus">
                  本月连签
                  <strong class="text-sm text-moss">{{ signStatus.consecutiveDays }} 天</strong>
                </span>
              </div>
            </div>
          </div>

          <div class="flex flex-wrap items-center gap-2.5">
            <template v-if="isSelfProfile">
              <UiButton variant="ink" size="sm" @click="router.push('/me/orders')">
                <Ticket class="h-4 w-4 text-amber" />
                <span>我的订单与电子券包</span>
              </UiButton>

              <UiButton
                :variant="signStatus?.signedToday ? 'moss' : 'primary'"
                size="sm"
                :disabled="signStatus?.signedToday"
                @click="handleSignToday"
              >
                <CalendarCheck2 class="h-4 w-4" />
                <span>
                  {{
                    signStatus?.signedToday
                      ? `今日已打卡 (当月 ${signStatus.monthTotalDays} 天)`
                      : '每日打卡签到'
                  }}
                </span>
              </UiButton>

              <UiButton
                variant="outline"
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

      <!-- Published Notes -->
      <section class="space-y-4">
        <h2 class="font-serif text-xl font-bold text-ink">
          {{ isSelfProfile ? '我发布的探店手记' : 'TA 的探店手记' }}
        </h2>

        <UiEmptyState
          v-if="!blogsLoading && (!userBlogs || userBlogs.length === 0)"
          title="暂未发布探店手记"
          description="走过的好店与好味道，都值得被认真记录下来。"
        />

        <MasonryWaterfall
          v-else
          :items="userBlogs || []"
          :loading="blogsLoading"
          :max-cols="4"
          @select="openNote($event.id)"
          @toggle-like="handleToggleLike"
        />
      </section>
    </template>
  </div>
</template>
