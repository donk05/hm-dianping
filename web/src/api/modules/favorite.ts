import { http, unwrap, unwrapWithTotal } from '../http'
import type { ApiResult, Blog, FavoriteToggleResult, Shop } from '../types'

export const favoriteApi = {
  toggleFavorite: (targetType: 1 | 2, targetId: string) =>
    unwrap(http.put<ApiResult<FavoriteToggleResult>>(`/favorite/${targetType}/${targetId}`)),
  checkFavorite: (targetType: 1 | 2, targetId: string) =>
    unwrap(http.get<ApiResult<boolean>>('/favorite/check', { params: { targetType, targetId } })),
  checkFavoritesBatch: (targetType: 1 | 2, targetIds: string[]) =>
    unwrap(
      http.get<ApiResult<Record<string, boolean>>>('/favorite/check', {
        params: { targetType, targetIds: targetIds.join(',') },
      })
    ),
  getMyFavoriteShops: (current = 1) =>
    unwrapWithTotal(
      http.get<ApiResult<Shop[]>>('/favorite/mine', { params: { targetType: 1, current } })
    ),
  getMyFavoriteBlogs: (current = 1) =>
    unwrapWithTotal(
      http.get<ApiResult<Blog[]>>('/favorite/mine', { params: { targetType: 2, current } })
    ),
}
