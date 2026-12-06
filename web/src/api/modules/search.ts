import { http, unwrap } from '../http'
import type { ApiResult, SearchResult } from '../types'

export const searchApi = {
  search: (params: {
    keyword?: string
    type?: 'all' | 'shop' | 'blog' | 'user'
    current?: number
  }) => unwrap(http.get<ApiResult<SearchResult>>('/search', { params })),
  getHotKeywords: (limit = 10) =>
    unwrap(http.get<ApiResult<string[]>>('/search/hot', { params: { limit } })),
}
