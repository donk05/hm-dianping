<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import emblaCarouselVue from 'embla-carousel-vue'
import { ArrowLeft, ArrowRight, ArrowUpRight, Users } from 'lucide-vue-next'
import type { Banner } from '@/api/types'
import { resolveImage } from '@/lib/utils'
import UiBadge from '@/components/ui/UiBadge.vue'
import UiButton from '@/components/ui/UiButton.vue'

const props = defineProps<{
  banners: Banner[]
  todayUv?: number
}>()

const router = useRouter()
const [emblaRef, emblaApi] = emblaCarouselVue({ loop: true })
const selectedIndex = ref(0)

watch(
  emblaApi,
  (api) => {
    if (!api) return
    const onSelect = () => {
      selectedIndex.value = api.selectedScrollSnap()
    }
    api.on('select', onSelect)
    onSelect()
  },
  { immediate: true }
)

function scrollPrev() {
  emblaApi.value?.scrollPrev()
}

function scrollNext() {
  emblaApi.value?.scrollNext()
}

function handleBannerClick(banner: Banner) {
  if (banner.targetType === 'shop' && banner.targetId) {
    router.push(`/shop/${banner.targetId}`)
  } else if (banner.targetType === 'blog' && banner.targetId) {
    router.push(`/blog/${banner.targetId}`)
  } else if (banner.targetType === 'drops') {
    router.push('/drops')
  } else {
    router.push('/nearby')
  }
}
</script>

<template>
  <section class="relative overflow-hidden rounded-3xl border border-subtle/80 bg-ink">
    <div ref="emblaRef" class="overflow-hidden">
      <div class="flex">
        <div
          v-for="(banner, idx) in props.banners"
          :key="banner.id"
          class="relative min-w-0 flex-[0_0_100%]"
        >
          <div class="relative aspect-[16/10] w-full sm:aspect-[21/9] lg:aspect-[24/9]">
            <img
              :src="resolveImage(banner.image)"
              :alt="banner.title"
              :loading="idx === 0 ? 'eager' : 'lazy'"
              class="h-full w-full object-cover"
            />
            <div
              class="absolute inset-0 bg-gradient-to-t from-black/80 via-black/35 to-black/10 sm:bg-gradient-to-r sm:from-black/80 sm:via-black/40 sm:to-transparent"
            />

            <div
              class="absolute inset-0 flex flex-col justify-end p-6 text-white sm:max-w-2xl sm:justify-center sm:p-10 lg:p-14"
            >
              <div class="flex flex-wrap items-center gap-2">
                <UiBadge variant="glass" class="font-mono text-[11px] tracking-widest uppercase">
                  {{ banner.tag || 'CORNER EDITORIAL' }}
                </UiBadge>
                <span
                  v-if="props.todayUv && props.todayUv > 0"
                  class="inline-flex items-center gap-1 rounded-full bg-white/12 px-2.5 py-0.5 text-[11px] text-white/85 backdrop-blur-md tabular-nums"
                >
                  <Users class="h-3 w-3 text-amber" />
                  今日在场 {{ props.todayUv }}
                </span>
              </div>

              <h1
                class="mt-3 font-serif text-2xl leading-tight font-bold tracking-wide text-white sm:text-4xl lg:text-[42px]"
              >
                {{ banner.title }}
              </h1>
              <p
                v-if="banner.subTitle"
                class="mt-2.5 line-clamp-2 max-w-xl text-xs leading-relaxed text-white/80 sm:text-sm"
              >
                {{ banner.subTitle }}
              </p>

              <div class="mt-5 flex items-center gap-3">
                <UiButton
                  variant="primary"
                  size="md"
                  @click="handleBannerClick(banner)"
                >
                  <span>阅读本期专题</span>
                  <ArrowUpRight class="h-4 w-4" />
                </UiButton>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- Carousel Controls -->
    <div
      v-if="props.banners.length > 1"
      class="absolute right-5 bottom-5 flex items-center gap-2"
    >
      <div class="mr-2 hidden items-center gap-1.5 sm:flex">
        <button
          v-for="(b, idx) in props.banners"
          :key="b.id"
          type="button"
          :aria-label="`切换至第 ${idx + 1} 张专题`"
          class="h-1.5 cursor-pointer rounded-full transition-all"
          :class="idx === selectedIndex ? 'w-6 bg-white' : 'w-1.5 bg-white/45 hover:bg-white/70'"
          @click="emblaApi?.scrollTo(idx)"
        />
      </div>
      <button
        type="button"
        aria-label="上一张专题"
        class="inline-flex h-8 w-8 cursor-pointer items-center justify-center rounded-full border border-white/20 bg-black/45 text-white backdrop-blur-md transition-colors hover:bg-black/70"
        @click="scrollPrev"
      >
        <ArrowLeft class="h-4 w-4" />
      </button>
      <button
        type="button"
        aria-label="下一张专题"
        class="inline-flex h-8 w-8 cursor-pointer items-center justify-center rounded-full border border-white/20 bg-black/45 text-white backdrop-blur-md transition-colors hover:bg-black/70"
        @click="scrollNext"
      >
        <ArrowRight class="h-4 w-4" />
      </button>
    </div>
  </section>
</template>
