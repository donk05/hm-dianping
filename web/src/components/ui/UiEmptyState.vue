<script setup lang="ts">
import { Compass } from 'lucide-vue-next'
import { cn } from '@/lib/utils'

const props = withDefaults(
  defineProps<{
    title?: string
    description?: string
    class?: string
  }>(),
  {
    title: '暂无相关内容',
    description: '换个筛选条件，或去其它城市角落看看吧。',
    class: '',
  }
)
</script>

<template>
  <div
    :class="
      cn(
        'flex flex-col items-center justify-center rounded-3xl border border-dashed border-subtle bg-surface/60 px-6 py-16 text-center',
        props.class
      )
    "
  >
    <div class="flex h-12 w-12 items-center justify-center rounded-2xl bg-muted text-stone">
      <slot name="icon">
        <Compass class="h-6 w-6" />
      </slot>
    </div>
    <h3 class="mt-4 font-serif text-lg font-semibold text-ink">{{ props.title }}</h3>
    <p class="mt-1.5 max-w-sm text-sm leading-relaxed text-stone">{{ props.description }}</p>
    <div v-if="$slots.action" class="mt-5">
      <slot name="action" />
    </div>
  </div>
</template>
