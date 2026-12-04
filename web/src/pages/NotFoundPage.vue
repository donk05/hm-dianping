<script setup lang="ts">
import { useRouter } from 'vue-router'
import UiButton from '@/components/ui/UiButton.vue'
import UiEmptyState from '@/components/ui/UiEmptyState.vue'

const router = useRouter()
</script>

<template>
  <div class="py-12">
    <UiEmptyState
      title="404 · 迷失在城市街角"
      description="你访问的页面不存在或已被移动，不如回到首页继续探索好店与好故事。"
    >
      <template #action>
        <UiButton variant="primary" @click="router.push('/')">返回城隅首页</UiButton>
      </template>
    </UiEmptyState>
  </div>
</template>
