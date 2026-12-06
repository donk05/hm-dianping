export interface ApiResult<T = unknown> {
  success: boolean
  errorMsg?: string | null
  data: T
  total?: number | null
}

export interface ScrollResult<T> {
  list: T[]
  minTime: number
  offset: number
}

export interface SystemNow {
  epochMillis: number
  isoTime: string
}

export interface Banner {
  id: string
  title: string
  subTitle?: string | null
  tag?: string | null
  image: string
  targetType: 'shop' | 'blog' | 'drops' | 'nearby' | string
  targetId?: string | null
  sort?: number
  status?: number
}

export interface ShopType {
  id: string
  name: string
  icon: string
  sort?: number
}

export interface Shop {
  id: string
  name: string
  typeId: string
  cover?: string | null
  images: string
  tags?: string | null
  intro?: string | null
  phone?: string | null
  city?: string | null
  area?: string | null
  address: string
  x: number
  y: number
  avgPrice?: number | null
  sold: number
  comments: number
  score: number
  openHours?: string | null
  featured?: boolean | null
  distance?: number | null
  isFavorite?: boolean | null
  viewCount?: number | null
}

export interface Voucher {
  id: string
  shopId: string
  title: string
  subTitle?: string | null
  cover?: string | null
  tag?: string | null
  rules?: string | null
  payValue: number
  actualValue: number
  type: number // 0 普通券 | 1 秒杀券
  status?: number
  stock?: number | null
  initStock?: number | null
  beginTime?: string | null
  endTime?: string | null
  shopName?: string | null
  shopArea?: string | null
  claimed?: boolean | null
  userOrderId?: string | null
  userOrderStatus?: number | null // 0 排队中 | 1 未支付 | 2 已支付 | 3 已核销 | 4 已取消
}

export type DropStateFilter = 'live' | 'upcoming' | 'ended' | 'all'

export type SeckillPollState = 'QUEUING' | 'CREATED' | 'FAILED'

export interface SeckillPollResult {
  orderId: string
  voucherId?: string | null
  state: SeckillPollState
  reason?: string | null
  orderStatus?: number | null
}

export interface VoucherOrderDetail {
  id: string
  userId: string
  voucherId: string
  shopId?: string | null
  payType: number // 1 余额支付 | 2 支付宝 | 3 微信支付
  status: number // 1 未支付 | 2 已支付(待核销) | 3 已核销 | 4 已取消
  createTime: string
  expireTime?: string | null
  payTime?: string | null
  useTime?: string | null
  refundTime?: string | null
  updateTime?: string | null
  voucherTitle: string
  voucherSubTitle?: string | null
  voucherCover?: string | null
  voucherTag?: string | null
  voucherRules?: string | null
  payValue: number
  actualValue: number
  voucherType: number // 0 普通券 | 1 秒杀券
  shopName?: string | null
  shopArea?: string | null
  shopAddress?: string | null
  verifyCode?: string | null
}

export interface Blog {
  id: string
  shopId: string
  userId: string
  icon?: string | null
  name?: string | null
  isLike?: boolean | null
  isFavorite?: boolean | null
  shopName?: string | null
  shopArea?: string | null
  title: string
  images: string
  coverWidth?: number | null
  coverHeight?: number | null
  content: string
  tags?: string | null
  liked?: number | null
  comments?: number | null
  favorites?: number | null
  views?: number | null
  createTime?: string | null
}

export interface BlogComment {
  id: string
  userId: string
  blogId: string
  parentId: string
  answerId: string
  content: string
  liked?: number | null
  status?: number
  createTime?: string | null
  nickName?: string | null
  icon?: string | null
  replyToUserId?: string | null
  replyToNickName?: string | null
  isLike?: boolean | null
  replyCount?: number | null
  replies?: BlogComment[] | null
}

export interface UserDTO {
  id: string
  nickName: string
  icon?: string | null
}

export interface PublicUserInfo {
  userId: string
  city?: string | null
  introduce?: string | null
  fans?: number | null
  followee?: number | null
  gender?: boolean | null
}

export interface UserInfo extends PublicUserInfo {
  birthday?: string | null
  credits?: number | null
  level?: boolean | null
}

export interface SignStatus {
  signedToday: boolean
  consecutiveDays: number
  monthTotalDays: number
  year?: number
  month?: number
  daysInMonth?: number
  signedDays?: number[]
}

export interface SignResult {
  signedToday: boolean
  firstSignToday: boolean
  creditsEarned: number
}

export interface CreatorDashboard {
  blogCount: number
  totalLikes: number
  totalFavorites: number
  totalViews: number
  credits: number
  consecutiveSignDays: number
  monthSignDays: number
  fans: number
  followee: number
}

export interface UserProfileForm {
  nickName?: string
  city?: string
  introduce?: string
  gender?: boolean
  birthday?: string | null
}

export interface SearchResult {
  keyword: string
  type: 'all' | 'shop' | 'blog' | 'user'
  shops: Shop[]
  blogs: Blog[]
  users: UserDTO[]
  shopTotal: number
  blogTotal: number
  userTotal: number
}

export interface FavoriteToggleResult {
  isFavorite: boolean
  favorites: number
}

export interface PublishBlogPayload {
  shopId: string
  title: string
  content: string
  images: string
  coverWidth?: number
  coverHeight?: number
  tags?: string
}

export interface HomeFeed {
  banners: Banner[]
  types: ShopType[]
  liveDrops: Voucher[]
  featuredShops: Shop[]
  hotBlogs: Blog[]
  todayUv: number
  serverNowMillis: number
}

export interface LoginForm {
  phone: string
  code?: string
  password?: string
}

export interface PasswordForm {
  code: string
  newPassword: string
}

export interface NotificationItem {
  id: string
  userId: string
  actorId: string
  type: 1 | 2 | 3 // 1 点赞笔记 | 2 评论回复 | 3 新增关注
  targetType: 1 | 2 | 3 // 1 笔记 | 2 评论 | 3 用户
  targetId: string
  content?: string | null
  isRead: number // 0 未读 | 1 已读
  createTime?: string | null
  actorNickName?: string | null
  actorIcon?: string | null
  targetTitle?: string | null
  targetCover?: string | null
}
