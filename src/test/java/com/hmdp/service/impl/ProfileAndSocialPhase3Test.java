package com.hmdp.service.impl;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.controller.UploadController;
import com.hmdp.dto.CreatorDashboardDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.SignStatusDTO;
import com.hmdp.dto.UserDTO;
import com.hmdp.dto.UserProfileFormDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Follow;
import com.hmdp.entity.User;
import com.hmdp.entity.UserInfo;
import com.hmdp.mapper.BlogMapper;
import com.hmdp.mapper.FollowMapper;
import com.hmdp.mapper.UserInfoMapper;
import com.hmdp.mapper.UserMapper;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.HyperLogLogOperations;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ProfileAndSocialPhase3Test {

    @TempDir
    Path tempDir;

    private UserMapper userMapper;
    private UserInfoMapper userInfoMapper;
    private BlogMapper blogMapper;
    private StringRedisTemplate stringRedisTemplate;
    private ValueOperations<String, String> valueOperations;
    private HashOperations<String, Object, Object> hashOperations;
    private HyperLogLogOperations<String, String> hllOperations;
    private UserServiceImpl userService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        userMapper = mock(UserMapper.class);
        userInfoMapper = mock(UserInfoMapper.class);
        blogMapper = mock(BlogMapper.class);
        stringRedisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        hashOperations = mock(HashOperations.class);
        hllOperations = mock(HyperLogLogOperations.class);

        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(stringRedisTemplate.opsForHyperLogLog()).thenReturn(hllOperations);

        LocalDateTime fixedNow = LocalDateTime.of(2026, 12, 10, 12, 0, 0);
        userService = new UserServiceImpl() {
            @Override
            protected LocalDateTime currentDateTime() {
                return fixedNow;
            }
        };
        ReflectionTestUtils.setField(userService, "baseMapper", userMapper);
        ReflectionTestUtils.setField(userService, "userInfoMapper", userInfoMapper);
        ReflectionTestUtils.setField(userService, "blogMapper", blogMapper);
        ReflectionTestUtils.setField(userService, "stringRedisTemplate", stringRedisTemplate);
    }

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

    @Test
    @SuppressWarnings("unchecked")
    void updateProfile_updatesUserAndUserInfoAndSyncsRedisTokenHash() {
        UserDTO current = new UserDTO();
        current.setId(15L);
        current.setNickName("旧昵称");
        UserHolder.saveUser(current);

        when(userInfoMapper.selectById(15L)).thenReturn(new UserInfo().setUserId(15L));
        when(userMapper.selectById(15L)).thenReturn(new User().setId(15L).setNickName("城隅编辑").setIcon("/avatars/a.png"));

        UserProfileFormDTO form = new UserProfileFormDTO();
        form.setNickName("  城隅编辑  ");
        form.setCity("杭州");
        form.setIntroduce("热爱独立咖啡与书店");
        form.setGender(false);
        form.setBirthday(LocalDate.of(1998, 5, 20));

        Result res = userService.updateProfile(form, "tok-999");
        assertTrue(res.getSuccess());
        UserDTO updated = (UserDTO) res.getData();
        assertEquals("城隅编辑", updated.getNickName());

        verify(userMapper).update(isNull(), any(UpdateWrapper.class));
        verify(userInfoMapper).update(isNull(), any(UpdateWrapper.class));
        verify(hashOperations, atLeastOnce()).put(RedisConstants.LOGIN_USER_KEY + "tok-999", "nickName", "城隅编辑");
    }

    @Test
    @SuppressWarnings("unchecked")
    void sign_awardsCreditsIdempotentlyOnFirstSignAndStatusReturnsSignedDays() {
        UserDTO current = new UserDTO();
        current.setId(20L);
        UserHolder.saveUser(current);

        // First sign today (previous bit = false) -> +10 credits
        when(valueOperations.setBit("sign:20:202612", 9, true)).thenReturn(false, true);
        when(userInfoMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);

        Result first = userService.sign();
        assertTrue(first.getSuccess());
        Map<String, Object> firstData = (Map<String, Object>) first.getData();
        assertEquals(true, firstData.get("firstSignToday"));
        assertEquals(10, firstData.get("creditsEarned"));
        verify(userInfoMapper, times(1)).update(isNull(), any(UpdateWrapper.class));

        // Repeat sign today (previous bit = true) -> 0 credits, no second DB update
        Result second = userService.sign();
        assertTrue(second.getSuccess());
        Map<String, Object> secondData = (Map<String, Object>) second.getData();
        assertEquals(false, secondData.get("firstSignToday"));
        assertEquals(0, secondData.get("creditsEarned"));
        verify(userInfoMapper, times(1)).update(isNull(), any(UpdateWrapper.class));

        // Sign status returns exact signedDays list
        when(valueOperations.bitField(eq("sign:20:202612"), any(BitFieldSubCommands.class)))
                .thenReturn(Collections.singletonList(0b1010010111L));
        SignStatusDTO status = (SignStatusDTO) userService.signStatus().getData();
        assertEquals(2026, status.getYear());
        assertEquals(12, status.getMonth());
        assertEquals(31, status.getDaysInMonth());
        assertEquals(Arrays.asList(1, 3, 6, 8, 9, 10), status.getSignedDays());
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryCreatorDashboard_aggregatesBlogsHllUvCreditsAndSignStats() {
        UserDTO current = new UserDTO();
        current.setId(21L);
        UserHolder.saveUser(current);

        Blog b1 = new Blog().setId(101L).setLiked(10).setFavorites(3).setViews(50);
        Blog b2 = new Blog().setId(102L).setLiked(25).setFavorites(7).setViews(80);
        when(blogMapper.selectList(any(QueryWrapper.class))).thenReturn(Arrays.asList(b1, b2));
        when(hllOperations.size(RedisConstants.UV_BLOG_KEY + 101L)).thenReturn(12L);
        when(hllOperations.size(RedisConstants.UV_BLOG_KEY + 102L)).thenReturn(8L);
        when(userInfoMapper.selectById(21L))
                .thenReturn(new UserInfo().setUserId(21L).setCredits(120).setFans(18).setFollowee(9));
        when(valueOperations.bitField(eq("sign:21:202612"), any(BitFieldSubCommands.class)))
                .thenReturn(Collections.singletonList(0b111L));

        Result res = userService.queryCreatorDashboard();
        assertTrue(res.getSuccess());
        CreatorDashboardDTO dto = (CreatorDashboardDTO) res.getData();
        assertEquals(2, dto.getBlogCount());
        assertEquals(35L, dto.getTotalLikes());
        assertEquals(10L, dto.getTotalFavorites());
        assertEquals(150L, dto.getTotalViews());
        assertEquals(120, dto.getCredits());
        assertEquals(18, dto.getFans());
        assertEquals(9, dto.getFollowee());
        assertEquals(3, dto.getConsecutiveSignDays());
        assertEquals(3, dto.getMonthSignDays());
    }

    @Test
    void uploadAvatar_savesFileSafelyAndSyncsUserService() {
        UserDTO current = new UserDTO();
        current.setId(33L);
        UserHolder.saveUser(current);

        IUserService mockUserService = mock(IUserService.class);
        UploadController controller = new UploadController(tempDir.toString());
        ReflectionTestUtils.setField(controller, "userService", mockUserService);

        MockMultipartFile file = new MockMultipartFile(
                "file", "avatar.webp", "image/webp", "fake-webp-bytes".getBytes(StandardCharsets.UTF_8));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("authorization", "tok-avatar");

        Result res = controller.uploadAvatar(file, request);
        assertTrue(res.getSuccess());
        String path = (String) res.getData();
        assertTrue(path.startsWith("/avatars/33_"));
        assertTrue(path.endsWith(".webp"));
        assertTrue(Files.isRegularFile(tempDir.resolve(path.substring(1))));
        verify(mockUserService).updateAvatar(path, "tok-avatar");
    }

    @Test
    @SuppressWarnings("unchecked")
    void followService_maintainsFansFolloweeCountersAndPaginatesLists() throws Exception {
        FollowMapper followMapper = mock(FollowMapper.class);
        IUserService mockUserService = mock(IUserService.class);
        RedissonClient redissonClient = mock(RedissonClient.class);
        RLock lock = mock(RLock.class);
        SetOperations<String, String> setOps = mock(SetOperations.class);
        ZSetOperations<String, String> zSetOps = mock(ZSetOperations.class);

        when(stringRedisTemplate.opsForSet()).thenReturn(setOps);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOps);
        when(redissonClient.getLock(anyString())).thenReturn(lock);
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        FollowServiceImpl followService = new FollowServiceImpl();
        ReflectionTestUtils.setField(followService, "baseMapper", followMapper);
        ReflectionTestUtils.setField(followService, "blogMapper", blogMapper);
        ReflectionTestUtils.setField(followService, "userInfoMapper", userInfoMapper);
        ReflectionTestUtils.setField(followService, "userService", mockUserService);
        ReflectionTestUtils.setField(followService, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(followService, "redissonClient", redissonClient);

        UserDTO current = new UserDTO();
        current.setId(1L);
        UserHolder.saveUser(current);

        when(followMapper.selectCount(any(QueryWrapper.class))).thenReturn(0);
        when(followMapper.insert(any(Follow.class))).thenReturn(1);
        when(userInfoMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);

        assertTrue(followService.follow(2L, true).getSuccess());
        verify(userInfoMapper, times(2)).update(isNull(), any(UpdateWrapper.class));

        Page<Follow> fansPage = new Page<>(1, 10);
        fansPage.setTotal(1);
        Follow f = new Follow();
        f.setUserId(1L);
        f.setFollowUserId(2L);
        fansPage.setRecords(Collections.singletonList(f));
        when(followMapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenReturn(fansPage);
        when(mockUserService.listByIds(Collections.singletonList(1L)))
                .thenReturn(Collections.singletonList(new User().setId(1L).setNickName("粉丝一号")));

        Result fansRes = followService.queryFans(2L, 1);
        assertTrue(fansRes.getSuccess());
        assertEquals(1L, fansRes.getTotal());
        List<UserDTO> fans = (List<UserDTO>) fansRes.getData();
        assertEquals("粉丝一号", fans.get(0).getNickName());
    }

    @Test
    void userInfoEntity_mustUseInputIdTypeForNonAutoUserIdAndInsertNewRow() throws Exception {
        TableId tableId = UserInfo.class.getDeclaredField("userId").getAnnotation(TableId.class);
        assertNotNull(tableId);
        assertEquals("user_id", tableId.value());
        assertEquals(IdType.INPUT, tableId.type());

        UserDTO newUser = new UserDTO();
        newUser.setId(1014L);
        newUser.setNickName("user_new");
        UserHolder.saveUser(newUser);

        when(userInfoMapper.selectById(1014L)).thenReturn(null);
        when(userMapper.selectById(1014L)).thenReturn(new User().setId(1014L).setNickName("新注册用户").setIcon(""));

        UserProfileFormDTO form = new UserProfileFormDTO();
        form.setNickName("新注册用户");
        form.setIntroduce("喜欢品茶");
        form.setGender(true);

        Result res = userService.updateProfile(form, "tok-1014");
        assertTrue(res.getSuccess());
        verify(userInfoMapper, times(1)).insert(argThat(info ->
                info != null && Long.valueOf(1014L).equals(info.getUserId()) && "喜欢品茶".equals(info.getIntroduce())
        ));
    }
}
