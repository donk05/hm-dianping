<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { cn, resolveImage } from '@/lib/utils'

const props = withDefaults(
  defineProps<{
    src?: string | null
    alt?: string
    size?: 'xs' | 'sm' | 'md' | 'lg' | 'xl'
    class?: string
  }>(),
  {
    src: null,
    alt: '用户',
    size: 'md',
    class: '',
  }
)

const failed = ref(false)
watch(
  () => props.src,
  () => {
    failed.value = false
  }
)

const sizeClass = computed(() => {
  switch (props.size) {
    case 'xs':
      return 'h-6 w-6 text-[10px]'
    case 'sm':
      return 'h-8 w-8 text-xs'
    case 'lg':
      return 'h-12 w-12 text-base'
    case 'xl':
      return 'h-16 w-16 text-xl'
    default:
      return 'h-9 w-9 text-sm'
  }
})

const resolvedSrc = computed(() => (props.src ? resolveImage(props.src, '') : ''))
const initial = computed(() => (props.alt?.trim()?.[0] || '隅').toUpperCase())
</script>

<template>
  <span
    :class="
      cn(
        'relative inline-flex shrink-0 items-center justify-center overflow-hidden rounded-full border border-subtle/80 bg-muted font-serif font-semibold text-ink select-none',
        sizeClass,
        props.class
      )
    "
  >
    <img
      v-if="resolvedSrc && !failed"
      :src="resolvedSrc"
      :alt="props.alt"
      class="h-full w-full object-cover"
      loading="lazy"
      @error="failed = true"
    />
    <span v-else>{{ initial }}</span>
  </span>
</template>
