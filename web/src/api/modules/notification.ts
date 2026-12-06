import { http } from '../http'
import type { ApiResult, NotificationItem } from '../types'

export async function fetchUnreadNotificationCount(): Promise<number> {
  const { data } = await http.get<ApiResult<number>>('/notification/unread-count')
  if (!data.success) {
    return 0
  }
  return Number(data.data ?? 0)
}

export async function fetchNotifications(params: {
  current?: number
  type?: number | null
}): Promise<{ list: NotificationItem[]; total: number }> {
  const query: Record<string, number> = { current: params.current ?? 1 }
  if (params.type && [1, 2, 3].includes(params.type)) {
    query.type = params.type
  }
  const { data } = await http.get<ApiResult<NotificationItem[]>>('/notification/list', {
    params: query,
  })
  if (!data.success) {
    throw new Error(data.errorMsg || '加载互动消息失败')
  }
  return {
    list: data.data ?? [],
    total: Number(data.total ?? 0),
  }
}

export async function markNotificationRead(id: string): Promise<void> {
  const { data } = await http.put<ApiResult<void>>(`/notification/read/${id}`)
  if (!data.success) {
    throw new Error(data.errorMsg || '标记已读失败')
  }
}

export async function markAllNotificationsRead(): Promise<void> {
  const { data } = await http.put<ApiResult<void>>('/notification/read-all')
  if (!data.success) {
    throw new Error(data.errorMsg || '一键已读失败')
  }
}
