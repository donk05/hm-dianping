<script setup lang="ts">
import { computed, onUnmounted, ref } from 'vue'
import { KeyRound, Phone, ShieldCheck, Sparkles } from 'lucide-vue-next'
import { toast } from 'vue-sonner'
import { useQueryClient } from '@tanstack/vue-query'
import { userApi } from '@/api/modules/user'
import { useAuthStore } from '@/stores/auth'
import { useUiStore } from '@/stores/ui'
import UiButton from '@/components/ui/UiButton.vue'
import UiDrawer from '@/components/ui/UiDrawer.vue'
import UiInput from '@/components/ui/UiInput.vue'
import UiTabs from '@/components/ui/UiTabs.vue'

const authStore = useAuthStore()
const uiStore = useUiStore()
const queryClient = useQueryClient()

const loginMode = ref<'code' | 'password'>('password')
const phone = ref('')
const code = ref('')
const password = ref('')
const submitting = ref(false)
const sendingCode = ref(false)
const cooldown = ref(0)
let timer: number | null = null

const modeOptions = [
  { value: 'password', label: '密码登录' },
  { value: 'code', label: '验证码登录' },
]

const isPhoneValid = computed(() => /^1[3-9]\d{9}$/.test(phone.value.trim()))

function startCooldown() {
  cooldown.value = 60
  if (timer) window.clearInterval(timer)
  timer = window.setInterval(() => {
    cooldown.value -= 1
    if (cooldown.value <= 0 && timer) {
      window.clearInterval(timer)
      timer = null
    }
  }, 1000)
}

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
})

async function handleSendCode() {
  if (!isPhoneValid.value) {
    toast.error('请输入正确的 11 位手机号码')
    return
  }
  sendingCode.value = true
  try {
    await userApi.sendCode(phone.value.trim())
    toast.success('验证码已发送（演示环境请查看后端控制台日志）')
    startCooldown()
  } catch (err: any) {
    toast.error(err?.message || '发送验证码失败')
  } finally {
    sendingCode.value = false
  }
}

function fillDemoAccount() {
  loginMode.value = 'password'
  phone.value = '13686869696'
  password.value = '123456'
}

async function handleSubmit() {
  if (!isPhoneValid.value) {
    toast.error('请输入正确的 11 位手机号')
    return
  }
  if (loginMode.value === 'code' && !code.value.trim()) {
    toast.error('请输入 6 位短信验证码')
    return
  }
  if (loginMode.value === 'password' && !password.value) {
    toast.error('请输入登录密码')
    return
  }

  submitting.value = true
  try {
    await authStore.login({
      phone: phone.value.trim(),
      code: loginMode.value === 'code' ? code.value.trim() : undefined,
      password: loginMode.value === 'password' ? password.value : undefined,
    })
    // 登录态变更后刷新首页与详情点赞状态
    queryClient.invalidateQueries()
    toast.success(`欢迎回来，${authStore.user?.nickName || '城隅漫游者'}`)
    code.value = ''
    password.value = ''
    uiStore.runPendingActionAndClose()
  } catch (err: any) {
    toast.error(err?.message || '登录失败，请检查账号或验证码')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <UiDrawer
    v-model:open="uiStore.loginDrawerOpen"
    title="登录城隅 · CORNER"
    description="解锁限时好价抢购、关注寻味动态与主理人互动评论"
  >
    <form class="space-y-5" @submit.prevent="handleSubmit">
      <UiTabs
        :model-value="loginMode"
        :options="modeOptions"
        class="w-full grid grid-cols-2"
        @update:model-value="loginMode = $event as 'code' | 'password'"
      />

      <div class="space-y-4">
        <div class="space-y-1.5">
          <label class="block text-xs font-medium text-stone">手机号码</label>
          <UiInput
            v-model="phone"
            type="tel"
            :maxlength="11"
            placeholder="请输入 11 位手机号"
          >
            <template #prefix>
              <Phone class="h-4 w-4" />
            </template>
          </UiInput>
        </div>

        <div v-if="loginMode === 'code'" class="space-y-1.5">
          <label class="block text-xs font-medium text-stone">短信验证码（未注册手机号将自动创建账号）</label>
          <UiInput
            v-model="code"
            type="text"
            :maxlength="6"
            placeholder="6 位数字验证码"
          >
            <template #prefix>
              <ShieldCheck class="h-4 w-4" />
            </template>
            <template #suffix>
              <UiButton
                variant="subtle"
                size="sm"
                :disabled="sendingCode || cooldown > 0"
                @click="handleSendCode"
              >
                <span class="tabular-nums">
                  {{ cooldown > 0 ? `${cooldown}s` : '获取验证码' }}
                </span>
              </UiButton>
            </template>
          </UiInput>
        </div>

        <div v-else class="space-y-1.5">
          <label class="block text-xs font-medium text-stone">登录密码</label>
          <UiInput
            v-model="password"
            type="password"
            :maxlength="32"
            placeholder="请输入 6~32 位密码"
          >
            <template #prefix>
              <KeyRound class="h-4 w-4" />
            </template>
          </UiInput>
        </div>
      </div>

      <UiButton
        type="submit"
        variant="primary"
        size="lg"
        class="w-full"
        :disabled="submitting"
      >
        {{ submitting ? '正在验证身份...' : '立即登录' }}
      </UiButton>

      <!-- Portfolio Demo Quick Fill Helper -->
      <div class="rounded-2xl border border-subtle bg-muted/60 p-4">
        <div class="flex items-center justify-between gap-2">
          <div class="flex items-center gap-1.5 text-xs font-medium text-ink">
            <Sparkles class="h-3.5 w-3.5 text-amber" />
            <span>演示体验账号</span>
          </div>
          <button
            type="button"
            class="cursor-pointer text-xs font-medium text-terracotta hover:underline"
            @click="fillDemoAccount"
          >
            一键填入账号密码
          </button>
        </div>
        <p class="mt-1.5 font-mono text-[11px] text-stone tabular-nums">
          手机号：13686869696 · 默认密码：123456（林知夏）
        </p>
      </div>
    </form>
  </UiDrawer>
</template>
