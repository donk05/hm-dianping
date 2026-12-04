import { http, unwrap, unwrapWithTotal } from '../http'
import type {
  ApiResult,
  DropStateFilter,
  SeckillPollResult,
  Voucher,
  VoucherOrderDetail,
} from '../types'

export interface MyOrderQuery {
  status?: number | null
  current?: number
}

export const orderApi = {
  getDrops: (state: DropStateFilter = 'all') =>
    unwrap(http.get<ApiResult<Voucher[]>>('/voucher/drops', { params: { state } })),

  seckillVoucher: (voucherId: string) =>
    unwrap(http.post<ApiResult<string>>(`/voucher-order/seckill/${voucherId}`)),

  claimOrdinaryVoucher: (voucherId: string) =>
    unwrap(http.post<ApiResult<string>>(`/voucher-order/ordinary/${voucherId}`)),

  getSeckillResult: (orderId: string) =>
    unwrap(http.get<ApiResult<SeckillPollResult>>(`/voucher-order/seckill/result/${orderId}`)),

  getMyOrders: (params: MyOrderQuery = {}) => {
    const query: Record<string, number> = {
      current: params.current ?? 1,
    }
    if (typeof params.status === 'number' && params.status > 0) {
      query.status = params.status
    }
    return unwrapWithTotal(
      http.get<ApiResult<VoucherOrderDetail[]>>('/voucher-order/mine', { params: query })
    )
  },

  getOrderById: (orderId: string) =>
    unwrap(http.get<ApiResult<VoucherOrderDetail>>(`/voucher-order/${orderId}`)),

  payOrder: (orderId: string, payType = 1) =>
    unwrap(
      http.put<ApiResult<void>>(`/voucher-order/${orderId}/pay`, null, {
        params: { payType },
      })
    ),

  cancelOrder: (orderId: string) =>
    unwrap(http.put<ApiResult<void>>(`/voucher-order/${orderId}/cancel`)),

  verifyOrder: (orderId: string, code?: string) =>
    unwrap(
      http.put<ApiResult<void>>(`/voucher-order/${orderId}/verify`, null, {
        params: code ? { code } : undefined,
      })
    ),
}
