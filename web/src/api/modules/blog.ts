import { http, unwrap, unwrapWithTotal } from '../http'
import type {
  ApiResult,
  Blog,
  BlogComment,
  PublishBlogPayload,
  ScrollResult,
  UserDTO,
} from '../types'

export const blogApi = {
  getHotBlogs: (current = 1) =>
    unwrap(http.get<ApiResult<Blog[]>>('/blog/hot', { params: { current } })),
  getBlogById: (id: string) => unwrap(http.get<ApiResult<Blog>>(`/blog/${id}`)),
  getBlogLikes: (id: string) => unwrap(http.get<ApiResult<UserDTO[]>>(`/blog/likes/${id}`)),
  likeBlog: (id: string) => unwrap(http.put<ApiResult<null>>(`/blog/like/${id}`)),
  saveBlog: (payload: PublishBlogPayload) =>
    unwrap(http.post<ApiResult<string | number>>('/blog', payload)),
  uploadBlogImage: (file: File) => {
    const formData = new FormData()
    formData.append('file', file)
    return unwrap(
      http.post<ApiResult<string>>('/upload/blog', formData, {
        headers: { 'Content-Type': 'multipart/form-data' },
      })
    )
  },
  deleteBlogImage: (name: string) =>
    unwrap(http.get<ApiResult<null>>('/upload/blog/delete', { params: { name } })),
  getBlogsOfUser: (userId: string, current = 1) =>
    unwrap(http.get<ApiResult<Blog[]>>('/blog/of/user', { params: { id: userId, current } })),
  getBlogsOfShop: (shopId: string, current = 1) =>
    unwrapWithTotal(
      http.get<ApiResult<Blog[]>>('/blog/of/shop', { params: { shopId, current } })
    ),
  getMyBlogs: (current = 1) =>
    unwrap(http.get<ApiResult<Blog[]>>('/blog/of/me', { params: { current } })),
  getFollowFeed: (lastId: number, offset = 0) =>
    unwrap(http.get<ApiResult<ScrollResult<Blog>>>('/blog/of/follow', { params: { lastId, offset } })),
  getCommentsOfBlog: (blogId: string, current = 1) =>
    unwrapWithTotal(
      http.get<ApiResult<BlogComment[]>>('/blog-comments/of/blog', { params: { blogId, current } })
    ),
  getRepliesOfComment: (parentId: string, current = 1) =>
    unwrapWithTotal(
      http.get<ApiResult<BlogComment[]>>('/blog-comments/of/parent', {
        params: { parentId, current },
      })
    ),
  likeComment: (commentId: string) =>
    unwrap(http.put<ApiResult<null>>(`/blog-comments/like/${commentId}`)),
  deleteComment: (commentId: string) =>
    unwrap(http.delete<ApiResult<number>>(`/blog-comments/${commentId}`)),
  postComment: (payload: {
    blogId: string
    parentId?: string
    answerId?: string
    content: string
  }) => unwrap(http.post<ApiResult<BlogComment>>('/blog-comments', payload)),
}
