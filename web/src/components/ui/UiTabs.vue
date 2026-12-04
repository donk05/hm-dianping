<script setup lang="ts">
import { TabsList, TabsRoot, TabsTrigger } from 'reka-ui'
import { cn } from '@/lib/utils'

export interface TabOption {
  value: string
  label: string
  badge?: string | number
}

const props = withDefaults(
  defineProps<{
    modelValue: string
    options: TabOption[]
    class?: string
  }>(),
  {
    class: '',
  }
)

const emit = defineEmits<{
  'update:modelValue': [value: string]
}>()
</script>

<template>
  <TabsRoot
    :model-value="props.modelValue"
    @update:model-value="emit('update:modelValue', String($event))"
  >
    <TabsList
      :class="
        cn(
          'inline-flex items-center gap-1 rounded-full border border-subtle/80 bg-muted/75 p-1',
          props.class
        )
      "
    >
      <TabsTrigger
        v-for="opt in props.options"
        :key="opt.value"
        :value="opt.value"
        class="inline-flex cursor-pointer items-center gap-1.5 rounded-full px-4 py-1.5 text-sm font-medium text-stone transition-all data-[state=active]:bg-surface data-[state=active]:text-ink data-[state=active]:shadow-xs hover:text-ink"
      >
        <span>{{ opt.label }}</span>
        <span
          v-if="opt.badge !== undefined"
          class="rounded-full bg-terracotta/15 px-1.5 py-0.2 text-[11px] font-semibold text-terracotta tabular-nums"
        >
          {{ opt.badge }}
        </span>
      </TabsTrigger>
    </TabsList>
    <slot />
  </TabsRoot>
</template>
