package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.dto.SearchResultDTO;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Shop;
import com.hmdp.entity.User;
import com.hmdp.service.IBlogService;
import com.hmdp.service.ISearchService;
import com.hmdp.service.IShopService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.SystemConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
public class SearchServiceImpl implements ISearchService {

    private static final String TYPE_ALL = "all";
    private static final String TYPE_SHOP = "shop";
    private static final String TYPE_BLOG = "blog";
    private static final String TYPE_USER = "user";
    private static final int ALL_TAB_LIMIT = 6;
    private static final int MAX_KEYWORD_LEN = 30;
    private static final int DEFAULT_HOT_LIMIT = 10;
    private static final int MAX_HOT_LIMIT = 20;
    private static final List<String> DEFAULT_HOT_KEYWORDS = Collections.unmodifiableList(
            Arrays.asList("手冲咖啡", "Bistro", "天目里", "西湖", "独立书店", "茶室", "黑胶", "可颂")
    );

    @Resource
    private IShopService shopService;
    @Resource
    private IBlogService blogService;
    @Resource
    private IUserService userService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public Result search(String keyword, String type, Integer current) {
        String normalizedType = normalizeType(type);
        if (normalizedType == null) {
            return Result.fail("不支持的搜索类型");
        }
        String trimmedKeyword = StrUtil.trimToEmpty(keyword);
        int safeCurrent = current == null || current < 1 ? 1 : current;
        int pageSize = TYPE_ALL.equals(normalizedType) ? ALL_TAB_LIMIT : SystemConstants.MAX_PAGE_SIZE;

        if (StrUtil.isNotBlank(trimmedKeyword) && trimmedKeyword.length() <= MAX_KEYWORD_LEN) {
            recordSearchKeywordSafely(trimmedKeyword);
        }

        SearchResultDTO dto = new SearchResultDTO();
        dto.setKeyword(trimmedKeyword);
        dto.setType(normalizedType);

        if (TYPE_ALL.equals(normalizedType) || TYPE_SHOP.equals(normalizedType)) {
            Page<Shop> shopPage = searchShops(trimmedKeyword, safeCurrent, pageSize);
            dto.setShops(shopPage == null || shopPage.getRecords() == null
                    ? Collections.emptyList()
                    : shopPage.getRecords());
            dto.setShopTotal(shopPage == null ? 0L : shopPage.getTotal());
        }

        if (TYPE_ALL.equals(normalizedType) || TYPE_BLOG.equals(normalizedType)) {
            Page<Blog> blogPage = searchBlogs(trimmedKeyword, safeCurrent, pageSize);
            List<Blog> blogs = blogPage == null || blogPage.getRecords() == null
                    ? Collections.emptyList()
                    : blogPage.getRecords();
            if (!blogs.isEmpty() && blogService != null) {
                blogService.enrichBlogList(blogs);
            }
            dto.setBlogs(blogs);
            dto.setBlogTotal(blogPage == null ? 0L : blogPage.getTotal());
        }

        if (TYPE_ALL.equals(normalizedType) || TYPE_USER.equals(normalizedType)) {
            Page<User> userPage = searchUsers(trimmedKeyword, safeCurrent, pageSize);
            List<UserDTO> users = userPage == null || userPage.getRecords() == null
                    ? Collections.emptyList()
                    : userPage.getRecords().stream()
                    .filter(Objects::nonNull)
                    .map(u -> BeanUtil.copyProperties(u, UserDTO.class))
                    .collect(Collectors.toList());
            dto.setUsers(users);
            dto.setUserTotal(userPage == null ? 0L : userPage.getTotal());
        }

        return Result.ok(dto);
    }

    @Override
    public Result queryHotKeywords(Integer limit) {
        int safeLimit = limit == null ? DEFAULT_HOT_LIMIT : Math.max(1, Math.min(limit, MAX_HOT_LIMIT));
        Set<String> merged = new LinkedHashSet<>(safeLimit);
        if (stringRedisTemplate != null) {
            try {
                ZSetOperations<String, String> zSetOps = stringRedisTemplate.opsForZSet();
                if (zSetOps != null) {
                    Set<String> top = zSetOps.reverseRange(RedisConstants.SEARCH_HOT_KEY, 0, safeLimit - 1L);
                    if (top != null) {
                        for (String kw : top) {
                            if (StrUtil.isNotBlank(kw)) {
                                merged.add(kw.trim());
                            }
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("读取 Redis search:hot 热搜词失败，降级使用默认灵感热词", e);
            }
        }
        for (String fallback : DEFAULT_HOT_KEYWORDS) {
            if (merged.size() >= safeLimit) {
                break;
            }
            merged.add(fallback);
        }
        return Result.ok(new ArrayList<>(merged));
    }

    private Page<Shop> searchShops(String keyword, int current, int size) {
        if (shopService == null) {
            return new Page<>(current, size);
        }
        QueryWrapper<Shop> wrapper = new QueryWrapper<>();
        if (StrUtil.isNotBlank(keyword)) {
            wrapper.and(w -> w.like("name", keyword)
                    .or().like("area", keyword)
                    .or().like("tags", keyword)
                    .or().like("intro", keyword));
        }
        wrapper.orderByDesc("featured").orderByDesc("score").orderByAsc("id");
        return shopService.page(new Page<>(current, size), wrapper);
    }

    private Page<Blog> searchBlogs(String keyword, int current, int size) {
        if (blogService == null) {
            return new Page<>(current, size);
        }
        QueryWrapper<Blog> wrapper = new QueryWrapper<>();
        if (StrUtil.isNotBlank(keyword)) {
            wrapper.and(w -> w.like("title", keyword)
                    .or().like("tags", keyword)
                    .or().like("content", keyword));
        }
        wrapper.orderByDesc("liked").orderByDesc("id");
        return blogService.page(new Page<>(current, size), wrapper);
    }

    private Page<User> searchUsers(String keyword, int current, int size) {
        if (userService == null) {
            return new Page<>(current, size);
        }
        QueryWrapper<User> wrapper = new QueryWrapper<>();
        if (StrUtil.isNotBlank(keyword)) {
            wrapper.like("nick_name", keyword);
        }
        wrapper.orderByAsc("id");
        return userService.page(new Page<>(current, size), wrapper);
    }

    private void recordSearchKeywordSafely(String keyword) {
        if (stringRedisTemplate == null) {
            return;
        }
        try {
            ZSetOperations<String, String> zSetOps = stringRedisTemplate.opsForZSet();
            if (zSetOps != null) {
                zSetOps.incrementScore(RedisConstants.SEARCH_HOT_KEY, keyword, 1.0D);
            }
        } catch (Exception e) {
            log.warn("写入 Redis search:hot 热搜词失败，已降级忽略, keyword={}", keyword, e);
        }
    }

    private String normalizeType(String raw) {
        if (StrUtil.isBlank(raw)) {
            return TYPE_ALL;
        }
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        if (TYPE_ALL.equals(lower) || TYPE_SHOP.equals(lower) || TYPE_BLOG.equals(lower) || TYPE_USER.equals(lower)) {
            return lower;
        }
        return null;
    }
}
