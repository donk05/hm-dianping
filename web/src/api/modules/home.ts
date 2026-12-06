import { http, unwrap } from '../http'
import type { ApiResult, Banner, HomeFeed, SystemNow } from '../types'

export const homeApi = {
  getHomeFeed: () => unwrap(http.get<ApiResult<HomeFeed>>('/home')),
  getBanners: () => unwrap(http.get<ApiResult<Banner[]>>('/banner/list')),
  getSystemNow: () => unwrap(http.get<ApiResult<SystemNow>>('/system/now')),
}
