<script setup lang="ts">
import { cn } from '@/lib/utils'

const props = defineProps<{
  class?: string
  hoverable?: boolean
}>()
</script>

<template>
  <div
    :class="
      cn(
        'rounded-2xl border border-subtle/80 bg-surface text-ink shadow-[0_2px_16px_-4px_rgba(28,27,25,0.05)]',
        props.hoverable &&
          'transition-all duration-300 hover:-translate-y-0.5 hover:shadow-[0_12px_28px_-8px_rgba(28,27,25,0.10)]',
        props.class
      )
    "
  >
    <slot />
  </div>
</template>
