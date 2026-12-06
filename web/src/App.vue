<script setup lang="ts">
import { Toaster } from 'vue-sonner'
import MainLayout from '@/layouts/MainLayout.vue'
import { useUiStore } from '@/stores/ui'

const uiStore = useUiStore()
</script>

<template>
  <MainLayout>
    <RouterView />
  </MainLayout>
  <Toaster
    position="top-center"
    :theme="uiStore.isDark ? 'dark' : 'light'"
    rich-colors
  />
</template>
