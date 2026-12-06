package com.hmdp.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Favorite;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.FavoriteMapper;
import com.hmdp.service.IBlogService;
import com.hmdp.service.IFavoriteService;
import com.hmdp.service.IShopService;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
public class FavoriteServiceImpl extends ServiceImpl<FavoriteMapper, Favorite> implements IFavoriteService {

    @Resource
    private IShopService shopService;
    @Resource
    private IBlogService blogService;

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Result toggleFavorite(Integer targetType, Long targetId) {
        if (!isValidTargetType(targetType) || targetId == null || targetId <= 0L) {
            return Result.fail("收藏目标参数不合法");
        }
        UserDTO user = UserHolder.getUser();
        if (user == null || user.getId() == null) {
            return Result.fail("请先登录");
        }
        Long userId = user.getId();

        Blog targetBlog = null;
        if (targetType == Favorite.TYPE_SHOP) {
            Shop shop = shopService.getById(targetId);
            if (shop == null) {
                return Result.fail("店铺不存在");
            }
        } else {
            targetBlog = blogService.getById(targetId);
            if (targetBlog == null) {
                return Result.fail("笔记不存在");
            }
        }

        QueryWrapper<Favorite> existingQuery = new QueryWrapper<Favorite>()
                .eq("user_id", userId)
                .eq("target_type", targetType)
                .eq("target_id", targetId);
        int deleted = baseMapper.delete(existingQuery);
        if (deleted > 0) {
            int updatedFavorites = 0;
            if (targetType == Favorite.TYPE_BLOG) {
                blogService.update(new UpdateWrapper<Blog>()
                        .setSql("favorites = CASE WHEN favorites IS NOT NULL AND favorites > 0 THEN favorites - 1 ELSE 0 END")
                        .eq("id", targetId));
                int currentFav = targetBlog.getFavorites() == null ? 0 : Math.max(0, targetBlog.getFavorites());
                updatedFavorites = Math.max(0, currentFav - 1);
                runAfterCommit(() -> blogService.refreshBlogHotScoreSafely(targetId));
            }
            Map<String, Object> data = new HashMap<>(4);
            data.put("isFavorite", false);
            data.put("favorites", updatedFavorites);
            return Result.ok(data);
        }

        Favorite favorite = new Favorite();
        favorite.setUserId(userId);
        favorite.setTargetType(targetType);
        favorite.setTargetId(targetId);
        favorite.setCreateTime(LocalDateTime.now());

        boolean inserted = false;
        try {
            inserted = baseMapper.insert(favorite) > 0;
        } catch (DuplicateKeyException e) {
            log.debug("并发收藏触发唯一索引，幂等返回已收藏, userId={}, targetType={}, targetId={}",
                    userId, targetType, targetId);
        }

        int updatedFavorites = targetBlog == null || targetBlog.getFavorites() == null
                ? 0
                : Math.max(0, targetBlog.getFavorites());
        if (inserted && targetType == Favorite.TYPE_BLOG) {
            blogService.update(new UpdateWrapper<Blog>()
                    .setSql("favorites = IFNULL(favorites, 0) + 1")
                    .eq("id", targetId));
            updatedFavorites += 1;
            runAfterCommit(() -> blogService.refreshBlogHotScoreSafely(targetId));
        }

        Map<String, Object> data = new HashMap<>(4);
        data.put("isFavorite", true);
        data.put("favorites", updatedFavorites);
        return Result.ok(data);
    }

    @Override
    public Result checkFavorite(Integer targetType, Long targetId, List<Long> targetIds) {
        if (!isValidTargetType(targetType)) {
            return Result.fail("收藏类型不合法");
        }
        UserDTO user = UserHolder.getUser();
        boolean batchMode = targetIds != null && !targetIds.isEmpty();

        if (!batchMode) {
            if (targetId == null || targetId <= 0L) {
                return Result.fail("目标id不能为空");
            }
            if (user == null || user.getId() == null) {
                return Result.ok(false);
            }
            Integer count = baseMapper.selectCount(new QueryWrapper<Favorite>()
                    .eq("user_id", user.getId())
                    .eq("target_type", targetType)
                    .eq("target_id", targetId));
            return Result.ok(count != null && count > 0);
        }

        List<Long> validIds = targetIds.stream()
                .filter(id -> id != null && id > 0L)
                .distinct()
                .collect(Collectors.toList());
        Map<String, Boolean> map = new LinkedHashMap<>(validIds.size());
        if (validIds.isEmpty()) {
            return Result.ok(map);
        }
        if (user == null || user.getId() == null) {
            for (Long id : validIds) {
                map.put(id.toString(), false);
            }
            return Result.ok(map);
        }

        List<Favorite> favorites = baseMapper.selectList(new QueryWrapper<Favorite>()
                .select("target_id")
                .eq("user_id", user.getId())
                .eq("target_type", targetType)
                .in("target_id", validIds));
        Set<Long> favSet = new HashSet<>();
        if (favorites != null) {
            for (Favorite fav : favorites) {
                if (fav != null && fav.getTargetId() != null) {
                    favSet.add(fav.getTargetId());
                }
            }
        }
        for (Long id : validIds) {
            map.put(id.toString(), favSet.contains(id));
        }
        return Result.ok(map);
    }

    @Override
    public Result queryMyFavorites(Integer targetType, Integer current) {
        if (!isValidTargetType(targetType)) {
            return Result.fail("收藏类型不合法");
        }
        UserDTO user = UserHolder.getUser();
        if (user == null || user.getId() == null) {
            return Result.fail("请先登录");
        }
        int safeCurrent = current == null || current < 1 ? 1 : current;
        Page<Favorite> page = page(
                new Page<>(safeCurrent, SystemConstants.MAX_PAGE_SIZE),
                new QueryWrapper<Favorite>()
                        .eq("user_id", user.getId())
                        .eq("target_type", targetType)
                        .orderByDesc("create_time")
                        .orderByDesc("id")
        );
        List<Favorite> records = page == null || page.getRecords() == null
                ? Collections.emptyList()
                : page.getRecords();
        long total = page == null ? 0L : page.getTotal();
        if (records.isEmpty()) {
            return Result.ok(Collections.emptyList(), total);
        }

        List<Long> targetIds = records.stream()
                .filter(Objects::nonNull)
                .map(Favorite::getTargetId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (targetIds.isEmpty()) {
            return Result.ok(Collections.emptyList(), total);
        }
        String idStr = StrUtil.join(",", targetIds);

        if (targetType == Favorite.TYPE_SHOP) {
            List<Shop> shops = shopService.list(new QueryWrapper<Shop>()
                    .in("id", targetIds)
                    .last("ORDER BY FIELD(id," + idStr + ")"));
            if (shops == null) {
                shops = Collections.emptyList();
            }
            for (Shop shop : shops) {
                if (shop != null) {
                    shop.setIsFavorite(true);
                }
            }
            return Result.ok(shops, total);
        }

        List<Blog> blogs = blogService.list(new QueryWrapper<Blog>()
                .in("id", targetIds)
                .last("ORDER BY FIELD(id," + idStr + ")"));
        if (blogs == null) {
            blogs = Collections.emptyList();
        }
        blogService.enrichBlogList(blogs);
        for (Blog blog : blogs) {
            if (blog != null) {
                blog.setIsFavorite(true);
            }
        }
        return Result.ok(blogs, total);
    }

    private boolean isValidTargetType(Integer targetType) {
        return targetType != null && (targetType == Favorite.TYPE_SHOP || targetType == Favorite.TYPE_BLOG);
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
