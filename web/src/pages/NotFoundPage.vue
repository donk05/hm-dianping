<script setup lang="ts">
import { useRouter } from 'vue-router'
import { Compass, Flame, Home, MapPin } from 'lucide-vue-next'
import UiButton from '@/components/ui/UiButton.vue'
import UiEmptyState from '@/components/ui/UiEmptyState.vue'

const router = useRouter()
</script>

<template>
  <div class="mx-auto max-w-2xl py-14 sm:py-20">
    <div class="mb-6 text-center">
      <span
        class="inline-flex items-center rounded-full border border-subtle bg-surface px-3.5 py-1 font-mono text-xs tracking-[0.25em] text-stone"
      >
        ERROR · 404
      </span>
    </div>

    <UiEmptyState
      title="迷失在城市街角"
      description="你访问的页面可能已下架或地址有误。可以从下方快速返回「城隅 · CORNER」继续探索杭州好店、探店手记与今日限时好价。"
      class="bg-surface/85 shadow-xs"
    >
      <template #icon>
        <Compass class="h-6 w-6 text-terracotta" />
      </template>
      <template #action>
        <div class="flex flex-wrap items-center justify-center gap-2.5">
          <UiButton variant="primary" @click="router.push('/')">
            <Home class="h-4 w-4" />
            <span>返回首页</span>
          </UiButton>
          <UiButton variant="outline" @click="router.push('/discover')">
            <span>发现瀑布流</span>
          </UiButton>
          <UiButton variant="outline" @click="router.push('/nearby')">
            <MapPin class="h-4 w-4 text-terracotta" />
            <span>附近好店</span>
          </UiButton>
          <UiButton variant="outline" @click="router.push('/drops')">
            <Flame class="h-4 w-4 text-amber" />
            <span>限时好价</span>
          </UiButton>
        </div>
      </template>
    </UiEmptyState>
  </div>
</template>
