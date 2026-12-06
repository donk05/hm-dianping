package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Follow;
import com.hmdp.entity.Notification;
import com.hmdp.entity.User;
import com.hmdp.entity.UserInfo;
import com.hmdp.mapper.BlogMapper;
import com.hmdp.mapper.FollowMapper;
import com.hmdp.mapper.UserInfoMapper;
import com.hmdp.mq.InteractionEventProducer;
import com.hmdp.service.IFollowService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.aop.framework.AopContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Slf4j
@Service
public class FollowServiceImpl extends ServiceImpl<FollowMapper, Follow> implements IFollowService {

    static final String EMPTY_FOLLOW_SENTINEL = "__EMPTY__";
    private static final long LOCK_WAIT_MILLIS = 3000L;
    private static final int FEED_REMOVE_BATCH_SIZE = 500;

    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private IUserService userService;
    @Resource
    private BlogMapper blogMapper;
    @Resource
    private UserInfoMapper userInfoMapper;
    @Resource
    private RedissonClient redissonClient;
    @Autowired(required = false)
    private InteractionEventProducer interactionEventProducer;

    @Override
    public Result follow(Long followUserId, Boolean isFollow) {
        if (followUserId == null || isFollow == null) {
            return Result.fail("参数不能为空");
        }
        UserDTO user = UserHolder.getUser();
        if (user == null || user.getId() == null) {
            return Result.fail("请先登录");
        }
        Long userId = user.getId();
        if (userId.equals(followUserId)) {
            return Result.fail("不能关注自己");
        }

        String lockKey = RedisConstants.LOCK_FOLLOW_KEY + userId;
        RLock lock = redissonClient.getLock(lockKey);
        boolean locked = false;
        try {
            locked = lock.tryLock(LOCK_WAIT_MILLIS, TimeUnit.MILLISECONDS);
            if (!locked) {
                log.warn("关注操作获取分布式锁超时, userId={}, followUserId={}, lockKey={}",
                        userId, followUserId, lockKey);
                return Result.fail("操作过于频繁，请稍后重试");
            }
            return currentProxy().doFollowInTx(userId, followUserId, isFollow);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("关注操作等待分布式锁被中断, userId={}, followUserId={}, lockKey={}",
                    userId, followUserId, lockKey, e);
            return Result.fail("操作被中断，请稍后重试");
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Result doFollowInTx(Long userId, Long followUserId, boolean isFollow) {
        if (isFollow) {
            Integer existingCount = baseMapper.selectCount(new QueryWrapper<Follow>()
                    .eq("user_id", userId)
                    .eq("follow_user_id", followUserId));
            if (existingCount != null && existingCount > 0) {
                return Result.ok();
            }
            Follow follow = new Follow();
            follow.setUserId(userId);
            follow.setFollowUserId(followUserId);
            boolean saved = save(follow);
            if (!saved) {
                return Result.fail("关注失败");
            }
            adjustFollowCountersInTx(userId, followUserId, true);
            runAfterCommit(() -> {
                syncFollowCacheAfterFollow(userId, followUserId);
                if (interactionEventProducer != null) {
                    interactionEventProducer.sendInteractionSafely(
                            followUserId,
                            userId,
                            Notification.TYPE_FOLLOW,
                            Notification.TARGET_USER,
                            userId,
                            "关注了你"
                    );
                }
            });
            return Result.ok();
        }

        boolean removed = remove(new QueryWrapper<Follow>()
                .eq("user_id", userId)
                .eq("follow_user_id", followUserId));
        if (!removed) {
            return Result.ok();
        }
        adjustFollowCountersInTx(userId, followUserId, false);

        List<Blog> authorBlogs = blogMapper.selectList(new QueryWrapper<Blog>()
                .select("id")
                .eq("user_id", followUserId));
        List<String> blogIdStrings = authorBlogs == null ? Collections.emptyList() : authorBlogs.stream()
                .filter(Objects::nonNull)
                .map(Blog::getId)
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .distinct()
                .collect(Collectors.toList());

        runAfterCommit(() -> {
            syncFollowCacheAfterUnfollow(userId, followUserId);
            removeAuthorBlogsFromFeedSafely(userId, blogIdStrings);
        });
        return Result.ok();
    }

    @Override
    public Result isFollow(Long followUserId) {
        if (followUserId == null) {
            return Result.ok(false);
        }
        UserDTO user = UserHolder.getUser();
        if (user == null || user.getId() == null) {
            return Result.ok(false);
        }
        Long userId = user.getId();
        if (userId.equals(followUserId)) {
            return Result.ok(false);
        }
        Integer count = baseMapper.selectCount(new QueryWrapper<Follow>()
                .eq("user_id", userId)
                .eq("follow_user_id", followUserId));
        return Result.ok(count != null && count > 0);
    }

    @Override
    public Result commonFollow(Long followUserId) {
        if (followUserId == null) {
            return Result.fail("目标用户id不能为空");
        }
        UserDTO user = UserHolder.getUser();
        if (user == null || user.getId() == null) {
            return Result.fail("请先登录");
        }
        Long userId = user.getId();

        if (!ensureFollowSetLoaded(userId)) {
            return Result.fail("系统繁忙，请稍后重试");
        }
        if (!userId.equals(followUserId) && !ensureFollowSetLoaded(followUserId)) {
            return Result.fail("系统繁忙，请稍后重试");
        }

        String key1 = RedisConstants.FOLLOWS_KEY + userId;
        String key2 = RedisConstants.FOLLOWS_KEY + followUserId;
        Set<String> intersect = stringRedisTemplate.opsForSet().intersect(key1, key2);
        if (intersect == null || intersect.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }

        List<Long> intersectList = new ArrayList<>(intersect.size());
        for (String member : intersect) {
            if (StrUtil.isBlank(member) || EMPTY_FOLLOW_SENTINEL.equals(member)) {
                continue;
            }
            try {
                intersectList.add(Long.valueOf(member));
            } catch (NumberFormatException e) {
                log.warn("忽略共同关注非法成员ID, userId={}, followUserId={}, member={}", userId, followUserId, member);
            }
        }
        if (intersectList.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }

        List<User> users = userService.listByIds(intersectList);
        if (users == null || users.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }
        List<UserDTO> userDTOS = users.stream()
                .filter(Objects::nonNull)
                .map(u -> BeanUtil.copyProperties(u, UserDTO.class))
                .collect(Collectors.toList());
        return Result.ok(userDTOS);
    }

    @Override
    public Result queryFans(Long userId, Integer current) {
        if (userId == null || userId <= 0L) {
            return Result.fail("用户id不能为空");
        }
        int safeCurrent = current == null || current < 1 ? 1 : current;
        Page<Follow> page = page(
                new Page<>(safeCurrent, SystemConstants.MAX_PAGE_SIZE),
                new QueryWrapper<Follow>()
                        .eq("follow_user_id", userId)
                        .orderByDesc("create_time")
                        .orderByDesc("id")
        );
        return mapFollowPageToUsers(page, Follow::getUserId);
    }

    @Override
    public Result queryFollowees(Long userId, Integer current) {
        if (userId == null || userId <= 0L) {
            return Result.fail("用户id不能为空");
        }
        int safeCurrent = current == null || current < 1 ? 1 : current;
        Page<Follow> page = page(
                new Page<>(safeCurrent, SystemConstants.MAX_PAGE_SIZE),
                new QueryWrapper<Follow>()
                        .eq("user_id", userId)
                        .orderByDesc("create_time")
                        .orderByDesc("id")
        );
        return mapFollowPageToUsers(page, Follow::getFollowUserId);
    }

    private Result mapFollowPageToUsers(Page<Follow> page, Function<Follow, Long> idExtractor) {
        List<Follow> records = page == null || page.getRecords() == null
                ? Collections.emptyList()
                : page.getRecords();
        long total = page == null ? 0L : page.getTotal();
        if (records.isEmpty()) {
            return Result.ok(Collections.emptyList(), total);
        }
        List<Long> ids = records.stream()
                .filter(Objects::nonNull)
                .map(idExtractor)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (ids.isEmpty()) {
            return Result.ok(Collections.emptyList(), total);
        }
        List<User> users = userService.listByIds(ids);
        if (users == null || users.isEmpty()) {
            return Result.ok(Collections.emptyList(), total);
        }
        Map<Long, User> userMap = users.stream()
                .filter(Objects::nonNull)
                .filter(u -> u.getId() != null)
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
        List<UserDTO> ordered = new ArrayList<>(ids.size());
        for (Long id : ids) {
            User u = userMap.get(id);
            if (u != null) {
                ordered.add(BeanUtil.copyProperties(u, UserDTO.class));
            }
        }
        return Result.ok(ordered, total);
    }

    private void adjustFollowCountersInTx(Long userId, Long followUserId, boolean increment) {
        if (userInfoMapper == null) {
            return;
        }
        if (increment) {
            incrementUserInfoCounter(userId, "followee");
            incrementUserInfoCounter(followUserId, "fans");
        } else {
            decrementUserInfoCounter(userId, "followee");
            decrementUserInfoCounter(followUserId, "fans");
        }
    }

    private void incrementUserInfoCounter(Long targetUserId, String column) {
        int updated = userInfoMapper.update(null, new UpdateWrapper<UserInfo>()
                .setSql(column + " = IFNULL(" + column + ", 0) + 1")
                .eq("user_id", targetUserId));
        if (updated == 0) {
            UserInfo created = new UserInfo();
            created.setUserId(targetUserId);
            created.setCity("");
            created.setIntroduce("");
            created.setFans("fans".equals(column) ? 1 : 0);
            created.setFollowee("followee".equals(column) ? 1 : 0);
            created.setCredits(0);
            created.setLevel(false);
            try {
                userInfoMapper.insert(created);
            } catch (DuplicateKeyException ignored) {
                userInfoMapper.update(null, new UpdateWrapper<UserInfo>()
                        .setSql(column + " = IFNULL(" + column + ", 0) + 1")
                        .eq("user_id", targetUserId));
            }
        }
    }

    private void decrementUserInfoCounter(Long targetUserId, String column) {
        userInfoMapper.update(null, new UpdateWrapper<UserInfo>()
                .setSql(column + " = CASE WHEN " + column + " IS NOT NULL AND " + column
                        + " > 0 THEN " + column + " - 1 ELSE 0 END")
                .eq("user_id", targetUserId));
    }

    boolean ensureFollowSetLoaded(Long userId) {
        String key = RedisConstants.FOLLOWS_KEY + userId;
        if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(key))) {
            return true;
        }

        String lockKey = RedisConstants.LOCK_FOLLOW_KEY + userId;
        RLock lock = redissonClient.getLock(lockKey);
        boolean locked = false;
        try {
            locked = lock.tryLock(LOCK_WAIT_MILLIS, TimeUnit.MILLISECONDS);
            if (!locked) {
                log.warn("加载关注集合缓存获取分布式锁超时, userId={}, lockKey={}", userId, lockKey);
                return false;
            }
            if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(key))) {
                return true;
            }

            List<Follow> follows = list(new QueryWrapper<Follow>()
                    .select("follow_user_id")
                    .eq("user_id", userId));
            List<String> followIds = follows == null ? Collections.emptyList() : follows.stream()
                    .filter(Objects::nonNull)
                    .map(Follow::getFollowUserId)
                    .filter(Objects::nonNull)
                    .map(String::valueOf)
                    .distinct()
                    .collect(Collectors.toList());

            if (followIds.isEmpty()) {
                stringRedisTemplate.opsForSet().add(key, EMPTY_FOLLOW_SENTINEL);
                stringRedisTemplate.expire(key, nullCacheTtlSeconds(), TimeUnit.SECONDS);
            } else {
                stringRedisTemplate.opsForSet().add(key, followIds.toArray(new String[0]));
                stringRedisTemplate.expire(key, followCacheTtlSeconds(), TimeUnit.SECONDS);
            }
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("加载关注集合缓存等待分布式锁被中断, userId={}, lockKey={}", userId, lockKey, e);
            return false;
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private void syncFollowCacheAfterFollow(Long userId, Long followUserId) {
        String key = RedisConstants.FOLLOWS_KEY + userId;
        try {
            // 未加载到缓存时不执行 SADD，避免构造只含单条记录的残缺半量集合
            if (!Boolean.TRUE.equals(stringRedisTemplate.hasKey(key))) {
                return;
            }
            stringRedisTemplate.opsForSet().remove(key, EMPTY_FOLLOW_SENTINEL);
            stringRedisTemplate.opsForSet().add(key, followUserId.toString());
            stringRedisTemplate.expire(key, followCacheTtlSeconds(), TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("事务提交后同步关注缓存失败，尝试删除缓存兜底, userId={}, followUserId={}, key={}",
                    userId, followUserId, key, e);
            deleteKeySafely(key);
        }
    }

    private void syncFollowCacheAfterUnfollow(Long userId, Long followUserId) {
        String key = RedisConstants.FOLLOWS_KEY + userId;
        try {
            if (!Boolean.TRUE.equals(stringRedisTemplate.hasKey(key))) {
                return;
            }
            stringRedisTemplate.opsForSet().remove(key, followUserId.toString());
            Long size = stringRedisTemplate.opsForSet().size(key);
            if (size == null || size <= 0L) {
                stringRedisTemplate.opsForSet().add(key, EMPTY_FOLLOW_SENTINEL);
                stringRedisTemplate.expire(key, nullCacheTtlSeconds(), TimeUnit.SECONDS);
            } else {
                stringRedisTemplate.expire(key, followCacheTtlSeconds(), TimeUnit.SECONDS);
            }
        } catch (Exception e) {
            log.warn("事务提交后同步取关缓存失败，尝试删除缓存兜底, userId={}, followUserId={}, key={}",
                    userId, followUserId, key, e);
            deleteKeySafely(key);
        }
    }

    private void removeAuthorBlogsFromFeedSafely(Long userId, List<String> blogIdStrings) {
        if (blogIdStrings == null || blogIdStrings.isEmpty()) {
            return;
        }
        String feedKey = RedisConstants.FEED_KEY + userId;
        for (int start = 0; start < blogIdStrings.size(); start += FEED_REMOVE_BATCH_SIZE) {
            int end = Math.min(start + FEED_REMOVE_BATCH_SIZE, blogIdStrings.size());
            Object[] members = blogIdStrings.subList(start, end).toArray(new Object[0]);
            try {
                stringRedisTemplate.opsForZSet().remove(feedKey, members);
            } catch (Exception e) {
                log.warn("事务提交后清理取关作者收件箱笔记失败, userId={}, feedKey={}, batchStart={}, batchSize={}",
                        userId, feedKey, start, members.length, e);
            }
        }
    }

    private void deleteKeySafely(String key) {
        try {
            stringRedisTemplate.delete(key);
        } catch (Exception e) {
            log.warn("兜底删除关注缓存失败, key={}", key, e);
        }
    }

    private long followCacheTtlSeconds() {
        return TimeUnit.MINUTES.toSeconds(RedisConstants.FOLLOWS_TTL)
                + randomJitterSeconds(RedisConstants.CACHE_TTL_JITTER_MAX_SECONDS);
    }

    private long nullCacheTtlSeconds() {
        return TimeUnit.MINUTES.toSeconds(RedisConstants.CACHE_NULL_TTL)
                + randomJitterSeconds(RedisConstants.CACHE_NULL_JITTER_MAX_SECONDS);
    }

    private long randomJitterSeconds(long maxJitterSeconds) {
        if (maxJitterSeconds <= 0) {
            return 0L;
        }
        return ThreadLocalRandom.current().nextLong(maxJitterSeconds + 1);
    }

    private IFollowService currentProxy() {
        try {
            return (IFollowService) AopContext.currentProxy();
        } catch (IllegalStateException e) {
            return this;
        }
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
