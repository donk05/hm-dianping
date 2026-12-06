<script setup lang="ts">
import { cn } from '@/lib/utils'

const props = withDefaults(
  defineProps<{
    modelValue?: string | number
    type?: string
    placeholder?: string
    disabled?: boolean
    maxlength?: number
    class?: string
  }>(),
  {
    modelValue: '',
    type: 'text',
    placeholder: '',
    disabled: false,
    maxlength: undefined,
    class: '',
  }
)

const emit = defineEmits<{
  'update:modelValue': [value: string]
}>()

function onInput(event: Event) {
  const target = event.target as HTMLInputElement
  emit('update:modelValue', target.value)
}
</script>

<template>
  <div class="relative flex items-center">
    <div v-if="$slots.prefix" class="pointer-events-none absolute left-3.5 text-stone">
      <slot name="prefix" />
    </div>
    <input
      :value="props.modelValue"
      :type="props.type"
      :placeholder="props.placeholder"
      :disabled="props.disabled"
      :maxlength="props.maxlength"
      :class="
        cn(
          'flex h-11 w-full rounded-xl border border-subtle bg-surface px-3.5 py-2 text-sm text-ink placeholder:text-stone/70 transition-colors focus-visible:border-terracotta focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-terracotta/20 disabled:cursor-not-allowed disabled:opacity-50',
          $slots.prefix && 'pl-10',
          $slots.suffix && 'pr-24',
          props.class
        )
      "
      @input="onInput"
    />
    <div v-if="$slots.suffix" class="absolute right-1.5 flex items-center">
      <slot name="suffix" />
    </div>
  </div>
</template>
