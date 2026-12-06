package com.hmdp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.hmdp.dto.Result;
import com.hmdp.dto.SignStatusDTO;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.UserSign;
import com.hmdp.mapper.UserInfoMapper;
import com.hmdp.mapper.UserMapper;
import com.hmdp.mapper.UserSignMapper;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserSignPersistenceTest {

    private UserMapper userMapper;
    private UserInfoMapper userInfoMapper;
    private UserSignMapper userSignMapper;
    private StringRedisTemplate stringRedisTemplate;
    private ValueOperations<String, String> valueOperations;
    private UserServiceImpl userService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        userMapper = mock(UserMapper.class);
        userInfoMapper = mock(UserInfoMapper.class);
        userSignMapper = mock(UserSignMapper.class);
        stringRedisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);

        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);

        LocalDateTime fixedNow = LocalDateTime.of(2026, 12, 10, 9, 30, 0);
        userService = new UserServiceImpl() {
            @Override
            protected LocalDateTime currentDateTime() {
                return fixedNow;
            }
        };
        ReflectionTestUtils.setField(userService, "baseMapper", userMapper);
        ReflectionTestUtils.setField(userService, "userInfoMapper", userInfoMapper);
        ReflectionTestUtils.setField(userService, "userSignMapper", userSignMapper);
        ReflectionTestUtils.setField(userService, "stringRedisTemplate", stringRedisTemplate);

        UserDTO user = new UserDTO();
        user.setId(1014L);
        user.setNickName("林知夏");
        UserHolder.saveUser(user);
    }

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

    @Test
    @SuppressWarnings("unchecked")
    void sign_persistsToDbPreventsDuplicateCreditsAfterFlushAndRebuildsWholeMonth() {
        String key = "sign:1014:202612";
        // Simulate Redis FLUSHDB before today's sign-in: key does not exist in Redis, DB has yesterday (Dec 9) + today (Dec 10)
        when(stringRedisTemplate.hasKey(key)).thenReturn(false, true);
        when(userSignMapper.insert(any(UserSign.class)))
                .thenReturn(1)
                .thenThrow(new DuplicateKeyException("uk_user_sign_user_date"));
        when(userInfoMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);
        when(userSignMapper.selectList(any(QueryWrapper.class))).thenReturn(Arrays.asList(
                new UserSign().setUserId(1014L).setSignDate(LocalDate.of(2026, 12, 9)),
                new UserSign().setUserId(1014L).setSignDate(LocalDate.of(2026, 12, 10))
        ));

        Result first = userService.sign();
        assertTrue(first.getSuccess());
        Map<String, Object> firstData = (Map<String, Object>) first.getData();
        assertEquals(true, firstData.get("firstSignToday"));
        assertEquals(10, firstData.get("creditsEarned"));
        verify(userInfoMapper, times(1)).update(isNull(), any(UpdateWrapper.class));
        // Both Dec 9 (offset 8) and Dec 10 (offset 9) restored — prevents half-filled BitMap after FLUSHDB
        verify(valueOperations).setBit(key, 8, true);
        verify(valueOperations).setBit(key, 9, true);
        verify(stringRedisTemplate).expire(key, RedisConstants.USER_SIGN_TTL_DAYS, TimeUnit.DAYS);

        // Second sign-in on same day (even if Redis were cleared again): DB unique key blocks duplicate credits
        Result second = userService.sign();
        assertTrue(second.getSuccess());
        Map<String, Object> secondData = (Map<String, Object>) second.getData();
        assertEquals(false, secondData.get("firstSignToday"));
        assertEquals(0, secondData.get("creditsEarned"));
        verify(userInfoMapper, times(1)).update(isNull(), any(UpdateWrapper.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void signStatus_lazilyRebuildsBitMapFromDbAfterRedisFlushAndPreservesYesterdayStreak() {
        String key = "sign:1014:202612";
        when(valueOperations.bitField(eq(key), any(BitFieldSubCommands.class)))
                .thenReturn(Collections.singletonList(0L));
        when(stringRedisTemplate.hasKey(key)).thenReturn(false);
        when(userSignMapper.selectList(any(QueryWrapper.class))).thenReturn(Arrays.asList(
                new UserSign().setUserId(1014L).setSignDate(LocalDate.of(2026, 12, 8)),
                new UserSign().setUserId(1014L).setSignDate(LocalDate.of(2026, 12, 9))
        ));

        Result res = userService.signStatus();
        assertTrue(res.getSuccess());
        SignStatusDTO dto = (SignStatusDTO) res.getData();
        assertFalse(dto.getSignedToday());
        assertEquals(2, dto.getMonthTotalDays());
        assertEquals(2, dto.getConsecutiveDays());
        assertEquals(Arrays.asList(8, 9), dto.getSignedDays());

        verify(valueOperations).setBit(key, 7, true);
        verify(valueOperations).setBit(key, 8, true);
        verify(stringRedisTemplate).expire(key, RedisConstants.USER_SIGN_TTL_DAYS, TimeUnit.DAYS);
    }

    @Test
    @SuppressWarnings("unchecked")
    void signStatus_cachesEmptyPlaceholderToPreventPenetration() {
        String key = "sign:1014:202612";
        when(valueOperations.bitField(eq(key), any(BitFieldSubCommands.class)))
                .thenReturn(Collections.singletonList(0L));
        when(stringRedisTemplate.hasKey(key)).thenReturn(false, true);
        when(userSignMapper.selectList(any(QueryWrapper.class))).thenReturn(Collections.emptyList());

        SignStatusDTO first = (SignStatusDTO) userService.signStatus().getData();
        assertFalse(first.getSignedToday());
        assertEquals(0, first.getMonthTotalDays());
        assertEquals(0, first.getConsecutiveDays());
        assertTrue(first.getSignedDays().isEmpty());
        verify(valueOperations, times(1)).setIfAbsent(
                key,
                "\u0000",
                RedisConstants.USER_SIGN_EMPTY_TTL_MINUTES,
                TimeUnit.MINUTES
        );

        // Second call sees placeholder key exists -> does not query DB again
        SignStatusDTO second = (SignStatusDTO) userService.signStatus().getData();
        assertEquals(0, second.getMonthTotalDays());
        verify(userSignMapper, times(1)).selectList(any(QueryWrapper.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void signStatus_fallsBackToDatabaseWhenRedisThrows() {
        String key = "sign:1014:202612";
        when(valueOperations.bitField(eq(key), any(BitFieldSubCommands.class)))
                .thenThrow(new RuntimeException("redis timeout"));
        when(userSignMapper.selectList(any(QueryWrapper.class))).thenReturn(Arrays.asList(
                new UserSign().setUserId(1014L).setSignDate(LocalDate.of(2026, 12, 9)),
                new UserSign().setUserId(1014L).setSignDate(LocalDate.of(2026, 12, 10))
        ));

        Result res = userService.signStatus();
        assertTrue(res.getSuccess());
        SignStatusDTO dto = (SignStatusDTO) res.getData();
        assertTrue(dto.getSignedToday());
        assertEquals(2, dto.getConsecutiveDays());
        assertEquals(2, dto.getMonthTotalDays());
        assertEquals(Arrays.asList(9, 10), dto.getSignedDays());
    }
}
