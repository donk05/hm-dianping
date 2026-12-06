import path from 'node:path'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import tailwindcss from '@tailwindcss/vite'

export default defineConfig({
  plugins: [vue(), tailwindcss()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, './src'),
    },
  },
  server: {
    host: '127.0.0.1',
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:8081',
        changeOrigin: true,
        rewrite: (p) => p.replace(/^\/api/, ''),
      },
      '/imgs': {
        target: 'http://127.0.0.1:8081',
        changeOrigin: true,
      },
    },
  },
  build: {
    outDir: path.resolve(__dirname, '../nginx-1.18.0-hmdp/html/app'),
    emptyOutDir: true,
    sourcemap: false,
    rollupOptions: {
      output: {
        manualChunks: {
          'vue-core': ['vue', 'vue-router', 'pinia'],
          'query-net': ['@tanstack/vue-query', 'axios', 'dayjs'],
          'ui-primitives': [
            'reka-ui',
            'vue-sonner',
            'embla-carousel-vue',
            'class-variance-authority',
            'clsx',
            'tailwind-merge',
          ],
          icons: ['lucide-vue-next'],
          motion: ['motion-v'],
          'utils-extra': ['@vueuse/core', '@tanstack/vue-virtual', 'qrcode'],
        },
      },
    },
  },
})
