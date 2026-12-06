package com.hmdp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.hmdp.dto.LoginFormDTO;
import com.hmdp.dto.PasswordFormDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.SignStatusDTO;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.User;
import com.hmdp.mapper.UserMapper;
import com.hmdp.utils.PasswordEncoder;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserServiceImplTest {

    private UserMapper userMapper;
    private StringRedisTemplate stringRedisTemplate;
    private ValueOperations<String, String> valueOperations;
    private HashOperations<String, Object, Object> hashOperations;
    private RedissonClient redissonClient;
    private RLock lock;
    private LocalDateTime fixedNow;
    private UserServiceImpl userService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        userMapper = mock(UserMapper.class);
        stringRedisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        hashOperations = mock(HashOperations.class);
        redissonClient = mock(RedissonClient.class);
        lock = mock(RLock.class);

        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(redissonClient.getLock(anyString())).thenReturn(lock);

        fixedNow = LocalDateTime.of(2026, 12, 10, 12, 0, 0);
        userService = new UserServiceImpl() {
            @Override
            protected LocalDateTime currentDateTime() {
                return fixedNow;
            }
        };
        ReflectionTestUtils.setField(userService, "baseMapper", userMapper);
        ReflectionTestUtils.setField(userService, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(userService, "redissonClient", redissonClient);
    }

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

    @Test
    void sendCode_shouldEnforce60sCooldownAndStoreCode() {
        String phone = "13800138000";
        when(valueOperations.setIfAbsent(
                RedisConstants.LOGIN_CODE_COOLDOWN_KEY + phone,
                "1",
                RedisConstants.LOGIN_CODE_COOLDOWN_TTL,
                TimeUnit.SECONDS))
                .thenReturn(true, false);

        Result first = userService.sendCode(phone);
        assertTrue(first.getSuccess());
        verify(valueOperations).set(
                eq(RedisConstants.LOGIN_CODE_KEY + phone),
                argThat(code -> code != null && code.matches("\\d{6}")),
                eq(RedisConstants.LOGIN_CODE_TTL),
                eq(TimeUnit.MINUTES));

        Result second = userService.sendCode(phone);
        assertFalse(second.getSuccess());
        assertEquals("验证码发送过于频繁，请60秒后再试", second.getErrorMsg());
        verify(valueOperations, times(1)).set(anyString(), anyString(), anyLong(), any(TimeUnit.class));
    }

    @Test
    void sendCode_shouldRollbackCooldownWhenSavingCodeFails() {
        String phone = "13800138000";
        when(valueOperations.setIfAbsent(anyString(), eq("1"), eq(60L), eq(TimeUnit.SECONDS)))
                .thenReturn(true);
        doThrow(new RuntimeException("redis down"))
                .when(valueOperations).set(eq(RedisConstants.LOGIN_CODE_KEY + phone), anyString(), eq(2L), eq(TimeUnit.MINUTES));

        assertThrows(RuntimeException.class, () -> userService.sendCode(phone));
        verify(stringRedisTemplate).delete(RedisConstants.LOGIN_CODE_COOLDOWN_KEY + phone);
    }

    @Test
    void sendCodeForCurrentUser_shouldSendToBoundPhoneAndReturnMaskedPhone() {
        UserDTO current = new UserDTO();
        current.setId(7L);
        UserHolder.saveUser(current);

        User dbUser = new User();
        dbUser.setId(7L);
        dbUser.setPhone("13812345678");
        when(userMapper.selectById(7L)).thenReturn(dbUser);
        when(valueOperations.setIfAbsent(
                RedisConstants.LOGIN_CODE_COOLDOWN_KEY + "13812345678",
                "1",
                RedisConstants.LOGIN_CODE_COOLDOWN_TTL,
                TimeUnit.SECONDS))
                .thenReturn(true);

        Result result = userService.sendCodeForCurrentUser();
        assertTrue(result.getSuccess());
        assertEquals("138****5678", result.getData());
    }

    @Test
    @SuppressWarnings("unchecked")
    void loginByCode_shouldDeleteCodeImmediatelyAndDefaultNullProfileFields() {
        String phone = "13800138000";
        when(valueOperations.get(RedisConstants.LOGIN_CODE_KEY + phone)).thenReturn("123456");

        User existing = new User();
        existing.setId(10L);
        existing.setPhone(phone);
        existing.setNickName(null);
        existing.setIcon(null);
        when(userMapper.selectOne(any(QueryWrapper.class))).thenReturn(existing);

        LoginFormDTO form = new LoginFormDTO();
        form.setPhone(phone);
        form.setCode("123456");

        Result result = userService.login(form);
        assertTrue(result.getSuccess());
        assertNotNull(result.getData());

        verify(stringRedisTemplate).delete(RedisConstants.LOGIN_CODE_KEY + phone);
        ArgumentCaptor<Map<Object, Object>> mapCaptor = ArgumentCaptor.forClass(Map.class);
        verify(hashOperations).putAll(startsWith(RedisConstants.LOGIN_USER_KEY), mapCaptor.capture());
        assertEquals("10", mapCaptor.getValue().get("id"));
        assertEquals("", mapCaptor.getValue().get("nickName"));
        assertEquals("", mapCaptor.getValue().get("icon"));
        verify(stringRedisTemplate).expire(startsWith(RedisConstants.LOGIN_USER_KEY), eq(RedisConstants.LOGIN_USER_TTL), eq(TimeUnit.MINUTES));
    }

    @Test
    @SuppressWarnings("unchecked")
    void loginByCode_newUserShouldUseRegisterLockAndFallbackOnDuplicateKeyException() throws Exception {
        String phone = "13900139000";
        when(valueOperations.get(RedisConstants.LOGIN_CODE_KEY + phone)).thenReturn("654321");

        User fallbackUser = new User();
        fallbackUser.setId(99L);
        fallbackUser.setPhone(phone);
        fallbackUser.setNickName("user_existing");
        fallbackUser.setIcon("");

        // 1st query before lock -> null; 2nd double-check inside lock -> null; 3rd fallback after DuplicateKeyException -> fallbackUser
        when(userMapper.selectOne(any(QueryWrapper.class))).thenReturn(null, null, fallbackUser);
        when(lock.tryLock(3L, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(userMapper.insert(any(User.class))).thenThrow(new DuplicateKeyException("Duplicate entry for key phone"));

        LoginFormDTO form = new LoginFormDTO();
        form.setPhone(phone);
        form.setCode("654321");

        Result result = userService.login(form);
        assertTrue(result.getSuccess());
        assertNotNull(result.getData());

        verify(redissonClient).getLock(RedisConstants.LOCK_USER_REGISTER_KEY + phone);
        verify(lock).tryLock(3L, TimeUnit.SECONDS);
        verify(lock).unlock();
        verify(userMapper, times(3)).selectOne(any(QueryWrapper.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void loginByCode_concurrentRegisterDoubleCheckHitShouldSkipInsert() throws Exception {
        String phone = "13900139001";
        when(valueOperations.get(RedisConstants.LOGIN_CODE_KEY + phone)).thenReturn("111222");

        User createdByPeer = new User();
        createdByPeer.setId(100L);
        createdByPeer.setPhone(phone);
        createdByPeer.setNickName("user_peer");
        createdByPeer.setIcon("");

        when(userMapper.selectOne(any(QueryWrapper.class))).thenReturn(null, createdByPeer);
        when(lock.tryLock(3L, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        LoginFormDTO form = new LoginFormDTO();
        form.setPhone(phone);
        form.setCode("111222");

        Result result = userService.login(form);
        assertTrue(result.getSuccess());
        verify(userMapper, never()).insert(any(User.class));
        verify(lock).unlock();
    }

    @Test
    @SuppressWarnings("unchecked")
    void loginByPassword_shouldHandleSuccessWrongPasswordMissingPasswordAndMalformedHash() {
        String phone = "13700137000";
        String encoded = PasswordEncoder.encode("secret123");

        User normalUser = new User();
        normalUser.setId(5L);
        normalUser.setPhone(phone);
        normalUser.setNickName("alice");
        normalUser.setIcon("");
        normalUser.setPassword(encoded);

        User noPasswordUser = new User();
        noPasswordUser.setId(6L);
        noPasswordUser.setPhone(phone);
        noPasswordUser.setPassword("");

        User malformedHashUser = new User();
        malformedHashUser.setId(7L);
        malformedHashUser.setPhone(phone);
        malformedHashUser.setPassword("plain_text_without_at");

        when(userMapper.selectOne(any(QueryWrapper.class)))
                .thenReturn(normalUser, normalUser, noPasswordUser, malformedHashUser, null);

        LoginFormDTO rightForm = new LoginFormDTO();
        rightForm.setPhone(phone);
        rightForm.setPassword("secret123");
        Result okRes = userService.login(rightForm);
        assertTrue(okRes.getSuccess());
        assertNotNull(okRes.getData());

        LoginFormDTO wrongForm = new LoginFormDTO();
        wrongForm.setPhone(phone);
        wrongForm.setPassword("wrongpass");
        Result wrongRes = userService.login(wrongForm);
        assertFalse(wrongRes.getSuccess());
        assertEquals("手机号或密码错误", wrongRes.getErrorMsg());

        Result noPwdRes = userService.login(rightForm);
        assertFalse(noPwdRes.getSuccess());
        assertTrue(noPwdRes.getErrorMsg().contains("尚未设置密码"));

        Result malformedRes = userService.login(rightForm);
        assertFalse(malformedRes.getSuccess());
        assertEquals("手机号或密码错误", malformedRes.getErrorMsg());

        Result notFoundRes = userService.login(rightForm);
        assertFalse(notFoundRes.getSuccess());
        assertEquals("手机号或密码错误", notFoundRes.getErrorMsg());
    }

    @Test
    @SuppressWarnings("unchecked")
    void updatePassword_shouldValidateCodeEncodePasswordAndDeleteCode() {
        UserDTO current = new UserDTO();
        current.setId(12L);
        UserHolder.saveUser(current);

        User dbUser = new User();
        dbUser.setId(12L);
        dbUser.setPhone("13600136000");
        when(userMapper.selectById(12L)).thenReturn(dbUser);
        when(valueOperations.get(RedisConstants.LOGIN_CODE_KEY + "13600136000")).thenReturn("888999");
        when(userMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);

        PasswordFormDTO shortPwd = new PasswordFormDTO();
        shortPwd.setCode("888999");
        shortPwd.setNewPassword("123");
        assertFalse(userService.updatePassword(shortPwd).getSuccess());

        PasswordFormDTO validForm = new PasswordFormDTO();
        validForm.setCode("888999");
        validForm.setNewPassword("MyNewPass@2026");
        Result res = userService.updatePassword(validForm);
        assertTrue(res.getSuccess());
        verify(stringRedisTemplate).delete(RedisConstants.LOGIN_CODE_KEY + "13600136000");
        verify(userMapper).update(isNull(), any(UpdateWrapper.class));
    }

    @Test
    void logout_shouldDeleteTokenAndBeIdempotentWhenTokenMissing() {
        UserDTO current = new UserDTO();
        current.setId(1L);
        UserHolder.saveUser(current);

        Result res1 = userService.logout("abc-token-123");
        assertTrue(res1.getSuccess());
        verify(stringRedisTemplate).delete(RedisConstants.LOGIN_USER_KEY + "abc-token-123");
        assertNull(UserHolder.getUser());

        Result res2 = userService.logout(null);
        assertTrue(res2.getSuccess());
        verify(stringRedisTemplate, times(1)).delete(anyString());
    }

    @Test
    void signAndStatus_shouldUseColonSeparatedKeyAndComputeConsecutiveAndTotalDays() {
        UserDTO current = new UserDTO();
        current.setId(12L);
        UserHolder.saveUser(current);

        String expectedKey = "sign:12:202612";
        Result signRes = userService.sign();
        assertTrue(signRes.getSuccess());
        verify(valueOperations).setBit(expectedKey, 9, true);

        // Day 10 of Dec 2026: bits 0..9 represent day 1..10 (LSB = day 10)
        // Binary 1010010111 => days signed: 1, 3, 6, 8, 9, 10 (total=6, consecutive ending today=3)
        long bitmaskSignedToday = 0b1010010111L;
        when(valueOperations.bitField(eq(expectedKey), any(BitFieldSubCommands.class)))
                .thenReturn(Collections.singletonList(bitmaskSignedToday));

        Result countRes = userService.signCount();
        assertTrue(countRes.getSuccess());
        assertEquals(3, countRes.getData());

        Result statusRes = userService.signStatus();
        assertTrue(statusRes.getSuccess());
        SignStatusDTO status = (SignStatusDTO) statusRes.getData();
        assertTrue(status.getSignedToday());
        assertEquals(3, status.getConsecutiveDays());
        assertEquals(6, status.getMonthTotalDays());

        // Not signed today, but signed yesterday + 2 prior days: binary 101110 => today=0, active streak=3, monthTotal=4
        when(valueOperations.bitField(eq(expectedKey), any(BitFieldSubCommands.class)))
                .thenReturn(Collections.singletonList(0b101110L));

        Result notSignedStatusRes = userService.signStatus();
        SignStatusDTO notSignedStatus = (SignStatusDTO) notSignedStatusRes.getData();
        assertFalse(notSignedStatus.getSignedToday());
        assertEquals(3, notSignedStatus.getConsecutiveDays());
        assertEquals(4, notSignedStatus.getMonthTotalDays());

        // Missed both today AND yesterday: binary 101100 => today=0, streak broken=0, monthTotal=3
        when(valueOperations.bitField(eq(expectedKey), any(BitFieldSubCommands.class)))
                .thenReturn(Collections.singletonList(0b101100L));

        SignStatusDTO brokenStreakStatus = (SignStatusDTO) userService.signStatus().getData();
        assertFalse(brokenStreakStatus.getSignedToday());
        assertEquals(0, brokenStreakStatus.getConsecutiveDays());
        assertEquals(3, brokenStreakStatus.getMonthTotalDays());
    }
}
