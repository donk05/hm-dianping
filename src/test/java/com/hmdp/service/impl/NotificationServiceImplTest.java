package com.hmdp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Notification;
import com.hmdp.entity.User;
import com.hmdp.mapper.BlogMapper;
import com.hmdp.mapper.NotificationMapper;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationServiceImplTest {

    private NotificationServiceImpl service;
    private NotificationMapper notificationMapper;
    private StringRedisTemplate stringRedisTemplate;
    private ValueOperations<String, String> valueOperations;
    private IUserService userService;
    private BlogMapper blogMapper;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        notificationMapper = mock(NotificationMapper.class);
        stringRedisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        userService = mock(IUserService.class);
        blogMapper = mock(BlogMapper.class);

        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);

        service = spy(new NotificationServiceImpl());
        ReflectionTestUtils.setField(service, "baseMapper", notificationMapper);
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "blogMapper", blogMapper);

        UserDTO loginUser = new UserDTO();
        loginUser.setId(1L);
        loginUser.setNickName("林知夏");
        UserHolder.saveUser(loginUser);
    }

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

    @Test
    void recordNotification_shouldSaveAndIncrementCachedUnreadCount() {
        Notification n = new Notification()
                .setUserId(1L)
                .setActorId(2L)
                .setType(Notification.TYPE_LIKE)
                .setTargetType(Notification.TARGET_BLOG)
                .setTargetId(10L)
                .setContent("好店分享");
        doReturn(true).when(service).save(any(Notification.class));
        when(stringRedisTemplate.hasKey(RedisConstants.NOTIFICATION_UNREAD_KEY + 1L)).thenReturn(true);

        service.recordNotification(n);

        verify(service, times(1)).save(n);
        verify(valueOperations, times(1)).increment(RedisConstants.NOTIFICATION_UNREAD_KEY + 1L, 1L);
        verify(stringRedisTemplate, times(1)).expire(
                RedisConstants.NOTIFICATION_UNREAD_KEY + 1L,
                RedisConstants.NOTIFICATION_UNREAD_TTL,
                TimeUnit.MINUTES
        );
    }

    @Test
    void queryUnreadCount_shouldReturnCachedValueOnHit() {
        when(valueOperations.get(RedisConstants.NOTIFICATION_UNREAD_KEY + 1L)).thenReturn("6");

        Result result = service.queryUnreadCount();
        assertTrue(result.getSuccess());
        assertEquals(6L, result.getData());
        verify(notificationMapper, never()).selectCount(any());
    }

    @Test
    void queryUnreadCount_shouldFallbackToDatabaseAndWriteCache() {
        when(valueOperations.get(RedisConstants.NOTIFICATION_UNREAD_KEY + 1L)).thenReturn(null);
        when(notificationMapper.selectCount(any(QueryWrapper.class))).thenReturn(4);

        Result result = service.queryUnreadCount();
        assertTrue(result.getSuccess());
        assertEquals(4L, result.getData());
        verify(valueOperations, times(1)).set(
                RedisConstants.NOTIFICATION_UNREAD_KEY + 1L,
                "4",
                RedisConstants.NOTIFICATION_UNREAD_TTL,
                TimeUnit.MINUTES
        );
    }

    @SuppressWarnings("unchecked")
    @Test
    void queryNotifications_shouldBatchEnrichActorsAndBlogs() {
        Notification item = new Notification()
                .setId(100L)
                .setUserId(1L)
                .setActorId(2L)
                .setType(Notification.TYPE_COMMENT)
                .setTargetType(Notification.TARGET_BLOG)
                .setTargetId(20L)
                .setContent("这杯瑰夏好喝！")
                .setIsRead(0)
                .setCreateTime(LocalDateTime.now());
        Page<Notification> mockPage = new Page<>(1, 10, 1);
        mockPage.setRecords(Collections.singletonList(item));
        doReturn(mockPage).when(service).page(any(Page.class), any(QueryWrapper.class));

        User actor = new User();
        actor.setId(2L);
        actor.setNickName("周予安");
        actor.setIcon("/imgs/seed/avatars/avatar-2.svg");
        when(userService.listByIds(anyCollection())).thenReturn(Collections.singletonList(actor));

        Blog blog = new Blog();
        blog.setId(20L);
        blog.setTitle("北山街梧桐露台的早午餐时光");
        blog.setImages("/imgs/seed/photos/westlake-brunch-terrace.webp,/imgs/seed/photos/osmanthus-coldbrew.webp");
        when(blogMapper.selectBatchIds(anyCollection())).thenReturn(Collections.singletonList(blog));

        Result result = service.queryNotifications(1, Notification.TYPE_COMMENT);
        assertTrue(result.getSuccess());
        assertEquals(1L, result.getTotal());
        List<Notification> records = (List<Notification>) result.getData();
        assertEquals(1, records.size());
        assertEquals("周予安", records.get(0).getActorNickName());
        assertEquals("北山街梧桐露台的早午餐时光", records.get(0).getTargetTitle());
        assertEquals("/imgs/seed/photos/westlake-brunch-terrace.webp", records.get(0).getTargetCover());
    }

    @SuppressWarnings("unchecked")
    @Test
    void markReadAndMarkAllRead_shouldUpdateAndRefreshUnreadCache() {
        doReturn(true).when(service).update(any(UpdateWrapper.class));

        Result single = service.markRead(100L);
        assertTrue(single.getSuccess());
        verify(stringRedisTemplate, times(1)).delete(RedisConstants.NOTIFICATION_UNREAD_KEY + 1L);

        Result all = service.markAllRead();
        assertTrue(all.getSuccess());
        verify(valueOperations, times(1)).set(
                RedisConstants.NOTIFICATION_UNREAD_KEY + 1L,
                "0",
                RedisConstants.NOTIFICATION_UNREAD_TTL,
                TimeUnit.MINUTES
        );
    }
}
