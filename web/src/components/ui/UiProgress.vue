<script setup lang="ts">
import { computed } from 'vue'
import { cn } from '@/lib/utils'

const props = withDefaults(
  defineProps<{
    value?: number
    tone?: 'terracotta' | 'moss' | 'amber'
    class?: string
  }>(),
  {
    value: 0,
    tone: 'terracotta',
    class: '',
  }
)

const safePercent = computed(() => Math.min(100, Math.max(0, Math.round(props.value))))
const barTone = computed(() => {
  if (props.tone === 'moss') return 'bg-moss'
  if (props.tone === 'amber') return 'bg-amber'
  return 'bg-terracotta'
})
</script>

<template>
  <div
    role="progressbar"
    :aria-valuenow="safePercent"
    aria-valuemin="0"
    aria-valuemax="100"
    :class="cn('relative h-2 w-full overflow-hidden rounded-full bg-muted', props.class)"
  >
    <div
      :class="cn('h-full rounded-full transition-all duration-500 ease-out', barTone)"
      :style="{ width: `${safePercent}%` }"
    />
  </div>
</template>
