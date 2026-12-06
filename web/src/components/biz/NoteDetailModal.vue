<script setup lang="ts">
import { computed } from 'vue'
import { useNoteModal } from '@/composables/useNoteModal'
import UiDialog from '@/components/ui/UiDialog.vue'
import NoteDetailPanel from './NoteDetailPanel.vue'

const { activeBlogId, closeNote } = useNoteModal()

const isOpen = computed({
  get: () => Boolean(activeBlogId.value),
  set: (val: boolean) => {
    if (!val) closeNote(false)
  },
})
</script>

<template>
  <UiDialog
    v-model:open="isOpen"
    title="探店手记详情"
    description="左图右文杂志阅读模式"
    content-class="max-w-5xl p-0 overflow-hidden"
  >
    <NoteDetailPanel
      v-if="activeBlogId"
      :blog-id="activeBlogId"
      @navigate-away="closeNote(true)"
    />
  </UiDialog>
</template>
