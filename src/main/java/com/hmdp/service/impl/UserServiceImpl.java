package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.lang.UUID;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.LoginFormDTO;
import com.hmdp.dto.PasswordFormDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.SignStatusDTO;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.User;
import com.hmdp.mapper.UserMapper;
import com.hmdp.service.IUserService;
import com.hmdp.utils.PasswordEncoder;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.RegexUtils;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
@Slf4j
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements IUserService {

    private static final DateTimeFormatter SIGN_MONTH_FORMATTER = DateTimeFormatter.ofPattern("yyyyMM");
    private static final int PASSWORD_MIN_LENGTH = 6;
    private static final int PASSWORD_MAX_LENGTH = 32;
    private static final long REGISTER_LOCK_WAIT_SECONDS = 3L;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private RedissonClient redissonClient;

    @Override
    public Result sendCode(String phone) {
        String normalizedPhone = StrUtil.trim(phone);
        if (RegexUtils.isPhoneInvalid(normalizedPhone)) {
            return Result.fail("手机号格式不正确");
        }

        String cooldownKey = RedisConstants.LOGIN_CODE_COOLDOWN_KEY + normalizedPhone;
        Boolean acquired = stringRedisTemplate.opsForValue().setIfAbsent(
                cooldownKey, "1", RedisConstants.LOGIN_CODE_COOLDOWN_TTL, TimeUnit.SECONDS);
        if (!Boolean.TRUE.equals(acquired)) {
            return Result.fail("验证码发送过于频繁，请60秒后再试");
        }

        String code = RandomUtil.randomNumbers(6);
        try {
            stringRedisTemplate.opsForValue().set(
                    RedisConstants.LOGIN_CODE_KEY + normalizedPhone,
                    code,
                    RedisConstants.LOGIN_CODE_TTL,
                    TimeUnit.MINUTES);
        } catch (RuntimeException e) {
            try {
                stringRedisTemplate.delete(cooldownKey);
            } catch (RuntimeException rollbackEx) {
                log.warn("回滚验证码冷却 Key 失败，phone={}", normalizedPhone, rollbackEx);
            }
            throw e;
        }

        log.debug("发送验证码成功，phone={}，验证码：{}", normalizedPhone, code);
        return Result.ok();
    }

    @Override
    public Result sendCodeForCurrentUser() {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        User user = baseMapper.selectById(currentUser.getId());
        if (user == null || StrUtil.isBlank(user.getPhone())) {
            return Result.fail("当前账号未绑定手机号");
        }
        Result sendResult = sendCode(user.getPhone());
        if (!Boolean.TRUE.equals(sendResult.getSuccess())) {
            return sendResult;
        }
        return Result.ok(maskPhone(user.getPhone()));
    }

    @Override
    public Result login(LoginFormDTO loginForm) {
        if (loginForm == null) {
            return Result.fail("登录参数不能为空");
        }
        String phone = StrUtil.trim(loginForm.getPhone());
        if (RegexUtils.isPhoneInvalid(phone)) {
            return Result.fail("手机号格式错误");
        }

        String code = StrUtil.trimToNull(loginForm.getCode());
        String password = loginForm.getPassword();
        if (code != null) {
            return loginByCode(phone, code);
        }
        if (StrUtil.isNotEmpty(password)) {
            return loginByPassword(phone, password);
        }
        return Result.fail("请输入验证码或密码");
    }

    @Override
    public Result logout(String token) {
        if (StrUtil.isNotBlank(token)) {
            stringRedisTemplate.delete(RedisConstants.LOGIN_USER_KEY + token.trim());
        }
        UserHolder.removeUser();
        return Result.ok();
    }

    @Override
    public Result updatePassword(PasswordFormDTO passwordForm) {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        if (passwordForm == null || StrUtil.isBlank(passwordForm.getCode())) {
            return Result.fail("请输入短信验证码");
        }
        String newPassword = passwordForm.getNewPassword();
        if (StrUtil.isBlank(newPassword)
                || newPassword.length() < PASSWORD_MIN_LENGTH
                || newPassword.length() > PASSWORD_MAX_LENGTH) {
            return Result.fail("新密码长度需为6~32位");
        }

        User user = baseMapper.selectById(currentUser.getId());
        if (user == null || StrUtil.isBlank(user.getPhone())) {
            return Result.fail("当前账号未绑定手机号");
        }

        String codeKey = RedisConstants.LOGIN_CODE_KEY + user.getPhone();
        String cacheCode = stringRedisTemplate.opsForValue().get(codeKey);
        if (cacheCode == null || !cacheCode.equals(passwordForm.getCode().trim())) {
            return Result.fail("验证码错误或已过期");
        }
        stringRedisTemplate.delete(codeKey);

        String encodedPassword = PasswordEncoder.encode(newPassword);
        int updated = baseMapper.update(null,
                new UpdateWrapper<User>()
                        .eq("id", user.getId())
                        .set("password", encodedPassword));
        if (updated <= 0) {
            return Result.fail("密码更新失败，请稍后重试");
        }
        return Result.ok();
    }

    @Override
    public Result sign() {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        LocalDateTime now = currentDateTime();
        String key = buildSignKey(currentUser.getId(), now);
        int dayOfMonth = now.getDayOfMonth();
        stringRedisTemplate.opsForValue().setBit(key, dayOfMonth - 1, true);
        return Result.ok();
    }

    @Override
    public Result signCount() {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        long bits = querySignBits(currentUser.getId(), currentDateTime());
        return Result.ok(countConsecutiveDays(bits));
    }

    @Override
    public Result signStatus() {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        long bits = querySignBits(currentUser.getId(), currentDateTime());
        boolean signedToday = (bits & 1L) == 1L;
        int consecutiveDays = countConsecutiveDays(bits);
        int monthTotalDays = Long.bitCount(bits);
        return Result.ok(new SignStatusDTO(signedToday, consecutiveDays, monthTotalDays));
    }

    protected LocalDateTime currentDateTime() {
        return LocalDateTime.now();
    }

    private Result loginByCode(String phone, String code) {
        String codeKey = RedisConstants.LOGIN_CODE_KEY + phone;
        String cacheCode = stringRedisTemplate.opsForValue().get(codeKey);
        if (cacheCode == null || !cacheCode.equals(code)) {
            return Result.fail("验证码错误或已过期");
        }
        // 校验通过后立即销毁验证码，防止有效期内重放
        stringRedisTemplate.delete(codeKey);

        User user = queryByPhone(phone);
        if (user == null) {
            user = createWithPhone(phone);
            if (user == null) {
                return Result.fail("请求过于频繁，请稍后重试");
            }
        }
        return issueToken(user);
    }

    private Result loginByPassword(String phone, String password) {
        User user = queryByPhone(phone);
        if (user == null) {
            return Result.fail("手机号或密码错误");
        }
        if (StrUtil.isBlank(user.getPassword())) {
            return Result.fail("该账号尚未设置密码，请先使用验证码登录并在资料编辑页设置密码");
        }
        if (!Boolean.TRUE.equals(PasswordEncoder.matches(user.getPassword(), password))) {
            return Result.fail("手机号或密码错误");
        }
        return issueToken(user);
    }

    private Result issueToken(User user) {
        String token = UUID.randomUUID().toString(true);
        UserDTO userDTO = BeanUtil.copyProperties(user, UserDTO.class);
        Map<String, String> userMap = new HashMap<>(4);
        userMap.put("id", String.valueOf(userDTO.getId()));
        userMap.put("nickName", StrUtil.nullToEmpty(userDTO.getNickName()));
        userMap.put("icon", StrUtil.nullToEmpty(userDTO.getIcon()));

        String tokenKey = RedisConstants.LOGIN_USER_KEY + token;
        stringRedisTemplate.opsForHash().putAll(tokenKey, userMap);
        stringRedisTemplate.expire(tokenKey, RedisConstants.LOGIN_USER_TTL, TimeUnit.MINUTES);
        return Result.ok(token);
    }

    private User queryByPhone(String phone) {
        return baseMapper.selectOne(new QueryWrapper<User>().eq("phone", phone));
    }

    private User createWithPhone(String phone) {
        RLock lock = redissonClient.getLock(RedisConstants.LOCK_USER_REGISTER_KEY + phone);
        boolean locked = false;
        try {
            locked = lock.tryLock(REGISTER_LOCK_WAIT_SECONDS, TimeUnit.SECONDS);
            if (!locked) {
                return null;
            }
            User existing = queryByPhone(phone);
            if (existing != null) {
                return existing;
            }
            User user = new User();
            user.setPhone(phone);
            user.setPassword("");
            user.setIcon("");
            user.setNickName(SystemConstants.USER_NICK_NAME_PREFIX + RandomUtil.randomString(10));
            try {
                baseMapper.insert(user);
                return user;
            } catch (DuplicateKeyException e) {
                log.warn("并发注册触发手机号唯一索引冲突，回退重查，phone={}", phone);
                User fallback = queryByPhone(phone);
                if (fallback != null) {
                    return fallback;
                }
                throw e;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("等待用户注册锁被中断，phone={}", phone, e);
            return null;
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private String buildSignKey(Long userId, LocalDateTime now) {
        return RedisConstants.USER_SIGN_KEY + userId + ":" + now.format(SIGN_MONTH_FORMATTER);
    }

    private long querySignBits(Long userId, LocalDateTime now) {
        String key = buildSignKey(userId, now);
        int dayOfMonth = now.getDayOfMonth();
        List<Long> result = stringRedisTemplate.opsForValue().bitField(
                key,
                BitFieldSubCommands.create()
                        .get(BitFieldSubCommands.BitFieldType.unsigned(dayOfMonth))
                        .valueAt(0));
        if (result == null || result.isEmpty() || result.get(0) == null) {
            return 0L;
        }
        return result.get(0);
    }

    private int countConsecutiveDays(long bits) {
        int count = 0;
        while ((bits & 1L) == 1L) {
            count++;
            bits >>>= 1;
        }
        return count;
    }

    private String maskPhone(String phone) {
        if (StrUtil.isBlank(phone) || phone.length() < 7) {
            return phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
