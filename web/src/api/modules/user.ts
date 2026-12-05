import { http, unwrap, unwrapWithTotal } from '../http'
import type {
  ApiResult,
  CreatorDashboard,
  LoginForm,
  PasswordForm,
  PublicUserInfo,
  SignResult,
  SignStatus,
  UserDTO,
  UserInfo,
  UserProfileForm,
} from '../types'

export const userApi = {
  sendCode: (phone: string) =>
    unwrap(http.post<ApiResult<null>>('/user/code', null, { params: { phone } })),
  sendCodeForMe: () => unwrap(http.post<ApiResult<string>>('/user/code/me')),
  login: (form: LoginForm) => unwrap(http.post<ApiResult<string>>('/user/login', form)),
  logout: () => unwrap(http.post<ApiResult<null>>('/user/logout')),
  getMe: () => unwrap(http.get<ApiResult<UserDTO>>('/user/me')),
  getUserById: (id: string) => unwrap(http.get<ApiResult<UserDTO>>(`/user/${id}`)),
  getUserInfo: (id: string) =>
    unwrap(http.get<ApiResult<UserInfo | PublicUserInfo>>(`/user/info/${id}`)),
  updateProfile: (form: UserProfileForm) =>
    unwrap(http.put<ApiResult<UserDTO>>('/user/profile', form)),
  uploadAvatar: (file: File) => {
    const formData = new FormData()
    formData.append('file', file)
    return unwrap(
      http.post<ApiResult<string>>('/upload/avatar', formData, {
        headers: { 'Content-Type': 'multipart/form-data' },
      })
    )
  },
  getCreatorDashboard: () => unwrap(http.get<ApiResult<CreatorDashboard>>('/user/dashboard')),
  updatePassword: (form: PasswordForm) => unwrap(http.put<ApiResult<null>>('/user/password', form)),
  getSignStatus: () => unwrap(http.get<ApiResult<SignStatus>>('/user/sign/status')),
  signToday: () => unwrap(http.post<ApiResult<SignResult>>('/user/sign')),
  isFollowing: (targetUserId: string) =>
    unwrap(http.get<ApiResult<boolean>>(`/follow/or/not/${targetUserId}`)),
  toggleFollow: (targetUserId: string, follow: boolean) =>
    unwrap(http.put<ApiResult<null>>(`/follow/${targetUserId}/${follow}`)),
  getCommonFollows: (targetUserId: string) =>
    unwrap(http.get<ApiResult<UserDTO[]>>(`/follow/common/${targetUserId}`)),
  getFans: (userId: string, current = 1) =>
    unwrapWithTotal(
      http.get<ApiResult<UserDTO[]>>(`/follow/fans/${userId}`, { params: { current } })
    ),
  getFollowees: (userId: string, current = 1) =>
    unwrapWithTotal(
      http.get<ApiResult<UserDTO[]>>(`/follow/followees/${userId}`, { params: { current } })
    ),
}
