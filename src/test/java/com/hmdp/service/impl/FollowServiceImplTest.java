package com.hmdp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Follow;
import com.hmdp.entity.User;
import com.hmdp.mapper.BlogMapper;
import com.hmdp.mapper.FollowMapper;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FollowServiceImplTest {

    private FollowMapper followMapper;
    private BlogMapper blogMapper;
    private IUserService userService;
    private StringRedisTemplate stringRedisTemplate;
    private SetOperations<String, String> setOperations;
    private ZSetOperations<String, String> zSetOperations;
    private RedissonClient redissonClient;
    private RLock lock;
    private FollowServiceImpl followService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        followMapper = mock(FollowMapper.class);
        blogMapper = mock(BlogMapper.class);
        userService = mock(IUserService.class);
        stringRedisTemplate = mock(StringRedisTemplate.class);
        setOperations = mock(SetOperations.class);
        zSetOperations = mock(ZSetOperations.class);
        redissonClient = mock(RedissonClient.class);
        lock = mock(RLock.class);

        when(stringRedisTemplate.opsForSet()).thenReturn(setOperations);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(redissonClient.getLock(anyString())).thenReturn(lock);

        followService = new FollowServiceImpl();
        ReflectionTestUtils.setField(followService, "baseMapper", followMapper);
        ReflectionTestUtils.setField(followService, "blogMapper", blogMapper);
        ReflectionTestUtils.setField(followService, "userService", userService);
        ReflectionTestUtils.setField(followService, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(followService, "redissonClient", redissonClient);
    }

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void followRejectsSelfFollowWithoutLockOrDbWrite() {
        loginAs(10L);

        Result result = followService.follow(10L, true);

        assertFalse(result.getSuccess());
        assertEquals("不能关注自己", result.getErrorMsg());
        verify(redissonClient, never()).getLock(anyString());
        verify(followMapper, never()).insert(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void followIsIdempotentWhenAlreadyFollowing() throws Exception {
        loginAs(1L);
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(followMapper.selectCount(any(QueryWrapper.class))).thenReturn(1);

        Result result = followService.follow(2L, true);

        assertTrue(result.getSuccess());
        verify(followMapper, never()).insert(any());
        verify(setOperations, never()).add(anyString(), any());
        verify(redissonClient).getLock(RedisConstants.LOCK_FOLLOW_KEY + 1L);
        verify(lock).unlock();
    }

    @Test
    @SuppressWarnings("unchecked")
    void followSkipsRedisSaddWhenCacheNotLoadedToAvoidPartialSet() throws Exception {
        loginAs(1L);
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(followMapper.selectCount(any(QueryWrapper.class))).thenReturn(0);
        when(followMapper.insert(any(Follow.class))).thenReturn(1);
        when(stringRedisTemplate.hasKey(RedisConstants.FOLLOWS_KEY + 1L)).thenReturn(false);

        TransactionSynchronizationManager.initSynchronization();
        Result result = followService.follow(2L, true);

        assertTrue(result.getSuccess());
        verify(followMapper, times(1)).insert(any(Follow.class));

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }
        // 缓存未加载时绝不执行 SADD，避免生成只包含单条记录的残缺半量集合
        verify(setOperations, never()).add(anyString(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void followIncrementallyUpdatesLoadedCacheAndClearsEmptySentinel() throws Exception {
        loginAs(1L);
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(followMapper.selectCount(any(QueryWrapper.class))).thenReturn(0);
        when(followMapper.insert(any(Follow.class))).thenReturn(1);
        when(stringRedisTemplate.hasKey(RedisConstants.FOLLOWS_KEY + 1L)).thenReturn(true);

        TransactionSynchronizationManager.initSynchronization();
        Result result = followService.follow(2L, true);
        assertTrue(result.getSuccess());

        verify(setOperations, never()).add(anyString(), any());
        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }

        verify(setOperations).remove(RedisConstants.FOLLOWS_KEY + 1L, FollowServiceImpl.EMPTY_FOLLOW_SENTINEL);
        verify(setOperations).add(RedisConstants.FOLLOWS_KEY + 1L, "2");
        ArgumentCaptor<Long> ttlCaptor = ArgumentCaptor.forClass(Long.class);
        verify(stringRedisTemplate).expire(eq(RedisConstants.FOLLOWS_KEY + 1L), ttlCaptor.capture(), eq(TimeUnit.SECONDS));
        assertTrue(ttlCaptor.getValue() >= 1800L && ttlCaptor.getValue() <= 2100L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void unfollowCleansFeedInboxAndRestoresEmptySentinelAfterCommit() throws Exception {
        loginAs(1L);
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        // 1. 未关注时取关：幂等返回，不查 blog 表
        when(followMapper.delete(any(QueryWrapper.class))).thenReturn(0);
        Result noop = followService.follow(2L, false);
        assertTrue(noop.getSuccess());
        verify(blogMapper, never()).selectList(any());

        // 2. 已关注时取关：事务提交后同步清理 follows 集合（空集回填哨兵）与 feed 收件箱
        when(followMapper.delete(any(QueryWrapper.class))).thenReturn(1);
        Blog b1 = new Blog();
        b1.setId(101L);
        Blog b2 = new Blog();
        b2.setId(102L);
        when(blogMapper.selectList(any(QueryWrapper.class))).thenReturn(Arrays.asList(b1, b2));
        when(stringRedisTemplate.hasKey(RedisConstants.FOLLOWS_KEY + 1L)).thenReturn(true);
        when(setOperations.size(RedisConstants.FOLLOWS_KEY + 1L)).thenReturn(0L);

        TransactionSynchronizationManager.initSynchronization();
        Result result = followService.follow(2L, false);
        assertTrue(result.getSuccess());

        // 提交前不操作 Redis
        verify(zSetOperations, never()).remove(anyString(), any());

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }

        verify(setOperations).remove(RedisConstants.FOLLOWS_KEY + 1L, "2");
        verify(setOperations).add(RedisConstants.FOLLOWS_KEY + 1L, FollowServiceImpl.EMPTY_FOLLOW_SENTINEL);
        ArgumentCaptor<Long> nullTtlCaptor = ArgumentCaptor.forClass(Long.class);
        verify(stringRedisTemplate).expire(eq(RedisConstants.FOLLOWS_KEY + 1L), nullTtlCaptor.capture(), eq(TimeUnit.SECONDS));
        assertTrue(nullTtlCaptor.getValue() >= 120L && nullTtlCaptor.getValue() <= 180L);
        verify(zSetOperations).remove(RedisConstants.FEED_KEY + 1L, new Object[]{"101", "102"});
    }

    @Test
    @SuppressWarnings("unchecked")
    void commonFollowLazyLoadsBothSetsAndFiltersEmptySentinel() throws Exception {
        loginAs(1L);
        when(stringRedisTemplate.hasKey(RedisConstants.FOLLOWS_KEY + 1L)).thenReturn(false);
        when(stringRedisTemplate.hasKey(RedisConstants.FOLLOWS_KEY + 2L)).thenReturn(false);
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        when(followMapper.selectList(any(QueryWrapper.class)))
                .thenReturn(Arrays.asList(buildFollow(1L, 20L), buildFollow(1L, 30L)))
                .thenReturn(Arrays.asList(buildFollow(2L, 30L), buildFollow(2L, 40L)));

        when(setOperations.intersect(RedisConstants.FOLLOWS_KEY + 1L, RedisConstants.FOLLOWS_KEY + 2L))
                .thenReturn(new LinkedHashSet<>(Arrays.asList("30", FollowServiceImpl.EMPTY_FOLLOW_SENTINEL)));

        User commonUser = new User();
        commonUser.setId(30L);
        commonUser.setNickName("共同好友30");
        commonUser.setIcon("/30.png");
        when(userService.listByIds(Collections.singletonList(30L)))
                .thenReturn(Collections.singletonList(commonUser));

        Result result = followService.commonFollow(2L);

        assertTrue(result.getSuccess());
        List<UserDTO> list = (List<UserDTO>) result.getData();
        assertEquals(1, list.size());
        assertEquals(30L, list.get(0).getId());
        assertEquals("共同好友30", list.get(0).getNickName());
        verify(setOperations).add(RedisConstants.FOLLOWS_KEY + 1L, new String[]{"20", "30"});
        verify(setOperations).add(RedisConstants.FOLLOWS_KEY + 2L, new String[]{"30", "40"});
        verify(lock, times(2)).unlock();
    }

    @Test
    @SuppressWarnings("unchecked")
    void commonFollowWritesEmptySentinelOnColdStartAndReturnsEmptyList() throws Exception {
        loginAs(1L);
        when(stringRedisTemplate.hasKey(RedisConstants.FOLLOWS_KEY + 1L)).thenReturn(false);
        when(stringRedisTemplate.hasKey(RedisConstants.FOLLOWS_KEY + 2L)).thenReturn(true);
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(followMapper.selectList(any(QueryWrapper.class))).thenReturn(Collections.emptyList());
        when(setOperations.intersect(RedisConstants.FOLLOWS_KEY + 1L, RedisConstants.FOLLOWS_KEY + 2L))
                .thenReturn(Collections.singleton(FollowServiceImpl.EMPTY_FOLLOW_SENTINEL));

        Result result = followService.commonFollow(2L);

        assertTrue(result.getSuccess());
        List<UserDTO> list = (List<UserDTO>) result.getData();
        assertTrue(list.isEmpty());
        verify(setOperations).add(RedisConstants.FOLLOWS_KEY + 1L, FollowServiceImpl.EMPTY_FOLLOW_SENTINEL);
        verify(userService, never()).listByIds(any(Collection.class));
    }

    @Test
    void commonFollowReturnsBusyWhenLazyLoadLockTimeout() throws Exception {
        loginAs(1L);
        when(stringRedisTemplate.hasKey(RedisConstants.FOLLOWS_KEY + 1L)).thenReturn(false);
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(false);

        Result result = followService.commonFollow(2L);

        assertFalse(result.getSuccess());
        assertEquals("系统繁忙，请稍后重试", result.getErrorMsg());
        verify(lock, never()).unlock();
    }

    private void loginAs(Long userId) {
        UserDTO user = new UserDTO();
        user.setId(userId);
        user.setNickName("user_" + userId);
        UserHolder.saveUser(user);
    }

    private Follow buildFollow(Long userId, Long followUserId) {
        Follow follow = new Follow();
        follow.setUserId(userId);
        follow.setFollowUserId(followUserId);
        return follow;
    }
}
