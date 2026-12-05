<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  ArrowLeft,
  ArrowRight,
  Check,
  ImagePlus,
  Loader2,
  MapPin,
  PenLine,
  Search,
  Sparkles,
  Store,
  Tag,
  Trash2,
  X,
} from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { useDebounceFn } from '@vueuse/core'
import { useQueryClient } from '@tanstack/vue-query'
import { blogApi } from '@/api/modules/blog'
import { shopApi } from '@/api/modules/shop'
import type { Shop } from '@/api/types'
import { resolveImage } from '@/lib/utils'
import { useAuthStore } from '@/stores/auth'
import { useUiStore } from '@/stores/ui'
import UiBadge from '@/components/ui/UiBadge.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiCard from '@/components/ui/UiCard.vue'
import UiEmptyState from '@/components/ui/UiEmptyState.vue'
import UiInput from '@/components/ui/UiInput.vue'

interface UploadedImageItem {
  path: string
  width: number
  height: number
}

const route = useRoute()
const router = useRouter()
const queryClient = useQueryClient()
const authStore = useAuthStore()
const uiStore = useUiStore()

const fileInputRef = ref<HTMLInputElement | null>(null)
const images = ref<UploadedImageItem[]>([])
const uploading = ref(false)
const submitting = ref(false)
const dragIndex = ref<number | null>(null)

const title = ref('')
const content = ref('')
const selectedShop = ref<Shop | null>(null)
const shopQuery = ref('')
const shopCandidates = ref<Shop[]>([])
const searchingShops = ref(false)
const shopPickerOpen = ref(false)

const selectedTags = ref<string[]>([])
const customTagInput = ref('')

const curatedTags = ['手冲咖啡', '周末探店', '独立书店', '城市漫游', 'Bistro', '出片角落', '甜品烘焙', '杭州好店']

const coverMeta = computed(() => (images.value.length > 0 ? images.value[0] : null))

/**
 * F6 零 CLS 客户端真实宽高探测（完整兼容 WebP / PNG / JPG / GIF）
 */
function measureImageFile(file: File): Promise<{ width: number; height: number }> {
  return new Promise((resolve) => {
    const objectUrl = URL.createObjectURL(file)
    const img = new Image()
    img.onload = () => {
      const width = img.naturalWidth || 1200
      const height = img.naturalHeight || 1600
      URL.revokeObjectURL(objectUrl)
      resolve({ width, height })
    }
    img.onerror = () => {
      URL.revokeObjectURL(objectUrl)
      resolve({ width: 1200, height: 1600 })
    }
    img.src = objectUrl
  })
}

async function handleFilesSelected(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files || [])
  input.value = ''
  if (files.length === 0) return

  const remaining = 9 - images.value.length
  if (remaining <= 0) {
    toast.error('最多可上传 9 张探店实拍图')
    return
  }
  const batch = files.slice(0, remaining)
  uploading.value = true
  try {
    for (const file of batch) {
      const dims = await measureImageFile(file)
      const uploadedPath = await blogApi.uploadBlogImage(file)
      images.value.push({
        path: uploadedPath,
        width: dims.width,
        height: dims.height,
      })
    }
    toast.success(`已上传 ${batch.length} 张图片，首图尺寸已自动记录`)
  } catch (err: any) {
    toast.error(err?.message || '图片上传失败，请检查格式与大小')
  } finally {
    uploading.value = false
  }
}

async function removeImage(index: number) {
  const item = images.value[index]
  if (!item) return
  images.value.splice(index, 1)
  try {
    await blogApi.deleteBlogImage(item.path)
  } catch {
    // 非阻塞清理
  }
}

function moveImage(index: number, delta: number) {
  const target = index + delta
  if (target < 0 || target >= images.value.length) return
  const next = [...images.value]
  const [moved] = next.splice(index, 1)
  next.splice(target, 0, moved)
  images.value = next
}

function onDragStart(index: number) {
  dragIndex.value = index
}

function onDropOn(targetIndex: number) {
  if (dragIndex.value === null || dragIndex.value === targetIndex) return
  const next = [...images.value]
  const [moved] = next.splice(dragIndex.value, 1)
  next.splice(targetIndex, 0, moved)
  images.value = next
  dragIndex.value = null
}

const runShopSearch = useDebounceFn(async (kw: string) => {
  searchingShops.value = true
  try {
    shopCandidates.value = (await shopApi.searchShopsByName(kw.trim(), 1)) || []
  } catch {
    shopCandidates.value = []
  } finally {
    searchingShops.value = false
  }
}, 220)

watch(shopQuery, (val) => {
  if (shopPickerOpen.value) {
    runShopSearch(val)
  }
})

function openShopPicker() {
  shopPickerOpen.value = true
  runShopSearch(shopQuery.value)
}

function chooseShop(shop: Shop) {
  selectedShop.value = shop
  shopPickerOpen.value = false
}

function toggleTag(tag: string) {
  const idx = selectedTags.value.indexOf(tag)
  if (idx >= 0) {
    selectedTags.value.splice(idx, 1)
    return
  }
  if (selectedTags.value.length >= 6) {
    toast.info('最多选择 6 个话题标签')
    return
  }
  selectedTags.value.push(tag)
}

function addCustomTag() {
  const cleaned = customTagInput.value.trim().replace(/^#+/, '')
  if (!cleaned) return
  if (cleaned.length > 16) {
    toast.error('单个标签不超过 16 字')
    return
  }
  if (!selectedTags.value.includes(cleaned)) {
    if (selectedTags.value.length >= 6) {
      toast.info('最多选择 6 个话题标签')
      return
    }
    selectedTags.value.push(cleaned)
  }
  customTagInput.value = ''
}

onMounted(async () => {
  const prefillShopId = route.query.shopId ? String(route.query.shopId) : ''
  if (prefillShopId) {
    try {
      const shop = await shopApi.getShopById(prefillShopId)
      if (shop) selectedShop.value = shop
    } catch {
      // ignore
    }
  }
})

async function handlePublish() {
  if (!authStore.isAuthenticated) {
    uiStore.openLoginDrawer(() => handlePublish())
    return
  }
  if (images.value.length === 0) {
    toast.error('请至少上传一张探店实拍图片')
    return
  }
  if (!selectedShop.value) {
    toast.error('请搜索并关联一家探访商户')
    return
  }
  if (!title.value.trim()) {
    toast.error('请填写一个吸引人的笔记标题')
    return
  }
  if (!content.value.trim()) {
    toast.error('请写下你的真实探店体验')
    return
  }

  submitting.value = true
  try {
    const cover = images.value[0]
    const createdId = await blogApi.saveBlog({
      shopId: selectedShop.value.id,
      title: title.value.trim(),
      content: content.value.trim(),
      images: images.value.map((i) => i.path).join(','),
      coverWidth: cover.width,
      coverHeight: cover.height,
      tags: selectedTags.value.join(','),
    })
    toast.success('探店手记已发布！已实时同步至热榜与粉丝关注动态')
    queryClient.invalidateQueries({ queryKey: ['home-feed'] })
    queryClient.invalidateQueries({ queryKey: ['discover-hot'] })
    queryClient.invalidateQueries({ queryKey: ['discover-follow'] })
    queryClient.invalidateQueries({ queryKey: ['profile-blogs'] })
    queryClient.invalidateQueries({ queryKey: ['creator-dashboard'] })
    queryClient.invalidateQueries({ queryKey: ['shop-blogs', selectedShop.value.id] })
    router.push(createdId ? `/blog/${createdId}` : '/discover')
  } catch (err: any) {
    toast.error(err?.message || '发布失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="mx-auto max-w-4xl space-y-6">
    <!-- Top Header -->
    <div class="flex flex-wrap items-end justify-between gap-4">
      <div>
        <div class="inline-flex items-center gap-1.5 text-xs font-medium text-terracotta">
          <PenLine class="h-3.5 w-3.5" />
          <span>CREATOR STUDIO · ZERO-CLS EDITORIAL COMPOSER</span>
        </div>
        <h1 class="mt-1 font-serif text-2xl font-bold text-ink sm:text-3xl">发布探店手记</h1>
        <p class="mt-1 text-xs text-stone sm:text-sm">
          上传多图可拖拽排序，首图自动探测真实宽高比（兼容 WebP），发布后直推粉丝 Feed 与全站热榜
        </p>
      </div>
      <UiButton variant="ghost" size="sm" @click="router.back()">返回</UiButton>
    </div>

    <UiEmptyState
      v-if="!authStore.isAuthenticated"
      title="登录后开启城隅创作工作台"
      description="记录城市角落的咖啡香气、光影与风味，让更多漫游者看见。"
    >
      <template #action>
        <UiButton variant="primary" @click="uiStore.openLoginDrawer()">立即登录</UiButton>
      </template>
    </UiEmptyState>

    <div v-else class="grid gap-6 lg:grid-cols-12">
      <!-- Left: Multi-Image Uploader & Drag Sorter -->
      <UiCard class="space-y-4 p-5 sm:p-6 lg:col-span-5">
        <div class="flex items-center justify-between">
          <h2 class="text-sm font-semibold text-ink">实拍图集（{{ images.length }}/9）</h2>
          <UiBadge v-if="coverMeta" variant="moss" class="font-mono text-[10px]">
            封面 {{ coverMeta.width }}×{{ coverMeta.height }}
          </UiBadge>
        </div>

        <input
          ref="fileInputRef"
          type="file"
          accept="image/jpeg,image/png,image/webp,image/gif"
          multiple
          class="hidden"
          @change="handleFilesSelected"
        />

        <div class="grid grid-cols-3 gap-2.5">
          <div
            v-for="(item, idx) in images"
            :key="item.path"
            draggable="true"
            class="group relative aspect-[3/4] overflow-hidden rounded-2xl border border-subtle bg-muted cursor-grab active:cursor-grabbing"
            @dragstart="onDragStart(idx)"
            @dragover.prevent
            @drop="onDropOn(idx)"
          >
            <img
              :src="resolveImage(item.path)"
              :alt="`上传图片 ${idx + 1}`"
              class="h-full w-full object-cover"
            />
            <span
              v-if="idx === 0"
              class="absolute top-1.5 left-1.5 rounded-full bg-terracotta px-2 py-0.5 text-[10px] font-semibold text-white shadow-xs"
            >
              封面
            </span>

            <button
              type="button"
              aria-label="删除图片"
              class="absolute top-1.5 right-1.5 inline-flex h-6 w-6 cursor-pointer items-center justify-center rounded-full bg-black/60 text-white opacity-90 transition-opacity hover:bg-terracotta"
              @click="removeImage(idx)"
            >
              <Trash2 class="h-3 w-3" />
            </button>

            <div
              v-if="images.length > 1"
              class="absolute inset-x-1.5 bottom-1.5 flex items-center justify-between gap-1 opacity-0 transition-opacity group-hover:opacity-100"
            >
              <button
                v-if="idx > 0"
                type="button"
                aria-label="前移图片"
                class="inline-flex h-6 w-6 cursor-pointer items-center justify-center rounded-full bg-black/65 text-white hover:bg-ink"
                @click="moveImage(idx, -1)"
              >
                <ArrowLeft class="h-3 w-3" />
              </button>
              <span v-else />
              <button
                v-if="idx < images.length - 1"
                type="button"
                aria-label="后移图片"
                class="inline-flex h-6 w-6 cursor-pointer items-center justify-center rounded-full bg-black/65 text-white hover:bg-ink"
                @click="moveImage(idx, 1)"
              >
                <ArrowRight class="h-3 w-3" />
              </button>
            </div>
          </div>

          <button
            v-if="images.length < 9"
            type="button"
            :disabled="uploading"
            class="flex aspect-[3/4] cursor-pointer flex-col items-center justify-center gap-1.5 rounded-2xl border-2 border-dashed border-subtle bg-muted/40 text-stone transition-colors hover:border-terracotta/50 hover:text-terracotta"
            @click="fileInputRef?.click()"
          >
            <Loader2 v-if="uploading" class="h-5 w-5 animate-spin text-terracotta" />
            <ImagePlus v-else class="h-6 w-6" />
            <span class="text-[11px] font-medium">
              {{ uploading ? '上传中...' : '添加图片' }}
            </span>
          </button>
        </div>

        <p class="text-[11px] leading-relaxed text-stone">
          提示：支持 JPG / PNG / WebP / GIF，拖拽或点击左右箭头可调整顺序，第一张将作为瀑布流封面并自动锁定比例防止跳动。
        </p>
      </UiCard>

      <!-- Right: Shop Binding, Title, Prose, Tags & Publish CTA -->
      <UiCard class="space-y-5 p-5 sm:p-6 lg:col-span-7">
        <!-- Shop Binding -->
        <div class="space-y-2">
          <label class="flex items-center gap-1.5 text-xs font-semibold text-ink">
            <Store class="h-3.5 w-3.5 text-terracotta" />
            <span>关联探店商户（必选）</span>
          </label>

          <div
            v-if="selectedShop"
            class="flex items-center justify-between gap-3 rounded-2xl border border-terracotta/40 bg-terracotta/8 px-3.5 py-2.5"
          >
            <div class="min-w-0">
              <div class="truncate text-sm font-semibold text-ink">{{ selectedShop.name }}</div>
              <div class="mt-0.5 flex items-center gap-1 text-xs text-stone">
                <MapPin class="h-3 w-3 text-terracotta" />
                <span class="truncate">{{ selectedShop.area || selectedShop.address }}</span>
              </div>
            </div>
            <button
              type="button"
              class="shrink-0 cursor-pointer rounded-full px-2.5 py-1 text-xs font-medium text-terracotta hover:bg-terracotta/15"
              @click="openShopPicker"
            >
              更换
            </button>
          </div>

          <button
            v-else
            type="button"
            class="flex w-full cursor-pointer items-center justify-between rounded-2xl border border-dashed border-subtle bg-muted/40 px-4 py-3 text-left text-xs text-stone transition-colors hover:border-terracotta/50 hover:text-ink"
            @click="openShopPicker"
          >
            <span>点击搜索并绑定你去过的杭州好店...</span>
            <Search class="h-4 w-4 text-terracotta" />
          </button>

          <!-- Inline Shop Search Picker -->
          <div
            v-if="shopPickerOpen"
            class="space-y-2.5 rounded-2xl border border-subtle bg-paper/70 p-3"
          >
            <div class="flex items-center gap-2">
              <UiInput
                v-model="shopQuery"
                placeholder="输入店名关键字筛选..."
                class="flex-1"
              >
                <template #prefix>
                  <Search class="h-3.5 w-3.5" />
                </template>
              </UiInput>
              <button
                type="button"
                aria-label="收起商户选择"
                class="inline-flex h-9 w-9 cursor-pointer items-center justify-center rounded-xl border border-subtle bg-surface text-stone hover:text-ink"
                @click="shopPickerOpen = false"
              >
                <X class="h-4 w-4" />
              </button>
            </div>

            <div class="max-h-44 space-y-1 overflow-y-auto">
              <div v-if="searchingShops" class="py-4 text-center text-xs text-stone">
                正在检索商户...
              </div>
              <button
                v-for="s in shopCandidates"
                :key="s.id"
                type="button"
                class="flex w-full cursor-pointer items-center justify-between rounded-xl px-3 py-2 text-left text-xs transition-colors hover:bg-surface"
                @click="chooseShop(s)"
              >
                <div class="min-w-0">
                  <div class="truncate font-semibold text-ink">{{ s.name }}</div>
                  <div class="truncate text-[11px] text-stone">{{ s.area || s.address }}</div>
                </div>
                <Check v-if="selectedShop?.id === s.id" class="h-4 w-4 text-terracotta" />
              </button>
              <div
                v-if="!searchingShops && shopCandidates.length === 0"
                class="py-4 text-center text-xs text-stone"
              >
                未找到匹配店铺
              </div>
            </div>
          </div>
        </div>

        <!-- Title -->
        <div class="space-y-1.5">
          <label class="text-xs font-semibold text-ink">手记标题</label>
          <UiInput
            v-model="title"
            :maxlength="60"
            placeholder="例如：雨天钻进天目里的玻璃咖啡屋，喝到一支花香炸裂的瑰夏"
          />
        </div>

        <!-- Content -->
        <div class="space-y-1.5">
          <label class="text-xs font-semibold text-ink">探店正文</label>
          <textarea
            v-model="content"
            rows="6"
            maxlength="2000"
            placeholder="分享这家店的光影氛围、必点招牌、避坑建议或适合来的时间段..."
            class="w-full rounded-2xl border border-subtle bg-muted/40 p-3.5 text-sm leading-relaxed text-ink placeholder:text-stone focus:border-terracotta focus:bg-surface focus:outline-none"
          />
          <div class="text-right font-mono text-[11px] text-stone tabular-nums">
            {{ content.length }} / 2000
          </div>
        </div>

        <!-- Topic Tags -->
        <div class="space-y-2">
          <label class="flex items-center gap-1.5 text-xs font-semibold text-ink">
            <Tag class="h-3.5 w-3.5 text-amber" />
            <span>灵感话题标签（{{ selectedTags.length }}/6）</span>
          </label>
          <div class="flex flex-wrap gap-1.5">
            <button
              v-for="tag in curatedTags"
              :key="tag"
              type="button"
              class="cursor-pointer rounded-full border px-2.5 py-1 text-xs transition-colors"
              :class="
                selectedTags.includes(tag)
                  ? 'border-terracotta bg-terracotta text-white'
                  : 'border-subtle bg-muted/50 text-ink hover:border-terracotta/40'
              "
              @click="toggleTag(tag)"
            >
              # {{ tag }}
            </button>
          </div>
          <div class="flex items-center gap-2">
            <UiInput
              v-model="customTagInput"
              placeholder="输入自定义标签后回车添加..."
              class="flex-1"
              @keydown.enter.prevent="addCustomTag"
            />
            <UiButton variant="outline" size="sm" @click="addCustomTag">添加标签</UiButton>
          </div>
          <div v-if="selectedTags.length > 0" class="flex flex-wrap gap-1.5 pt-1">
            <span
              v-for="t in selectedTags"
              :key="`sel-${t}`"
              class="inline-flex items-center gap-1 rounded-full bg-terracotta/12 px-2.5 py-0.5 text-xs font-medium text-terracotta"
            >
              <span># {{ t }}</span>
              <button type="button" class="cursor-pointer" @click="toggleTag(t)">
                <X class="h-3 w-3" />
              </button>
            </span>
          </div>
        </div>

        <!-- Submit -->
        <div class="flex items-center justify-end gap-3 border-t border-subtle pt-4">
          <UiButton variant="ghost" @click="router.back()">取消</UiButton>
          <UiButton
            variant="primary"
            size="lg"
            :disabled="submitting || uploading"
            @click="handlePublish"
          >
            <Loader2 v-if="submitting" class="h-4 w-4 animate-spin" />
            <Sparkles v-else class="h-4 w-4" />
            <span>{{ submitting ? '正在发布并推送...' : '立即发布手记' }}</span>
          </UiButton>
        </div>
      </UiCard>
    </div>
  </div>
</template>
