<script setup lang="ts">
import AppHeader from './AppHeader.vue'
import MobileTabBar from './MobileTabBar.vue'
import CommandSearchDialog from '@/components/biz/CommandSearchDialog.vue'
import LoginDrawer from '@/components/biz/LoginDrawer.vue'
import NoteDetailModal from '@/components/biz/NoteDetailModal.vue'
import NotificationDrawer from '@/components/biz/NotificationDrawer.vue'
</script>

<template>
  <div class="min-h-screen flex flex-col bg-paper text-ink transition-colors">
    <AppHeader />

    <main class="mx-auto w-full max-w-[1440px] flex-1 px-4 pt-6 pb-24 sm:px-6 lg:px-10 lg:pb-16">
      <slot />
    </main>

    <footer class="hidden border-t border-subtle/70 bg-surface/40 py-10 lg:block">
      <div
        class="mx-auto flex max-w-[1440px] items-center justify-between px-10 text-xs text-stone"
      >
        <div class="flex items-center gap-3">
          <span class="font-serif text-sm font-semibold text-ink">城隅 · CORNER</span>
          <span>发现城市角落里的好店、好价与好故事</span>
        </div>
        <div class="font-mono text-[11px]">
          HANGZHOU EDITION · POWERED BY SPRING BOOT &amp; REDIS &amp; ROCKETMQ
        </div>
      </div>
    </footer>

    <MobileTabBar />
    <CommandSearchDialog />
    <LoginDrawer />
    <NotificationDrawer />
    <NoteDetailModal />
  </div>
</template>
