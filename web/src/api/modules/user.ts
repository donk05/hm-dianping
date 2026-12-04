import { http, unwrap } from '../http'
import type {
  ApiResult,
  LoginForm,
  PasswordForm,
  PublicUserInfo,
  SignStatus,
  UserDTO,
  UserInfo,
} from '../types'

export const userApi = {
  sendCode: (phone: string) =>
    unwrap(http.post<ApiResult<null>>('/user/code', null, { params: { phone } })),
  login: (form: LoginForm) => unwrap(http.post<ApiResult<string>>('/user/login', form)),
  logout: () => unwrap(http.post<ApiResult<null>>('/user/logout')),
  getMe: () => unwrap(http.get<ApiResult<UserDTO>>('/user/me')),
  getUserById: (id: string) => unwrap(http.get<ApiResult<UserDTO>>(`/user/${id}`)),
  getUserInfo: (id: string) =>
    unwrap(http.get<ApiResult<UserInfo | PublicUserInfo>>(`/user/info/${id}`)),
  updatePassword: (form: PasswordForm) => unwrap(http.put<ApiResult<null>>('/user/password', form)),
  getSignStatus: () => unwrap(http.get<ApiResult<SignStatus>>('/user/sign/status')),
  signToday: () => unwrap(http.post<ApiResult<null>>('/user/sign')),
  isFollowing: (targetUserId: string) =>
    unwrap(http.get<ApiResult<boolean>>(`/follow/or/not/${targetUserId}`)),
  toggleFollow: (targetUserId: string, follow: boolean) =>
    unwrap(http.put<ApiResult<null>>(`/follow/${targetUserId}/${follow}`)),
  getCommonFollows: (targetUserId: string) =>
    unwrap(http.get<ApiResult<UserDTO[]>>(`/follow/common/${targetUserId}`)),
}
