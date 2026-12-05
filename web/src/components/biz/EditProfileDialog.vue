<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { Camera, Loader2 } from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { useQueryClient } from '@tanstack/vue-query'
import { userApi } from '@/api/modules/user'
import type { PublicUserInfo, UserDTO, UserInfo } from '@/api/types'
import { useAuthStore } from '@/stores/auth'
import UiAvatar from '@/components/ui/UiAvatar.vue'
import UiButton from '@/components/ui/UiButton.vue'
import UiDialog from '@/components/ui/UiDialog.vue'
import UiInput from '@/components/ui/UiInput.vue'

const props = defineProps<{
  open: boolean
  user?: UserDTO | null
  info?: UserInfo | PublicUserInfo | null
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
}>()

const authStore = useAuthStore()
const queryClient = useQueryClient()

const fileInputRef = ref<HTMLInputElement | null>(null)
const uploadingAvatar = ref(false)
const saving = ref(false)
const avatarPreview = ref<string | null>(null)

const form = reactive({
  nickName: '',
  city: '',
  introduce: '',
  gender: false,
  birthday: '',
})

watch(
  () => props.open,
  (isOpen) => {
    if (!isOpen) return
    avatarPreview.value = props.user?.icon || authStore.user?.icon || null
    form.nickName = props.user?.nickName || authStore.user?.nickName || ''
    form.city = props.info?.city || ''
    form.introduce = props.info?.introduce || ''
    form.gender = Boolean(props.info?.gender)
    form.birthday =
      props.info && 'birthday' in props.info && props.info.birthday
        ? String(props.info.birthday).slice(0, 10)
        : ''
  }
)

async function handleAvatarChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  uploadingAvatar.value = true
  try {
    const newPath = await userApi.uploadAvatar(file)
    avatarPreview.value = newPath
    await authStore.fetchMe()
    queryClient.invalidateQueries({ queryKey: ['profile-user'] })
    toast.success('头像已更新')
  } catch (err: any) {
    toast.error(err?.message || '头像上传失败')
  } finally {
    uploadingAvatar.value = false
  }
}

async function handleSubmit() {
  if (!form.nickName.trim()) {
    toast.error('昵称不能为空')
    return
  }
  saving.value = true
  try {
    await userApi.updateProfile({
      nickName: form.nickName.trim(),
      city: form.city.trim(),
      introduce: form.introduce.trim(),
      gender: form.gender,
      birthday: form.birthday ? form.birthday : null,
    })
    await authStore.fetchMe()
    queryClient.invalidateQueries({ queryKey: ['profile-user'] })
    queryClient.invalidateQueries({ queryKey: ['profile-info'] })
    queryClient.invalidateQueries({ queryKey: ['creator-dashboard'] })
    toast.success('个人资料已保存并同步')
    emit('update:open', false)
  } catch (err: any) {
    toast.error(err?.message || '资料更新失败')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <UiDialog
    :open="open"
    title="编辑个人资料"
    description="更新你的城隅昵称、头像与生活名片，保存后将实时同步至登录会话"
    content-class="max-w-lg p-5 sm:p-6"
    @update:open="emit('update:open', $event)"
  >
    <form class="mt-4 space-y-4" @submit.prevent="handleSubmit">
      <!-- Avatar Upload -->
      <div class="flex items-center gap-4 rounded-2xl border border-subtle bg-muted/40 p-3.5">
        <div class="relative">
          <UiAvatar :src="avatarPreview" :alt="form.nickName || '头像'" size="lg" />
          <span
            v-if="uploadingAvatar"
            class="absolute inset-0 flex items-center justify-center rounded-full bg-black/45 text-white"
          >
            <Loader2 class="h-4 w-4 animate-spin" />
          </span>
        </div>
        <div class="flex-1">
          <div class="text-xs font-semibold text-ink">更换头像</div>
          <p class="mt-0.5 text-[11px] text-stone">支持 JPG / PNG / WebP，不超过 5MB</p>
        </div>
        <input
          ref="fileInputRef"
          type="file"
          accept="image/jpeg,image/png,image/webp,image/gif"
          class="hidden"
          @change="handleAvatarChange"
        />
        <UiButton
          type="button"
          variant="outline"
          size="sm"
          :disabled="uploadingAvatar"
          @click="fileInputRef?.click()"
        >
          <Camera class="h-3.5 w-3.5" />
          <span>上传新头像</span>
        </UiButton>
      </div>

      <!-- Nickname & City -->
      <div class="grid gap-3 sm:grid-cols-2">
        <div class="space-y-1.5">
          <label class="text-xs font-semibold text-ink">昵称</label>
          <UiInput v-model="form.nickName" :maxlength="32" placeholder="输入你的昵称" />
        </div>
        <div class="space-y-1.5">
          <label class="text-xs font-semibold text-ink">常驻城市</label>
          <UiInput v-model="form.city" :maxlength="64" placeholder="例如：杭州" />
        </div>
      </div>

      <!-- Gender & Birthday -->
      <div class="grid gap-3 sm:grid-cols-2">
        <div class="space-y-1.5">
          <label class="text-xs font-semibold text-ink">性别</label>
          <div class="flex items-center gap-2">
            <button
              type="button"
              class="flex-1 cursor-pointer rounded-xl border py-2 text-xs font-medium transition-colors"
              :class="
                !form.gender
                  ? 'border-ink bg-ink text-paper'
                  : 'border-subtle bg-surface text-stone hover:text-ink'
              "
              @click="form.gender = false"
            >
              男
            </button>
            <button
              type="button"
              class="flex-1 cursor-pointer rounded-xl border py-2 text-xs font-medium transition-colors"
              :class="
                form.gender
                  ? 'border-ink bg-ink text-paper'
                  : 'border-subtle bg-surface text-stone hover:text-ink'
              "
              @click="form.gender = true"
            >
              女
            </button>
          </div>
        </div>
        <div class="space-y-1.5">
          <label class="text-xs font-semibold text-ink">生日</label>
          <input
            v-model="form.birthday"
            type="date"
            class="h-10 w-full rounded-xl border border-subtle bg-surface px-3 text-xs text-ink focus:border-terracotta focus:outline-none"
          />
        </div>
      </div>

      <!-- Introduce -->
      <div class="space-y-1.5">
        <label class="text-xs font-semibold text-ink">个人简介</label>
        <textarea
          v-model="form.introduce"
          rows="3"
          maxlength="128"
          placeholder="一句话介绍你的城市探索偏好..."
          class="w-full rounded-2xl border border-subtle bg-muted/40 p-3 text-xs leading-relaxed text-ink placeholder:text-stone focus:border-terracotta focus:bg-surface focus:outline-none"
        />
      </div>

      <div class="flex items-center justify-end gap-2.5 pt-2">
        <UiButton type="button" variant="ghost" @click="emit('update:open', false)">取消</UiButton>
        <UiButton type="submit" variant="primary" :disabled="saving || uploadingAvatar">
          <Loader2 v-if="saving" class="h-3.5 w-3.5 animate-spin" />
          <span>保存资料</span>
        </UiButton>
      </div>
    </form>
  </UiDialog>
</template>
