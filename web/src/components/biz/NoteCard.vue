<script setup lang="ts">
import { computed } from 'vue'
import { Heart, MapPin } from 'lucide-vue-next'
import type { Blog } from '@/api/types'
import { splitImages } from '@/lib/utils'
import UiAspectImage from '@/components/ui/UiAspectImage.vue'
import UiAvatar from '@/components/ui/UiAvatar.vue'

const props = defineProps<{
  blog: Blog
}>()

const emit = defineEmits<{
  select: [blog: Blog]
  toggleLike: [blog: Blog]
}>()

const coverUrl = computed(() => splitImages(props.blog.images)[0])
const imageCount = computed(() =>
  (props.blog.images || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean).length
)
</script>

<template>
  <article
    class="group overflow-hidden rounded-2xl border border-subtle/75 bg-surface shadow-[0_2px_14px_-4px_rgba(28,27,25,0.05)] transition-all duration-300 hover:-translate-y-0.5 hover:shadow-[0_14px_30px_-10px_rgba(28,27,25,0.12)]"
  >
    <button
      type="button"
      class="block w-full cursor-pointer text-left focus:outline-none"
      @click="emit('select', props.blog)"
    >
      <UiAspectImage
        :src="coverUrl"
        :alt="props.blog.title"
        :width="props.blog.coverWidth"
        :height="props.blog.coverHeight"
        img-class="group-hover:scale-[1.03]"
      >
        <span
          v-if="imageCount > 1"
          class="absolute top-2.5 right-2.5 rounded-full bg-black/55 px-2 py-0.5 font-mono text-[10px] font-medium text-white backdrop-blur-md tabular-nums"
        >
          1/{{ imageCount }}
        </span>
        <span
          v-if="props.blog.shopName"
          class="absolute bottom-2.5 left-2.5 inline-flex max-w-[82%] items-center gap-1 truncate rounded-full bg-black/55 px-2.5 py-1 text-[11px] text-white backdrop-blur-md"
        >
          <MapPin class="h-3 w-3 shrink-0 text-amber" />
          <span class="truncate">{{ props.blog.shopName }}</span>
        </span>
      </UiAspectImage>

      <div class="px-3.5 pt-3 pb-2">
        <h3
          class="line-clamp-2 text-[14px] leading-snug font-semibold text-ink transition-colors group-hover:text-terracotta"
        >
          {{ props.blog.title }}
        </h3>
      </div>
    </button>

    <div class="flex items-center justify-between gap-2 px-3.5 pb-3.5">
      <RouterLink
        :to="`/user/${props.blog.userId}`"
        class="flex min-w-0 items-center gap-2 text-xs text-stone transition-colors hover:text-ink"
      >
        <UiAvatar :src="props.blog.icon" :alt="props.blog.name || '漫游者'" size="xs" />
        <span class="truncate">{{ props.blog.name || '城隅漫游者' }}</span>
      </RouterLink>

      <button
        type="button"
        :aria-label="props.blog.isLike ? '取消点赞' : '点赞笔记'"
        class="inline-flex shrink-0 cursor-pointer items-center gap-1 rounded-full px-2 py-1 text-xs transition-colors hover:bg-muted"
        :class="props.blog.isLike ? 'text-terracotta font-semibold' : 'text-stone'"
        @click.stop="emit('toggleLike', props.blog)"
      >
        <Heart class="h-3.5 w-3.5" :class="props.blog.isLike ? 'fill-current' : ''" />
        <span class="tabular-nums">{{ props.blog.liked || 0 }}</span>
      </button>
    </div>
  </article>
</template>
