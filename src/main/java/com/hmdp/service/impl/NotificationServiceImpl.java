package com.hmdp.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Notification;
import com.hmdp.entity.User;
import com.hmdp.mapper.BlogMapper;
import com.hmdp.mapper.NotificationMapper;
import com.hmdp.service.INotificationService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 互动消息通知服务实现（Redis 未读计数缓存 + 批量零 N+1 组装）。
 */
@Slf4j
@Service
public class NotificationServiceImpl extends ServiceImpl<NotificationMapper, Notification> implements INotificationService {

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private IUserService userService;

    @Resource
    private BlogMapper blogMapper;

    @Override
    public void recordNotification(Notification notification) {
        if (notification == null || notification.getUserId() == null || notification.getActorId() == null) {
            return;
        }
        if (Objects.equals(notification.getUserId(), notification.getActorId())) {
            return;
        }
        if (notification.getIsRead() == null) {
            notification.setIsRead(0);
        }
        if (notification.getCreateTime() == null) {
            notification.setCreateTime(LocalDateTime.now());
        }
        boolean saved = save(notification);
        if (!saved) {
            throw new IllegalStateException("持久化互动通知失败, userId=" + notification.getUserId());
        }
        incrementUnreadCacheIfPresentSafely(notification.getUserId());
    }

    @Override
    public Result queryUnreadCount() {
        UserDTO user = UserHolder.getUser();
        if (user == null || user.getId() == null) {
            return Result.fail("请先登录");
        }
        Long userId = user.getId();
        String cacheKey = RedisConstants.NOTIFICATION_UNREAD_KEY + userId;
        try {
            String cached = stringRedisTemplate.opsForValue().get(cacheKey);
            if (StrUtil.isNotBlank(cached)) {
                return Result.ok(Math.max(0L, Long.parseLong(cached.trim())));
            }
        } catch (Exception e) {
            log.warn("读取互动未读数缓存失败，回源数据库, userId={}", userId, e);
        }

        Integer count = baseMapper.selectCount(new QueryWrapper<Notification>()
                .eq("user_id", userId)
                .eq("is_read", 0));
        long safeCount = count == null ? 0L : Math.max(0L, count.longValue());
        writeUnreadCacheSafely(userId, safeCount);
        return Result.ok(safeCount);
    }

    @Override
    public Result queryNotifications(Integer current, Integer type) {
        UserDTO user = UserHolder.getUser();
        if (user == null || user.getId() == null) {
            return Result.fail("请先登录");
        }
        int safeCurrent = current == null || current < 1 ? 1 : current;
        QueryWrapper<Notification> wrapper = new QueryWrapper<Notification>()
                .eq("user_id", user.getId())
                .orderByDesc("create_time")
                .orderByDesc("id");
        if (type != null && (type == Notification.TYPE_LIKE
                || type == Notification.TYPE_COMMENT
                || type == Notification.TYPE_FOLLOW)) {
            wrapper.eq("type", type);
        }
        Page<Notification> page = page(new Page<>(safeCurrent, SystemConstants.MAX_PAGE_SIZE), wrapper);
        List<Notification> records = page == null || page.getRecords() == null
                ? Collections.emptyList()
                : page.getRecords();
        enrichNotifications(records);
        long total = page == null ? 0L : page.getTotal();
        return Result.ok(records, total);
    }

    @Override
    public Result markRead(Long id) {
        UserDTO user = UserHolder.getUser();
        if (user == null || user.getId() == null) {
            return Result.fail("请先登录");
        }
        if (id == null || id <= 0L) {
            return Result.fail("通知id不能为空");
        }
        update(new UpdateWrapper<Notification>()
                .set("is_read", 1)
                .eq("id", id)
                .eq("user_id", user.getId())
                .eq("is_read", 0));
        evictUnreadCacheSafely(user.getId());
        return Result.ok();
    }

    @Override
    public Result markAllRead() {
        UserDTO user = UserHolder.getUser();
        if (user == null || user.getId() == null) {
            return Result.fail("请先登录");
        }
        update(new UpdateWrapper<Notification>()
                .set("is_read", 1)
                .eq("user_id", user.getId())
                .eq("is_read", 0));
        writeUnreadCacheSafely(user.getId(), 0L);
        return Result.ok();
    }

    private void enrichNotifications(List<Notification> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        Set<Long> actorIds = new LinkedHashSet<>();
        Set<Long> blogIds = new LinkedHashSet<>();
        for (Notification n : records) {
            if (n == null) {
                continue;
            }
            if (n.getActorId() != null) {
                actorIds.add(n.getActorId());
            }
            if (Objects.equals(n.getTargetType(), Notification.TARGET_BLOG) && n.getTargetId() != null) {
                blogIds.add(n.getTargetId());
            }
        }

        Map<Long, User> userMap = Collections.emptyMap();
        if (!actorIds.isEmpty()) {
            List<User> users = userService.listByIds(actorIds);
            if (users != null) {
                userMap = users.stream()
                        .filter(Objects::nonNull)
                        .filter(u -> u.getId() != null)
                        .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
            }
        }

        Map<Long, Blog> blogMap = Collections.emptyMap();
        if (!blogIds.isEmpty() && blogMapper != null) {
            List<Blog> blogs = blogMapper.selectBatchIds(blogIds);
            if (blogs != null) {
                blogMap = blogs.stream()
                        .filter(Objects::nonNull)
                        .filter(b -> b.getId() != null)
                        .collect(Collectors.toMap(Blog::getId, Function.identity(), (a, b) -> a));
            }
        }

        for (Notification n : records) {
            if (n == null) {
                continue;
            }
            User actor = userMap.get(n.getActorId());
            if (actor != null) {
                n.setActorNickName(actor.getNickName());
                n.setActorIcon(actor.getIcon());
            }
            if (Objects.equals(n.getTargetType(), Notification.TARGET_BLOG)) {
                Blog blog = blogMap.get(n.getTargetId());
                if (blog != null) {
                    n.setTargetTitle(blog.getTitle());
                    if (StrUtil.isNotBlank(blog.getImages())) {
                        String[] parts = blog.getImages().split(",");
                        if (parts.length > 0 && StrUtil.isNotBlank(parts[0])) {
                            n.setTargetCover(parts[0].trim());
                        }
                    }
                }
            }
        }
    }

    private void incrementUnreadCacheIfPresentSafely(Long userId) {
        if (userId == null || stringRedisTemplate == null) {
            return;
        }
        String key = RedisConstants.NOTIFICATION_UNREAD_KEY + userId;
        try {
            if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(key))) {
                stringRedisTemplate.opsForValue().increment(key, 1L);
                stringRedisTemplate.expire(key, RedisConstants.NOTIFICATION_UNREAD_TTL, TimeUnit.MINUTES);
            }
        } catch (Exception e) {
            log.warn("递增未读消息缓存失败，降级忽略, userId={}", userId, e);
        }
    }

    private void writeUnreadCacheSafely(Long userId, long count) {
        if (userId == null || stringRedisTemplate == null) {
            return;
        }
        String key = RedisConstants.NOTIFICATION_UNREAD_KEY + userId;
        try {
            stringRedisTemplate.opsForValue().set(
                    key,
                    String.valueOf(Math.max(0L, count)),
                    RedisConstants.NOTIFICATION_UNREAD_TTL,
                    TimeUnit.MINUTES
            );
        } catch (Exception e) {
            log.warn("写入未读消息缓存失败，降级忽略, userId={}", userId, e);
        }
    }

    private void evictUnreadCacheSafely(Long userId) {
        if (userId == null || stringRedisTemplate == null) {
            return;
        }
        try {
            stringRedisTemplate.delete(RedisConstants.NOTIFICATION_UNREAD_KEY + userId);
        } catch (Exception e) {
            log.warn("删除未读消息缓存失败，降级忽略, userId={}", userId, e);
        }
    }
}
