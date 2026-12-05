<script setup lang="ts">
import { onUnmounted, ref, watch } from 'vue'
import { KeyRound, Loader2, ShieldCheck } from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { userApi } from '@/api/modules/user'
import UiButton from '@/components/ui/UiButton.vue'
import UiDialog from '@/components/ui/UiDialog.vue'
import UiInput from '@/components/ui/UiInput.vue'

const props = defineProps<{
  open: boolean
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
}>()

const code = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const maskedPhone = ref('')
const sendingCode = ref(false)
const submitting = ref(false)
const cooldown = ref(0)
let timer: number | null = null

function clearTimer() {
  if (timer !== null) {
    window.clearInterval(timer)
    timer = null
  }
}

watch(
  () => props.open,
  (isOpen) => {
    if (isOpen) {
      code.value = ''
      newPassword.value = ''
      confirmPassword.value = ''
    }
  }
)

onUnmounted(() => clearTimer())

async function handleSendCode() {
  if (cooldown.value > 0 || sendingCode.value) return
  sendingCode.value = true
  try {
    const phone = await userApi.sendCodeForMe()
    maskedPhone.value = phone || ''
    toast.success(phone ? `验证码已发送至 ${phone}（后端日志可见）` : '验证码已发送')
    cooldown.value = 60
    clearTimer()
    timer = window.setInterval(() => {
      cooldown.value -= 1
      if (cooldown.value <= 0) {
        cooldown.value = 0
        clearTimer()
      }
    }, 1000)
  } catch (err: any) {
    toast.error(err?.message || '发送验证码失败')
  } finally {
    sendingCode.value = false
  }
}

async function handleSubmit() {
  if (!code.value.trim()) {
    toast.error('请输入短信验证码')
    return
  }
  if (newPassword.value.length < 6 || newPassword.value.length > 32) {
    toast.error('新密码长度需为 6~32 位')
    return
  }
  if (newPassword.value !== confirmPassword.value) {
    toast.error('两次输入的密码不一致')
    return
  }
  submitting.value = true
  try {
    await userApi.updatePassword({
      code: code.value.trim(),
      newPassword: newPassword.value,
    })
    toast.success('登录密码已更新，下次可直接使用手机号+密码登录')
    emit('update:open', false)
  } catch (err: any) {
    toast.error(err?.message || '密码更新失败')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <UiDialog
    :open="open"
    title="设置 / 修改登录密码"
    description="需先向当前账号绑定手机号发送短信验证码进行安全校验"
    content-class="max-w-md p-5 sm:p-6"
    @update:open="emit('update:open', $event)"
  >
    <form class="mt-4 space-y-4" @submit.prevent="handleSubmit">
      <div class="space-y-1.5">
        <label class="text-xs font-semibold text-ink">短信验证码</label>
        <div class="flex items-center gap-2">
          <UiInput v-model="code" :maxlength="6" placeholder="输入 6 位验证码" class="flex-1">
            <template #prefix>
              <ShieldCheck class="h-4 w-4" />
            </template>
          </UiInput>
          <UiButton
            type="button"
            variant="outline"
            size="sm"
            :disabled="cooldown > 0 || sendingCode"
            @click="handleSendCode"
          >
            {{ cooldown > 0 ? `${cooldown}s 后重发` : sendingCode ? '发送中...' : '获取验证码' }}
          </UiButton>
        </div>
        <p v-if="maskedPhone" class="text-[11px] text-moss">
          已向绑定手机号 {{ maskedPhone }} 发送一次性验证码
        </p>
      </div>

      <div class="space-y-1.5">
        <label class="text-xs font-semibold text-ink">新密码（6~32 位）</label>
        <UiInput v-model="newPassword" type="password" placeholder="设置新密码">
          <template #prefix>
            <KeyRound class="h-4 w-4" />
          </template>
        </UiInput>
      </div>

      <div class="space-y-1.5">
        <label class="text-xs font-semibold text-ink">确认新密码</label>
        <UiInput v-model="confirmPassword" type="password" placeholder="再次输入新密码">
          <template #prefix>
            <KeyRound class="h-4 w-4" />
          </template>
        </UiInput>
      </div>

      <div class="flex items-center justify-end gap-2.5 pt-2">
        <UiButton type="button" variant="ghost" @click="emit('update:open', false)">取消</UiButton>
        <UiButton type="submit" variant="primary" :disabled="submitting">
          <Loader2 v-if="submitting" class="h-3.5 w-3.5 animate-spin" />
          <span>确认更新密码</span>
        </UiButton>
      </div>
    </form>
  </UiDialog>
</template>
