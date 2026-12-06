<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { cn, resolveImage } from '@/lib/utils'

const props = withDefaults(
  defineProps<{
    src?: string | null
    alt?: string
    width?: number | null
    height?: number | null
    fallbackRatio?: number
    imgClass?: string
    class?: string
    eager?: boolean
  }>(),
  {
    src: null,
    alt: '',
    width: null,
    height: null,
    fallbackRatio: 0.8, // 默认 4:5 竖幅杂志比例
    imgClass: '',
    class: '',
    eager: false,
  }
)

const loaded = ref(false)
const errored = ref(false)

watch(
  () => props.src,
  () => {
    loaded.value = false
    errored.value = false
  }
)

const aspectRatioStyle = computed(() => {
  const w = props.width && props.width > 0 ? props.width : 0
  const h = props.height && props.height > 0 ? props.height : 0
  const ratio = w > 0 && h > 0 ? w / h : props.fallbackRatio
  // 限制极端比例，防止瀑布流异常拉长
  const clamped = Math.min(1.85, Math.max(0.62, ratio))
  return { aspectRatio: `${clamped}` }
})

const finalSrc = computed(() =>
  errored.value ? '/imgs/seed/photos/hero-coffee-bar.webp' : resolveImage(props.src)
)
</script>

<template>
  <div
    :style="aspectRatioStyle"
    :class="cn('relative w-full overflow-hidden bg-muted', props.class)"
  >
    <div
      v-if="!loaded"
      class="absolute inset-0 animate-pulse bg-gradient-to-br from-muted via-subtle/60 to-muted"
    />
    <img
      :src="finalSrc"
      :alt="props.alt"
      :loading="props.eager ? 'eager' : 'lazy'"
      decoding="async"
      :class="
        cn(
          'h-full w-full object-cover transition-all duration-500',
          loaded ? 'opacity-100 scale-100' : 'opacity-0 scale-[1.01]',
          props.imgClass
        )
      "
      @load="loaded = true"
      @error="
        () => {
          errored = true
          loaded = true
        }
      "
    />
    <slot />
  </div>
</template>
