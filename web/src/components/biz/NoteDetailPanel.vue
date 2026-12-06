<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  ArrowLeft,
  ArrowRight,
  Bookmark,
  ChevronDown,
  Eye,
  Heart,
  MapPin,
  MessageCircle,
  Send,
  Share2,
  Store,
  Trash2,
} from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { useQuery, useQueryClient } from '@tanstack/vue-query'
import { blogApi } from '@/api/modules/blog'
import { favoriteApi } from '@/api/modules/favorite'
import { userApi } from '@/api/modules/user'
import type { BlogComment } from '@/api/types'
import { formatPublishTime, splitImages } from '@/lib/utils'
import { useAuthStore } from '@/stores/auth'
import { useUiStore } from '@/stores/ui'
import UiAvatar from '@/components/ui/UiAvatar.vue'
import UiBadge from '@/components/ui/UiBadge.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiSkeleton from '@/components/ui/UiSkeleton.vue'

const props = withDefaults(
  defineProps<{
    blogId: string
    standalone?: boolean
  }>(),
  {
    standalone: false,
  }
)

const emit = defineEmits<{
  navigateAway: []
}>()

const router = useRouter()
const queryClient = useQueryClient()
const authStore = useAuthStore()
const uiStore = useUiStore()

const currentImgIdx = ref(0)
const isFollowingAuthor = ref(false)
const togglingFavorite = ref(false)
const commentDraft = ref('')
const replyTarget = ref<{ parentId: string; answerId: string; nickName: string } | null>(null)
const postingComment = ref(false)
const expandedReplies = ref<Record<string, BlogComment[]>>({})

watch(
  () => props.blogId,
  () => {
    currentImgIdx.value = 0
    replyTarget.value = null
    commentDraft.value = ''
    expandedReplies.value = {}
  }
)

const { data: blog, isLoading: blogLoading } = useQuery({
  queryKey: computed(() => ['blog-detail', props.blogId]),
  queryFn: () => blogApi.getBlogById(props.blogId),
  enabled: computed(() => Boolean(props.blogId)),
})

const { data: likers } = useQuery({
  queryKey: computed(() => ['blog-likes', props.blogId]),
  queryFn: () => blogApi.getBlogLikes(props.blogId),
  enabled: computed(() => Boolean(props.blogId)),
})

const { data: commentPage, isLoading: commentsLoading } = useQuery({
  queryKey: computed(() => ['blog-comments', props.blogId]),
  queryFn: () => blogApi.getCommentsOfBlog(props.blogId, 1),
  enabled: computed(() => Boolean(props.blogId)),
})

watch(
  () => [blog.value?.userId, authStore.isAuthenticated] as const,
  async ([authorId, authed]) => {
    if (!authorId || !authed || authorId === authStore.user?.id) {
      isFollowingAuthor.value = false
      return
    }
    try {
      isFollowingAuthor.value = await userApi.isFollowing(authorId)
    } catch {
      isFollowingAuthor.value = false
    }
  },
  { immediate: true }
)

const images = computed(() => splitImages(blog.value?.images))
const paragraphs = computed(() => {
  const raw = blog.value?.content || ''
  return raw
    .replace(/<br\s*\/?>/gi, '\n')
    .split(/\n+/)
    .map((line) => line.trim())
    .filter(Boolean)
})
const tags = computed(() =>
  (blog.value?.tags || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean)
)
const rootComments = computed(() => commentPage.value?.data || [])

function prevImg() {
  if (images.value.length <= 1) return
  currentImgIdx.value = (currentImgIdx.value - 1 + images.value.length) % images.value.length
}

function nextImg() {
  if (images.value.length <= 1) return
  currentImgIdx.value = (currentImgIdx.value + 1) % images.value.length
}

async function handleToggleFollow() {
  if (!blog.value?.userId) return
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => handleToggleFollow())
    return
  }
  const nextState = !isFollowingAuthor.value
  try {
    await userApi.toggleFollow(blog.value.userId, nextState)
    isFollowingAuthor.value = nextState
    toast.success(nextState ? '已关注该创作者' : '已取消关注')
  } catch (err: any) {
    toast.error(err?.message || '操作失败')
  }
}

async function handleToggleLike() {
  if (!blog.value) return
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => handleToggleLike())
    return
  }
  try {
    await blogApi.likeBlog(blog.value.id)
    queryClient.invalidateQueries({ queryKey: ['blog-detail', props.blogId] })
    queryClient.invalidateQueries({ queryKey: ['blog-likes', props.blogId] })
    queryClient.invalidateQueries({ queryKey: ['home-feed'] })
    queryClient.invalidateQueries({ queryKey: ['discover-hot'] })
  } catch (err: any) {
    toast.error(err?.message || '点赞操作失败')
  }
}

async function handleToggleFavorite() {
  if (!blog.value) return
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => handleToggleFavorite())
    return
  }
  if (togglingFavorite.value) return
  togglingFavorite.value = true
  try {
    const res = await favoriteApi.toggleFavorite(2, blog.value.id)
    toast.success(res.isFavorite ? '已收藏这篇探店手记' : '已取消收藏')
    queryClient.invalidateQueries({ queryKey: ['blog-detail', props.blogId] })
    queryClient.invalidateQueries({ queryKey: ['my-favorite-blogs'] })
    queryClient.invalidateQueries({ queryKey: ['creator-dashboard'] })
  } catch (err: any) {
    toast.error(err?.message || '收藏操作失败')
  } finally {
    togglingFavorite.value = false
  }
}

function canDeleteComment(c: BlogComment): boolean {
  const meId = authStore.user?.id
  if (!meId) return false
  return c.userId === meId || blog.value?.userId === meId
}

async function handleDeleteComment(c: BlogComment) {
  if (!authStore.isAuthenticated) return
  try {
    await blogApi.deleteComment(c.id)
    toast.success('评论已删除')
    expandedReplies.value = {}
    queryClient.invalidateQueries({ queryKey: ['blog-comments', props.blogId] })
    queryClient.invalidateQueries({ queryKey: ['blog-detail', props.blogId] })
  } catch (err: any) {
    toast.error(err?.message || '删除评论失败')
  }
}

async function handleToggleCommentLike(c: BlogComment) {
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer()
    return
  }
  try {
    await blogApi.likeComment(c.id)
    queryClient.invalidateQueries({ queryKey: ['blog-comments', props.blogId] })
  } catch (err: any) {
    toast.error(err?.message || '操作失败')
  }
}

async function loadMoreReplies(root: BlogComment) {
  try {
    const res = await blogApi.getRepliesOfComment(root.id, 1)
    expandedReplies.value[root.id] = res.data || []
  } catch {
    toast.error('加载更多回复失败')
  }
}

function displayedReplies(root: BlogComment): BlogComment[] {
  return expandedReplies.value[root.id] || root.replies || []
}

async function handleSubmitComment() {
  const text = commentDraft.value.trim()
  if (!text) return
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => handleSubmitComment())
    return
  }
  postingComment.value = true
  try {
    await blogApi.postComment({
      blogId: props.blogId,
      parentId: replyTarget.value?.parentId || '0',
      answerId: replyTarget.value?.answerId || '0',
      content: text,
    })
    commentDraft.value = ''
    replyTarget.value = null
    toast.success('评论已发布')
    queryClient.invalidateQueries({ queryKey: ['blog-comments', props.blogId] })
    queryClient.invalidateQueries({ queryKey: ['blog-detail', props.blogId] })
  } catch (err: any) {
    toast.error(err?.message || '评论发布失败')
  } finally {
    postingComment.value = false
  }
}

function goShop(shopId: string) {
  emit('navigateAway')
  router.push(`/shop/${shopId}`)
}

function goUser(userId: string) {
  emit('navigateAway')
  router.push(`/user/${userId}`)
}

async function handleShare() {
  const url = `${window.location.origin}/blog/${props.blogId}`
  try {
    await navigator.clipboard.writeText(url)
    toast.success('笔记分享链接已复制到剪贴板')
  } catch {
    toast.info(url)
  }
}
</script>

<template>
  <div
    class="flex flex-col overflow-hidden bg-surface lg:grid lg:grid-cols-12"
    :class="
      props.standalone
        ? 'min-h-[680px] rounded-3xl border border-subtle shadow-sm'
        : 'max-h-[90vh] lg:h-[84vh]'
    "
  >
    <!-- Left Column: Multi-Image Editorial Gallery (PC 7/12) -->
    <div
      class="relative flex items-center justify-center bg-[#151413] lg:col-span-7 lg:h-full"
    >
      <div v-if="blogLoading" class="aspect-[4/5] w-full animate-pulse bg-muted/20 lg:h-full" />
      <template v-else-if="blog">
        <div class="relative flex aspect-[4/5] w-full items-center justify-center sm:aspect-[4/3] lg:h-full lg:aspect-auto">
          <img
            :src="images[currentImgIdx]"
            :alt="blog.title"
            class="max-h-full max-w-full object-contain select-none"
          />

          <template v-if="images.length > 1">
            <button
              type="button"
              aria-label="上一张图片"
              class="absolute top-1/2 left-3 inline-flex h-9 w-9 -translate-y-1/2 cursor-pointer items-center justify-center rounded-full bg-black/50 text-white backdrop-blur-md transition-colors hover:bg-black/75"
              @click="prevImg"
            >
              <ArrowLeft class="h-4 w-4" />
            </button>
            <button
              type="button"
              aria-label="下一张图片"
              class="absolute top-1/2 right-3 inline-flex h-9 w-9 -translate-y-1/2 cursor-pointer items-center justify-center rounded-full bg-black/50 text-white backdrop-blur-md transition-colors hover:bg-black/75"
              @click="nextImg"
            >
              <ArrowRight class="h-4 w-4" />
            </button>

            <div
              class="absolute bottom-4 left-1/2 flex -translate-x-1/2 items-center gap-1.5 rounded-full bg-black/45 px-3 py-1 backdrop-blur-md"
            >
              <button
                v-for="(_, idx) in images"
                :key="idx"
                type="button"
                :aria-label="`第 ${idx + 1} 张图`"
                class="h-1.5 cursor-pointer rounded-full transition-all"
                :class="idx === currentImgIdx ? 'w-5 bg-white' : 'w-1.5 bg-white/45'"
                @click="currentImgIdx = idx"
              />
            </div>
          </template>
        </div>
      </template>
    </div>

    <!-- Right Column: Author, Prose, Shop Card & Two-Level Comments (PC 5/12) -->
    <div class="flex flex-col border-subtle lg:col-span-5 lg:h-full lg:overflow-hidden lg:border-l">
      <!-- Sticky Author Bar -->
      <div class="flex items-center justify-between gap-3 border-b border-subtle px-5 py-3.5 pr-14">
        <div v-if="blogLoading" class="flex items-center gap-2.5">
          <UiSkeleton class="h-9 w-9 rounded-full" />
          <UiSkeleton class="h-4 w-24" />
        </div>
        <button
          v-else-if="blog"
          type="button"
          class="flex min-w-0 cursor-pointer items-center gap-2.5 text-left"
          @click="goUser(blog.userId)"
        >
          <UiAvatar :src="blog.icon" :alt="blog.name || '创作者'" size="md" />
          <div class="min-w-0">
            <div class="truncate text-sm font-semibold text-ink hover:text-terracotta">
              {{ blog.name || '城隅漫游者' }}
            </div>
            <div class="text-[11px] text-stone">
              {{ formatPublishTime(blog.createTime) || '杭州漫游手记' }}
            </div>
          </div>
        </button>

        <UiButton
          v-if="blog && blog.userId !== authStore.user?.id"
          :variant="isFollowingAuthor ? 'outline' : 'primary'"
          size="sm"
          @click="handleToggleFollow"
        >
          {{ isFollowingAuthor ? '已关注' : '+ 关注' }}
        </UiButton>
      </div>

      <!-- Scrollable Editorial Content & Comment Tree -->
      <div class="flex-1 space-y-5 overflow-y-auto px-5 py-5">
        <div v-if="blogLoading" class="space-y-3">
          <UiSkeleton class="h-6 w-4/5" />
          <UiSkeleton class="h-4 w-full" />
          <UiSkeleton class="h-4 w-11/12" />
          <UiSkeleton class="h-4 w-2/3" />
        </div>

        <template v-else-if="blog">
          <div>
            <h1 class="font-serif text-lg leading-snug font-bold text-ink sm:text-xl">
              {{ blog.title }}
            </h1>

            <div class="mt-3.5 space-y-3 text-sm leading-relaxed text-ink/90">
              <p v-for="(para, pIdx) in paragraphs" :key="pIdx">
                {{ para }}
              </p>
            </div>

            <div v-if="tags.length > 0" class="mt-4 flex flex-wrap gap-1.5">
              <UiBadge v-for="t in tags" :key="t" variant="terracotta">
                # {{ t }}
              </UiBadge>
            </div>

            <div class="mt-3 flex items-center gap-3 text-[11px] text-stone tabular-nums">
              <span class="inline-flex items-center gap-1">
                <Eye class="h-3.5 w-3.5" />
                {{ blog.views ?? 0 }} 次浏览
              </span>
              <span v-if="(blog.favorites ?? 0) > 0">· {{ blog.favorites }} 人收藏</span>
            </div>
          </div>

          <!-- Related Shop Micro-Card -->
          <button
            v-if="blog.shopId"
            type="button"
            class="group flex w-full cursor-pointer items-center justify-between gap-3 rounded-2xl border border-subtle bg-muted/55 p-3.5 text-left transition-colors hover:border-terracotta/40 hover:bg-muted"
            @click="goShop(blog.shopId)"
          >
            <div class="flex min-w-0 items-center gap-3">
              <div
                class="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-surface text-terracotta shadow-xs"
              >
                <Store class="h-5 w-5" />
              </div>
              <div class="min-w-0">
                <div class="truncate text-sm font-semibold text-ink group-hover:text-terracotta">
                  {{ blog.shopName || '查看关联探店商户' }}
                </div>
                <div class="mt-0.5 flex items-center gap-1 text-xs text-stone">
                  <MapPin class="h-3 w-3" />
                  <span>{{ blog.shopArea || '点击进入店铺主页与好价礼遇' }}</span>
                </div>
              </div>
            </div>
            <ArrowRight class="h-4 w-4 shrink-0 text-stone group-hover:text-terracotta" />
          </button>

          <!-- Top-5 Likers Avatar Strip -->
          <div
            v-if="likers && likers.length > 0"
            class="flex items-center justify-between rounded-2xl bg-muted/35 px-3.5 py-2.5"
          >
            <div class="flex items-center -space-x-2">
              <UiAvatar
                v-for="u in likers"
                :key="u.id"
                :src="u.icon"
                :alt="u.nickName"
                size="xs"
                class="ring-2 ring-surface"
              />
            </div>
            <span class="text-xs text-stone tabular-nums">
              等 {{ blog.liked || likers.length }} 位漫游者觉得很赞
            </span>
          </div>

          <!-- Two-Level Comment Tree -->
          <div class="border-t border-subtle pt-4">
            <div class="flex items-center justify-between">
              <h2 class="text-xs font-semibold tracking-wider text-stone uppercase">
                共 {{ commentPage?.total ?? blog.comments ?? 0 }} 条探店交流
              </h2>
            </div>

            <div v-if="commentsLoading" class="mt-4 space-y-3">
              <UiSkeleton class="h-14 w-full" />
              <UiSkeleton class="h-14 w-full" />
            </div>

            <div v-else-if="rootComments.length === 0" class="py-8 text-center text-xs text-stone">
              还没有人留言，来写下第一条探店感受吧
            </div>

            <div v-else class="mt-4 space-y-4">
              <div v-for="root in rootComments" :key="root.id" class="space-y-2.5">
                <div class="flex items-start gap-2.5">
                  <UiAvatar :src="root.icon" :alt="root.nickName || '用户'" size="sm" />
                  <div class="min-w-0 flex-1">
                    <div class="flex items-center justify-between gap-2">
                      <span class="text-xs font-medium text-stone">
                        {{ root.nickName || '匿名漫游者' }}
                      </span>
                      <button
                        type="button"
                        class="inline-flex cursor-pointer items-center gap-1 text-xs"
                        :class="root.isLike ? 'text-terracotta' : 'text-stone hover:text-ink'"
                        @click="handleToggleCommentLike(root)"
                      >
                        <Heart class="h-3 w-3" :class="root.isLike ? 'fill-current' : ''" />
                        <span class="tabular-nums">{{ root.liked || 0 }}</span>
                      </button>
                    </div>
                    <p class="mt-1 text-sm leading-relaxed text-ink">{{ root.content }}</p>
                    <div class="mt-1 flex items-center gap-3 text-[11px] text-stone">
                      <span>{{ formatPublishTime(root.createTime) }}</span>
                      <button
                        type="button"
                        class="cursor-pointer font-medium hover:text-ink"
                        @click="
                          replyTarget = {
                            parentId: root.id,
                            answerId: root.id,
                            nickName: root.nickName || '漫游者',
                          }
                        "
                      >
                        回复
                      </button>
                      <button
                        v-if="canDeleteComment(root)"
                        type="button"
                        class="inline-flex cursor-pointer items-center gap-0.5 text-stone hover:text-terracotta"
                        @click="handleDeleteComment(root)"
                      >
                        <Trash2 class="h-3 w-3" />
                        <span>删除</span>
                      </button>
                    </div>

                    <!-- Child Replies -->
                    <div
                      v-if="displayedReplies(root).length > 0"
                      class="mt-2.5 space-y-2.5 rounded-xl bg-muted/55 p-3"
                    >
                      <div
                        v-for="sub in displayedReplies(root)"
                        :key="sub.id"
                        class="flex items-start gap-2"
                      >
                        <UiAvatar :src="sub.icon" :alt="sub.nickName || '用户'" size="xs" />
                        <div class="min-w-0 flex-1 text-xs">
                          <div class="flex items-center justify-between gap-2">
                            <div>
                              <span class="font-medium text-stone">{{ sub.nickName }}</span>
                              <span v-if="sub.replyToNickName" class="text-stone/80">
                                回复 @{{ sub.replyToNickName }}
                              </span>
                            </div>
                            <button
                              type="button"
                              class="inline-flex cursor-pointer items-center gap-0.5 text-[11px]"
                              :class="sub.isLike ? 'text-terracotta' : 'text-stone'"
                              @click="handleToggleCommentLike(sub)"
                            >
                              <Heart class="h-2.5 w-2.5" :class="sub.isLike ? 'fill-current' : ''" />
                              <span class="tabular-nums">{{ sub.liked || 0 }}</span>
                            </button>
                          </div>
                          <p class="mt-0.5 leading-relaxed text-ink">{{ sub.content }}</p>
                          <div class="mt-0.5 flex items-center gap-3">
                            <button
                              type="button"
                              class="cursor-pointer text-[11px] text-stone hover:text-ink"
                              @click="
                                replyTarget = {
                                  parentId: root.id,
                                  answerId: sub.id,
                                  nickName: sub.nickName || '漫游者',
                                }
                              "
                            >
                              回复
                            </button>
                            <button
                              v-if="canDeleteComment(sub)"
                              type="button"
                              class="inline-flex cursor-pointer items-center gap-0.5 text-[11px] text-stone hover:text-terracotta"
                              @click="handleDeleteComment(sub)"
                            >
                              <Trash2 class="h-2.5 w-2.5" />
                              <span>删除</span>
                            </button>
                          </div>
                        </div>
                      </div>

                      <button
                        v-if="
                          (root.replyCount ?? 0) > displayedReplies(root).length &&
                          !expandedReplies[root.id]
                        "
                        type="button"
                        class="inline-flex cursor-pointer items-center gap-1 text-xs font-medium text-terracotta hover:underline"
                        @click="loadMoreReplies(root)"
                      >
                        <span>展开全部 {{ root.replyCount }} 条回复</span>
                        <ChevronDown class="h-3.5 w-3.5" />
                      </button>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </template>
      </div>

      <!-- Sticky Bottom Interaction & Comment Composer -->
      <div class="border-t border-subtle bg-surface px-4 py-3">
        <div
          v-if="replyTarget"
          class="mb-2 flex items-center justify-between rounded-lg bg-muted px-2.5 py-1 text-xs text-stone"
        >
          <span>正在回复 @{{ replyTarget.nickName }}</span>
          <button
            type="button"
            class="cursor-pointer text-terracotta hover:underline"
            @click="replyTarget = null"
          >
            取消
          </button>
        </div>

        <div class="flex items-center gap-2">
          <form class="flex flex-1 items-center gap-2" @submit.prevent="handleSubmitComment">
            <input
              v-model="commentDraft"
              type="text"
              maxlength="255"
              :placeholder="
                replyTarget ? `回复 @${replyTarget.nickName}...` : '说点温暖的探店感受...'
              "
              class="h-9 flex-1 rounded-full border border-subtle bg-muted/65 px-3.5 text-xs text-ink placeholder:text-stone focus:border-terracotta focus:bg-surface focus:outline-none"
            />
            <button
              v-if="commentDraft.trim()"
              type="submit"
              :disabled="postingComment"
              aria-label="发送评论"
              class="inline-flex h-9 w-9 shrink-0 cursor-pointer items-center justify-center rounded-full bg-terracotta text-white transition-opacity hover:opacity-90"
            >
              <Send class="h-3.5 w-3.5" />
            </button>
          </form>

          <button
            type="button"
            class="inline-flex h-9 cursor-pointer items-center gap-1 rounded-full px-2 text-xs font-medium transition-colors hover:bg-muted"
            :class="blog?.isLike ? 'text-terracotta' : 'text-ink'"
            @click="handleToggleLike"
          >
            <Heart class="h-4 w-4" :class="blog?.isLike ? 'fill-current' : ''" />
            <span class="tabular-nums">{{ blog?.liked ?? 0 }}</span>
          </button>

          <button
            type="button"
            :disabled="togglingFavorite"
            aria-label="收藏笔记"
            class="inline-flex h-9 cursor-pointer items-center gap-1 rounded-full px-2 text-xs font-medium transition-colors hover:bg-muted"
            :class="blog?.isFavorite ? 'text-amber' : 'text-ink'"
            @click="handleToggleFavorite"
          >
            <Bookmark class="h-4 w-4" :class="blog?.isFavorite ? 'fill-current' : ''" />
            <span class="tabular-nums">{{ blog?.favorites ?? 0 }}</span>
          </button>

          <div class="inline-flex items-center gap-1 px-1 text-xs text-stone tabular-nums">
            <MessageCircle class="h-4 w-4" />
            <span>{{ commentPage?.total ?? blog?.comments ?? 0 }}</span>
          </div>

          <button
            type="button"
            aria-label="分享链接"
            class="inline-flex h-9 w-9 cursor-pointer items-center justify-center rounded-full text-ink transition-colors hover:bg-muted"
            @click="handleShare"
          >
            <Share2 class="h-4 w-4" />
          </button>
        </div>
      </div>
    </div>
  </div>
</template>
