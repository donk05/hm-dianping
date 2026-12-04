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
    side?: 'right' | 'bottom'
    class?: string
  }>(),
  {
    title: '',
    description: '',
    side: 'right',
    class: '',
  }
)

const emit = defineEmits<{
  'update:open': [value: boolean]
}>()
</script>

<template>
  <DialogRoot :open="props.open" @update:open="emit('update:open', $event)">
    <DialogPortal>
      <DialogOverlay class="fixed inset-0 z-50 bg-black/50 backdrop-blur-[2px]" />
      <DialogContent
        :class="
          cn(
            'fixed z-50 flex flex-col border-subtle bg-surface p-6 text-ink shadow-2xl focus:outline-none',
            props.side === 'right'
              ? 'inset-y-0 right-0 h-full w-full max-w-md border-l sm:rounded-l-3xl'
              : 'inset-x-0 bottom-0 max-h-[90vh] rounded-t-3xl border-t',
            props.class
          )
        "
      >
        <div class="flex items-start justify-between gap-4">
          <div>
            <DialogTitle class="font-serif text-xl font-semibold text-ink">
              {{ props.title || '操作面板' }}
            </DialogTitle>
            <DialogDescription v-if="props.description" class="mt-1 text-sm text-stone">
              {{ props.description }}
            </DialogDescription>
            <DialogDescription v-else class="sr-only">侧边抽屉内容</DialogDescription>
          </div>
          <DialogClose
            aria-label="关闭抽屉"
            class="inline-flex h-8 w-8 cursor-pointer items-center justify-center rounded-full text-stone transition-colors hover:bg-muted hover:text-ink"
          >
            <X class="h-4 w-4" />
          </DialogClose>
        </div>

        <div class="mt-6 flex-1 overflow-y-auto">
          <slot />
        </div>
      </DialogContent>
    </DialogPortal>
  </DialogRoot>
</template>
