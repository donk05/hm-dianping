<script setup lang="ts">
import { useRouter } from 'vue-router'
import { ArrowRight, Award, MapPin, Star } from 'lucide-vue-next'
import type { Shop } from '@/api/types'
import { formatShopScore, resolveImage } from '@/lib/utils'
import UiBadge from '@/components/ui/UiBadge.vue'

const props = defineProps<{
  shops: Shop[]
}>()

const router = useRouter()

function parseTags(tags?: string | null): string[] {
  if (!tags) return []
  return tags
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean)
    .slice(0, 3)
}
</script>

<template>
  <section v-if="props.shops.length > 0" class="space-y-4">
    <div class="flex items-end justify-between gap-4">
      <div>
        <div class="flex items-center gap-2">
          <Award class="h-5 w-5 text-amber" />
          <h2 class="font-serif text-xl font-bold text-ink sm:text-2xl">
            编辑精选好店 · CURATED SPACES
          </h2>
        </div>
        <p class="mt-0.5 text-xs text-stone">独立主理人打磨的城市角落，每一家都值得专程造访</p>
      </div>

      <RouterLink
        to="/nearby"
        class="inline-flex items-center gap-1 text-xs font-semibold text-ink hover:text-terracotta"
      >
        <span>探索全部街区</span>
        <ArrowRight class="h-3.5 w-3.5" />
      </RouterLink>
    </div>

    <!-- Asymmetric Magazine Bento Grid -->
    <div class="grid gap-4 md:grid-cols-3 lg:grid-cols-4">
      <article
        v-for="(shop, idx) in props.shops.slice(0, 5)"
        :key="shop.id"
        class="group relative cursor-pointer overflow-hidden rounded-3xl border border-subtle/80 bg-surface transition-all duration-300 hover:-translate-y-0.5 hover:shadow-xl"
        :class="idx === 0 ? 'md:col-span-2 md:row-span-2 flex flex-col' : 'flex flex-col'"
        @click="router.push(`/shop/${shop.id}`)"
      >
        <div
          class="relative w-full overflow-hidden bg-muted"
          :class="idx === 0 ? 'aspect-[16/10] md:flex-1 md:aspect-auto min-h-56' : 'aspect-[16/10]'"
        >
          <img
            :src="resolveImage(shop.cover || shop.images.split(',')[0])"
            :alt="shop.name"
            loading="lazy"
            class="h-full w-full object-cover transition-transform duration-500 group-hover:scale-105"
          />
          <div class="absolute inset-0 bg-gradient-to-t from-black/65 via-transparent to-transparent" />
          <div class="absolute top-3 left-3 flex items-center gap-1.5">
            <UiBadge v-if="shop.featured" variant="glass" class="text-[10px]">
              CORNER SELECT
            </UiBadge>
          </div>
          <div
            class="absolute right-3 bottom-3 inline-flex items-center gap-1 rounded-full bg-surface/95 px-2.5 py-0.5 text-xs font-bold text-moss shadow-xs tabular-nums"
          >
            <Star class="h-3 w-3 fill-current" />
            <span>{{ formatShopScore(shop.score) }}</span>
          </div>
        </div>

        <div class="flex flex-col justify-between p-4" :class="idx === 0 ? 'sm:p-6' : ''">
          <div>
            <div class="flex items-center justify-between gap-2 text-xs text-stone">
              <span class="inline-flex items-center gap-1 truncate">
                <MapPin class="h-3 w-3 text-terracotta" />
                {{ shop.area || shop.city || '杭州' }}
              </span>
              <span v-if="shop.avgPrice" class="font-mono tabular-nums">
                ¥{{ shop.avgPrice }}/人
              </span>
            </div>

            <h3
              class="mt-1.5 font-serif font-bold text-ink transition-colors group-hover:text-terracotta"
              :class="idx === 0 ? 'text-lg sm:text-2xl' : 'text-base truncate'"
            >
              {{ shop.name }}
            </h3>

            <p
              v-if="shop.intro"
              class="mt-1.5 text-xs leading-relaxed text-stone"
              :class="idx === 0 ? 'line-clamp-2 sm:text-sm' : 'line-clamp-1'"
            >
              {{ shop.intro }}
            </p>
          </div>

          <div v-if="parseTags(shop.tags).length > 0" class="mt-3 flex flex-wrap gap-1.5">
            <span
              v-for="tag in parseTags(shop.tags)"
              :key="tag"
              class="rounded-full bg-muted px-2.5 py-0.5 text-[11px] text-stone"
            >
              {{ tag }}
            </span>
          </div>
        </div>
      </article>
    </div>
  </section>
</template>
