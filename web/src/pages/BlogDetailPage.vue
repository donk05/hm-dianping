<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft } from 'lucide-vue-next'
import NoteDetailPanel from '@/components/biz/NoteDetailPanel.vue'

const route = useRoute()
const router = useRouter()
const blogId = computed(() => String(route.params.id || ''))
</script>

<template>
  <div class="mx-auto max-w-5xl space-y-5">
    <div class="flex items-center justify-between">
      <button
        type="button"
        class="inline-flex cursor-pointer items-center gap-1.5 text-xs font-medium text-stone transition-colors hover:text-ink"
        @click="router.push('/')"
      >
        <ArrowLeft class="h-4 w-4" />
        <span>返回城隅首页</span>
      </button>
    </div>

    <NoteDetailPanel v-if="blogId" :blog-id="blogId" standalone />
  </div>
</template>
