<script setup lang="ts">
import { computed } from 'vue'
import { cva, type VariantProps } from 'class-variance-authority'
import { cn } from '@/lib/utils'

const badgeVariants = cva(
  'inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-xs font-medium tracking-wide transition-colors',
  {
    variants: {
      variant: {
        default: 'bg-muted text-ink border border-subtle/70',
        terracotta: 'bg-terracotta/12 text-terracotta border border-terracotta/25',
        solidTerracotta: 'bg-terracotta text-white',
        moss: 'bg-moss/12 text-moss border border-moss/25',
        amber: 'bg-amber/15 text-amber border border-amber/30',
        glass: 'bg-black/55 text-white backdrop-blur-md border border-white/15',
      },
    },
    defaultVariants: {
      variant: 'default',
    },
  }
)

type BadgeVariants = VariantProps<typeof badgeVariants>

const props = withDefaults(
  defineProps<{
    variant?: BadgeVariants['variant']
    class?: string
  }>(),
  {
    variant: 'default',
    class: '',
  }
)

const classes = computed(() => cn(badgeVariants({ variant: props.variant }), props.class))
</script>

<template>
  <span :class="classes">
    <slot />
  </span>
</template>
