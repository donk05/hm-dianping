import { http, unwrap } from '../http'
import type { ApiResult, Shop, ShopType, Voucher } from '../types'

export interface ShopTypeQuery {
  typeId?: number | string
  current?: number
  x?: number
  y?: number
  sortBy?: '' | 'comments' | 'score'
  distance?: number
  minPrice?: number
  maxPrice?: number
}

export interface ShopWithinQuery {
  minX: number
  maxX: number
  minY: number
  maxY: number
  typeId?: number | string
  minPrice?: number
  maxPrice?: number
  sortBy?: '' | 'comments' | 'score'
  limit?: number
}

export const shopApi = {
  getTypes: () => unwrap(http.get<ApiResult<ShopType[]>>('/shop-type/list')),
  getShopById: (id: string) => unwrap(http.get<ApiResult<Shop>>(`/shop/${id}`)),
  getShopsByType: (params: ShopTypeQuery) =>
    unwrap(http.get<ApiResult<Shop[]>>('/shop/of/type', { params })),
  getShopsWithin: (params: ShopWithinQuery) =>
    unwrap(http.get<ApiResult<Shop[]>>('/shop/within', { params })),
  searchShopsByName: (name: string, current = 1) =>
    unwrap(http.get<ApiResult<Shop[]>>('/shop/of/name', { params: { name, current } })),
  getVouchersOfShop: (shopId: string) =>
    unwrap(http.get<ApiResult<Voucher[]>>(`/voucher/list/${shopId}`)),
  seckillVoucher: (voucherId: string) =>
    unwrap(http.post<ApiResult<string>>(`/voucher-order/seckill/${voucherId}`)),
}
