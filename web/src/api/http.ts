import axios, { type AxiosError, type InternalAxiosRequestConfig } from 'axios'
import type { ApiResult } from './types'

export const TOKEN_STORAGE_KEY = 'corner_auth_token'

let unauthorizedHandler: (() => void) | null = null

export function registerUnauthorizedHandler(fn: () => void) {
  unauthorizedHandler = fn
}

export const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE || '/api',
  timeout: 8000,
})

http.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  const token = localStorage.getItem(TOKEN_STORAGE_KEY)
  if (token && config.headers) {
    config.headers.authorization = token
  }
  return config
})

http.interceptors.response.use(
  (response) => {
    const payload = response.data as ApiResult<unknown>
    if (payload && typeof payload === 'object' && 'success' in payload) {
      if (!payload.success) {
        return Promise.reject(new Error(payload.errorMsg || '请求处理失败'))
      }
    }
    return response
  },
  (error: AxiosError<ApiResult<unknown>>) => {
    if (error.response?.status === 401) {
      localStorage.removeItem(TOKEN_STORAGE_KEY)
      unauthorizedHandler?.()
      return Promise.reject(new Error('请先登录后继续操作'))
    }
    const serverMsg = error.response?.data?.errorMsg
    if (serverMsg) {
      return Promise.reject(new Error(serverMsg))
    }
    if (error.code === 'ECONNABORTED') {
      return Promise.reject(new Error('请求超时，请检查服务连接'))
    }
    return Promise.reject(new Error('网络或服务暂不可用，请稍后重试'))
  }
)

export async function unwrap<T>(promise: Promise<{ data: ApiResult<T> }>): Promise<T> {
  const res = await promise
  return res.data.data
}

export async function unwrapWithTotal<T>(
  promise: Promise<{ data: ApiResult<T> }>
): Promise<{ data: T; total: number }> {
  const res = await promise
  return {
    data: res.data.data,
    total: res.data.total ?? 0,
  }
}
