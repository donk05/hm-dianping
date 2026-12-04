<script setup lang="ts">
import {
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuPortal,
  DropdownMenuRoot,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from 'reka-ui'

export interface DropdownEntry {
  key: string
  label: string
  danger?: boolean
  dividerBefore?: boolean
}

const props = defineProps<{
  items: DropdownEntry[]
}>()

const emit = defineEmits<{
  select: [key: string]
}>()
</script>

<template>
  <DropdownMenuRoot>
    <DropdownMenuTrigger as-child>
      <slot name="trigger" />
    </DropdownMenuTrigger>
    <DropdownMenuPortal>
      <DropdownMenuContent
        align="end"
        :side-offset="8"
        class="z-50 min-w-44 rounded-2xl border border-subtle bg-surface p-1.5 text-ink shadow-xl"
      >
        <template v-for="item in props.items" :key="item.key">
          <DropdownMenuSeparator v-if="item.dividerBefore" class="my-1 h-px bg-subtle" />
          <DropdownMenuItem
            class="flex cursor-pointer items-center rounded-xl px-3 py-2 text-sm outline-none transition-colors select-none focus:bg-muted"
            :class="item.danger ? 'text-terracotta' : 'text-ink'"
            @select="emit('select', item.key)"
          >
            {{ item.label }}
          </DropdownMenuItem>
        </template>
      </DropdownMenuContent>
    </DropdownMenuPortal>
  </DropdownMenuRoot>
</template>
