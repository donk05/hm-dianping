package com.hmdp.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.hmdp.dto.Result;
import com.hmdp.entity.Blog;

import java.util.List;

public interface IBlogService extends IService<Blog> {

    Result queryHotBlog(Integer current);

    Result queryBlogById(Long id);

    Result queryBlogById(Long id, String clientFingerprint);

    Result queryMyBlog(Integer current);

    Result queryBlogByUserId(Long userId, Integer current);

    Result queryBlogOfShop(Long shopId, Integer current);

    Result likeBlog(Long id);

    Result queryBlogLikes(Long id);

    Result saveBlog(Blog blog);

    Result queryBlogOfFollow(Long max, Integer offset);

    void enrichBlogList(List<Blog> blogs);

    void refreshBlogHotScoreSafely(Long blogId);

    long getBlogUvSafely(Long blogId);
}
