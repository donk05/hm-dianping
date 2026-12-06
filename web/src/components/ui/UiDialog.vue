<script setup lang="ts">
import {
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogOverlay,
  DialogPortal,
  DialogRoot,
  DialogTitle,
} from 'reka-ui'
import { X } from 'lucide-vue-next'
import { cn } from '@/lib/utils'

const props = withDefaults(
  defineProps<{
    open: boolean
    title?: string
    description?: string
    contentClass?: string
    hideClose?: boolean
  }>(),
  {
    title: '',
    description: '',
    contentClass: '',
    hideClose: false,
  }
)

const emit = defineEmits<{
  'update:open': [value: boolean]
}>()
</script>

<template>
  <DialogRoot :open="props.open" @update:open="emit('update:open', $event)">
    <DialogPortal>
      <DialogOverlay
        class="fixed inset-0 z-50 bg-black/55 backdrop-blur-[3px] transition-opacity duration-200"
      />
      <DialogContent
        :class="
          cn(
            'fixed top-1/2 left-1/2 z-50 w-[calc(100vw-2rem)] max-w-lg -translate-x-1/2 -translate-y-1/2 rounded-3xl border border-subtle bg-surface p-6 text-ink shadow-2xl focus:outline-none',
            props.contentClass
          )
        "
      >
        <DialogTitle :class="cn('font-serif text-xl font-semibold', !props.title && 'sr-only')">
          {{ props.title || '详情弹窗' }}
        </DialogTitle>
        <DialogDescription
          :class="cn('mt-1 text-sm text-stone', !props.description && 'sr-only')"
        >
          {{ props.description || '弹窗内容详情' }}
        </DialogDescription>

        <slot />

        <DialogClose
          v-if="!props.hideClose"
          aria-label="关闭弹窗"
          class="absolute top-4 right-4 inline-flex h-9 w-9 cursor-pointer items-center justify-center rounded-full bg-surface/85 text-stone backdrop-blur-md transition-colors hover:bg-muted hover:text-ink"
        >
          <X class="h-4 w-4" />
        </DialogClose>
      </DialogContent>
    </DialogPortal>
  </DialogRoot>
</template>
