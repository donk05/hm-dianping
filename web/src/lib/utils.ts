import { type ClassValue, clsx } from 'clsx'
import { twMerge } from 'tailwind-merge'
import dayjs from 'dayjs'

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs))
}

/**
 * 统一解析静态图片路径（F7 规范）：
 * 1. http/https/data: 外链或内联图原样返回
 * 2. 已包含 /imgs/ 前缀原样返回
 * 3. 其他相对路径（如 /types/ms.png、/blogs/1/2/x.jpg、seed/...）统一补全 /imgs 前缀
 */
export function resolveImage(raw?: string | null, fallback = '/imgs/seed/photos/hero-coffee-bar.webp'): string {
  if (!raw || !raw.trim()) {
    return fallback
  }
  const trimmed = raw.trim()
  if (
    trimmed.startsWith('http://') ||
    trimmed.startsWith('https://') ||
    trimmed.startsWith('data:')
  ) {
    return trimmed
  }
  if (trimmed.startsWith('/imgs/')) {
    return trimmed
  }
  if (trimmed.startsWith('imgs/')) {
    return '/' + trimmed
  }
  return trimmed.startsWith('/') ? `/imgs${trimmed}` : `/imgs/${trimmed}`
}

/**
 * 拆分逗号分隔的多图字符串并返回解析后的完整图片数组
 */
export function splitImages(images?: string | null, cover?: string | null): string[] {
  const list = (images || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean)
    .map((s) => resolveImage(s))

  if (list.length > 0) {
    return list
  }
  if (cover && cover.trim()) {
    return [resolveImage(cover)]
  }
  return [resolveImage(null)]
}

/**
 * 分转元格式化（例如 6800 -> "68"，4750 -> "47.5"）
 */
export function formatFenToYuan(fen?: number | null): string {
  if (fen === null || fen === undefined || Number.isNaN(fen)) {
    return '0'
  }
  const yuan = fen / 100
  if (Number.isInteger(yuan)) {
    return String(yuan)
  }
  return yuan.toFixed(2).replace(/\.?0+$/, '')
}

/**
 * 评分格式化（数据库乘10存储，如 49 -> "4.9"）
 */
export function formatShopScore(score?: number | null): string {
  if (!score || score <= 0) {
    return '4.8'
  }
  return (score / 10).toFixed(1)
}

/**
 * 距离格式化（米 -> m / km）
 */
export function formatDistance(meters?: number | null): string {
  if (meters === null || meters === undefined || Number.isNaN(meters)) {
    return ''
  }
  if (meters < 1000) {
    return `${Math.round(meters)}m`
  }
  return `${(meters / 1000).toFixed(1)}km`
}

/**
 * 友好时间展示
 */
export function formatPublishTime(iso?: string | null): string {
  if (!iso) return ''
  const target = dayjs(iso)
  if (!target.isValid()) return ''
  const diffMin = dayjs().diff(target, 'minute')
  if (diffMin < 1) return '刚刚'
  if (diffMin < 60) return `${diffMin} 分钟前`
  const diffHour = dayjs().diff(target, 'hour')
  if (diffHour < 24) return `${diffHour} 小时前`
  const diffDay = dayjs().diff(target, 'day')
  if (diffDay < 7) return `${diffDay} 天前`
  return target.format('MM-DD')
}
