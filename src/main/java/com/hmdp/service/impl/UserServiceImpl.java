package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.lang.UUID;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.CreatorDashboardDTO;
import com.hmdp.dto.LoginFormDTO;
import com.hmdp.dto.PasswordFormDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.SignStatusDTO;
import com.hmdp.dto.UserDTO;
import com.hmdp.dto.UserProfileFormDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.User;
import com.hmdp.entity.UserInfo;
import com.hmdp.entity.UserSign;
import com.hmdp.mapper.BlogMapper;
import com.hmdp.mapper.UserInfoMapper;
import com.hmdp.mapper.UserMapper;
import com.hmdp.mapper.UserSignMapper;
import com.hmdp.service.IUserService;
import com.hmdp.utils.PasswordEncoder;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.RegexUtils;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.HyperLogLogOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    private static final int MAX_NICKNAME_LENGTH = 32;
    private static final int MAX_CITY_LENGTH = 64;
    private static final int MAX_INTRODUCE_LENGTH = 128;
    private static final int DAILY_SIGN_CREDITS = 10;
    private static final long REGISTER_LOCK_WAIT_SECONDS = 3L;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private RedissonClient redissonClient;

    @Resource
    private UserInfoMapper userInfoMapper;

    @Resource
    private BlogMapper blogMapper;

    @Autowired(required = false)
    private UserSignMapper userSignMapper;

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

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Result updateProfile(UserProfileFormDTO form, String token) {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        if (form == null) {
            return Result.fail("资料参数不能为空");
        }
        Long userId = currentUser.getId();

        String normalizedNickName = null;
        if (form.getNickName() != null) {
            normalizedNickName = form.getNickName().trim();
            if (StrUtil.isBlank(normalizedNickName) || normalizedNickName.length() > MAX_NICKNAME_LENGTH) {
                return Result.fail("昵称长度需为1~32个字符");
            }
        }
        String normalizedCity = form.getCity() == null ? null : form.getCity().trim();
        if (normalizedCity != null && normalizedCity.length() > MAX_CITY_LENGTH) {
            return Result.fail("所在城市不能超过64个字符");
        }
        String normalizedIntroduce = form.getIntroduce() == null ? null : form.getIntroduce().trim();
        if (normalizedIntroduce != null && normalizedIntroduce.length() > MAX_INTRODUCE_LENGTH) {
            return Result.fail("个人简介不能超过128个字符");
        }

        if (normalizedNickName != null) {
            baseMapper.update(null, new UpdateWrapper<User>()
                    .eq("id", userId)
                    .set("nick_name", normalizedNickName));
            currentUser.setNickName(normalizedNickName);
        }

        if (userInfoMapper != null) {
            UserInfo existing = userInfoMapper.selectById(userId);
            if (existing == null) {
                UserInfo created = new UserInfo();
                created.setUserId(userId);
                created.setCity(StrUtil.nullToEmpty(normalizedCity));
                created.setIntroduce(StrUtil.nullToEmpty(normalizedIntroduce));
                created.setGender(form.getGender());
                created.setBirthday(form.getBirthday());
                created.setFans(0);
                created.setFollowee(0);
                created.setCredits(0);
                created.setLevel(false);
                userInfoMapper.insert(created);
            } else {
                UpdateWrapper<UserInfo> updateWrapper = new UpdateWrapper<UserInfo>().eq("user_id", userId);
                boolean hasInfoChange = false;
                if (normalizedCity != null) {
                    updateWrapper.set("city", normalizedCity);
                    hasInfoChange = true;
                }
                if (normalizedIntroduce != null) {
                    updateWrapper.set("introduce", normalizedIntroduce);
                    hasInfoChange = true;
                }
                if (form.getGender() != null) {
                    updateWrapper.set("gender", form.getGender());
                    hasInfoChange = true;
                }
                if (form.getBirthday() != null) {
                    updateWrapper.set("birthday", form.getBirthday());
                    hasInfoChange = true;
                }
                if (hasInfoChange) {
                    userInfoMapper.update(null, updateWrapper);
                }
            }
        }

        User freshUser = baseMapper.selectById(userId);
        UserDTO updatedDto = freshUser != null
                ? BeanUtil.copyProperties(freshUser, UserDTO.class)
                : currentUser;
        if (freshUser != null) {
            syncLoginTokenHashFieldSafely(token, "nickName", StrUtil.nullToEmpty(freshUser.getNickName()));
            syncLoginTokenHashFieldSafely(token, "icon", StrUtil.nullToEmpty(freshUser.getIcon()));
        } else if (normalizedNickName != null) {
            syncLoginTokenHashFieldSafely(token, "nickName", normalizedNickName);
        }
        return Result.ok(updatedDto);
    }

    @Override
    public Result updateAvatar(String avatarPath, String token) {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        if (StrUtil.isBlank(avatarPath)) {
            return Result.fail("头像路径不能为空");
        }
        String trimmed = avatarPath.trim();
        baseMapper.update(null, new UpdateWrapper<User>()
                .eq("id", currentUser.getId())
                .set("icon", trimmed));
        currentUser.setIcon(trimmed);
        syncLoginTokenHashFieldSafely(token, "icon", trimmed);
        return Result.ok(trimmed);
    }

    @Override
    public Result queryCreatorDashboard() {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        Long userId = currentUser.getId();
        List<Blog> blogs = blogMapper == null
                ? Collections.emptyList()
                : blogMapper.selectList(new QueryWrapper<Blog>().eq("user_id", userId));
        if (blogs == null) {
            blogs = Collections.emptyList();
        }

        long totalLikes = 0L;
        long totalFavorites = 0L;
        long totalViews = 0L;
        for (Blog b : blogs) {
            if (b == null) {
                continue;
            }
            totalLikes += b.getLiked() == null ? 0L : Math.max(0, b.getLiked());
            totalFavorites += b.getFavorites() == null ? 0L : Math.max(0, b.getFavorites());
            long baseViews = b.getViews() == null ? 0L : Math.max(0, b.getViews());
            long hllUv = readBlogUvSafely(b.getId());
            totalViews += baseViews + hllUv;
        }

        UserInfo info = userInfoMapper == null ? null : userInfoMapper.selectById(userId);
        long signBits = querySignBits(userId, currentDateTime());

        CreatorDashboardDTO dto = new CreatorDashboardDTO();
        dto.setBlogCount(blogs.size());
        dto.setTotalLikes(totalLikes);
        dto.setTotalFavorites(totalFavorites);
        dto.setTotalViews(totalViews);
        dto.setCredits(info == null || info.getCredits() == null ? 0 : info.getCredits());
        dto.setFans(info == null || info.getFans() == null ? 0 : info.getFans());
        dto.setFollowee(info == null || info.getFollowee() == null ? 0 : info.getFollowee());
        dto.setConsecutiveSignDays(countConsecutiveDays(signBits));
        dto.setMonthSignDays(Long.bitCount(signBits));
        return Result.ok(dto);
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Result sign() {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        Long userId = currentUser.getId();
        LocalDateTime now = currentDateTime();
        LocalDate today = now.toLocalDate();
        int dayOfMonth = now.getDayOfMonth();
        String key = buildSignKey(userId, now);

        boolean firstSignToday;
        if (userSignMapper != null) {
            // DB 真源先行 + (user_id, sign_date) 唯一约束原子幂等，即使 Redis FLUSHDB 也不会重复发放积分
            UserSign record = new UserSign()
                    .setUserId(userId)
                    .setSignDate(today);
            try {
                userSignMapper.insert(record);
                firstSignToday = true;
            } catch (DuplicateKeyException ignored) {
                firstSignToday = false;
            }
            int creditsEarned = 0;
            if (firstSignToday) {
                awardSignCreditsSafely(userId, DAILY_SIGN_CREDITS);
                creditsEarned = DAILY_SIGN_CREDITS;
            }
            runAfterCommit(() -> syncSignBitAfterCommitSafely(userId, now));
            Map<String, Object> result = new HashMap<>(4);
            result.put("signedToday", true);
            result.put("firstSignToday", firstSignToday);
            result.put("creditsEarned", creditsEarned);
            return Result.ok(result);
        }

        // 无 UserSignMapper 时的纯 Redis 降级兼容路径
        Boolean previousBit = stringRedisTemplate.opsForValue().setBit(key, dayOfMonth - 1, true);
        expireSignKeySafely(key);
        firstSignToday = !Boolean.TRUE.equals(previousBit);
        int creditsEarned = 0;
        if (firstSignToday) {
            awardSignCreditsSafely(userId, DAILY_SIGN_CREDITS);
            creditsEarned = DAILY_SIGN_CREDITS;
        }
        Map<String, Object> result = new HashMap<>(4);
        result.put("signedToday", true);
        result.put("firstSignToday", firstSignToday);
        result.put("creditsEarned", creditsEarned);
        return Result.ok(result);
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
        LocalDateTime now = currentDateTime();
        long bits = querySignBits(currentUser.getId(), now);
        boolean signedToday = (bits & 1L) == 1L;
        int consecutiveDays = countConsecutiveDays(bits);
        int monthTotalDays = Long.bitCount(bits);
        List<Integer> signedDays = extractSignedDays(bits, now.getDayOfMonth());
        SignStatusDTO dto = new SignStatusDTO(
                signedToday,
                consecutiveDays,
                monthTotalDays,
                now.getYear(),
                now.getMonthValue(),
                now.toLocalDate().lengthOfMonth(),
                signedDays
        );
        return Result.ok(dto);
    }

    protected LocalDateTime currentDateTime() {
        return LocalDateTime.now();
    }

    private void awardSignCreditsSafely(Long userId, int delta) {
        if (userInfoMapper == null || userId == null || delta <= 0) {
            return;
        }
        try {
            int updated = userInfoMapper.update(null, new UpdateWrapper<UserInfo>()
                    .setSql("credits = IFNULL(credits, 0) + " + delta)
                    .eq("user_id", userId));
            if (updated == 0) {
                UserInfo created = new UserInfo();
                created.setUserId(userId);
                created.setCity("");
                created.setIntroduce("");
                created.setFans(0);
                created.setFollowee(0);
                created.setCredits(delta);
                created.setLevel(false);
                try {
                    userInfoMapper.insert(created);
                } catch (DuplicateKeyException ignored) {
                    userInfoMapper.update(null, new UpdateWrapper<UserInfo>()
                            .setSql("credits = IFNULL(credits, 0) + " + delta)
                            .eq("user_id", userId));
                }
            }
        } catch (Exception e) {
            log.warn("每日首签赠送积分失败，已降级忽略, userId={}, delta={}", userId, delta, e);
        }
    }

    private void syncLoginTokenHashFieldSafely(String token, String field, String value) {
        if (StrUtil.isBlank(token) || stringRedisTemplate == null) {
            return;
        }
        try {
            String tokenKey = RedisConstants.LOGIN_USER_KEY + token.trim();
            stringRedisTemplate.opsForHash().put(tokenKey, field, StrUtil.nullToEmpty(value));
        } catch (Exception e) {
            log.warn("同步更新 Redis 登录态 Hash 字段失败, field={}", field, e);
        }
    }

    private long readBlogUvSafely(Long blogId) {
        if (blogId == null || stringRedisTemplate == null) {
            return 0L;
        }
        try {
            HyperLogLogOperations<String, String> hll = stringRedisTemplate.opsForHyperLogLog();
            if (hll == null) {
                return 0L;
            }
            Long size = hll.size(RedisConstants.UV_BLOG_KEY + blogId);
            return size == null ? 0L : Math.max(0L, size);
        } catch (Exception e) {
            return 0L;
        }
    }

    private List<Integer> extractSignedDays(long bits, int dayOfMonth) {
        if (bits == 0L || dayOfMonth <= 0) {
            return Collections.emptyList();
        }
        List<Integer> days = new ArrayList<>();
        for (int day = 1; day <= dayOfMonth; day++) {
            int shift = dayOfMonth - day;
            if (((bits >>> shift) & 1L) == 1L) {
                days.add(day);
            }
        }
        return days;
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
        try {
            List<Long> result = stringRedisTemplate.opsForValue().bitField(
                    key,
                    BitFieldSubCommands.create()
                            .get(BitFieldSubCommands.BitFieldType.unsigned(dayOfMonth))
                            .valueAt(0));
            long bits = (result == null || result.isEmpty() || result.get(0) == null) ? 0L : result.get(0);
            if (bits > 0L || userSignMapper == null) {
                return bits;
            }
            // bits == 0 时区分“本月确实未打卡（含空占位）”与“Redis 冷启动/清空未命中”
            if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(key))) {
                return 0L;
            }
            return rebuildSignBitMapFromDb(userId, now, null);
        } catch (Exception e) {
            log.warn("读取 Redis 签到 BitMap 失败，回源数据库兜底, userId={}, key={}", userId, key, e);
            if (userSignMapper == null) {
                return 0L;
            }
            return computeSignBitsFromDates(queryMonthSignedDaysFromDb(userId, now.toLocalDate()), dayOfMonth);
        }
    }

    private void syncSignBitAfterCommitSafely(Long userId, LocalDateTime now) {
        if (stringRedisTemplate == null || userId == null || now == null) {
            return;
        }
        String key = buildSignKey(userId, now);
        int dayOfMonth = now.getDayOfMonth();
        try {
            if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(key))) {
                stringRedisTemplate.opsForValue().setBit(key, dayOfMonth - 1, true);
                expireSignKeySafely(key);
            } else {
                // 防止 Redis 清空后直接 SETBIT 造成“仅有今天一位”的残缺位图：按整月从 DB 完整重建
                rebuildSignBitMapFromDb(userId, now, dayOfMonth);
            }
        } catch (Exception e) {
            log.warn("签到提交后同步 Redis BitMap 失败（DB 已落盘，读路径将自动回源重建）, userId={}, key={}",
                    userId, key, e);
        }
    }

    private long rebuildSignBitMapFromDb(Long userId, LocalDateTime now, Integer ensuredDayOfMonth) {
        LocalDate today = now.toLocalDate();
        int dayOfMonth = today.getDayOfMonth();
        Set<Integer> signedDays = queryMonthSignedDaysFromDb(userId, today);
        if (ensuredDayOfMonth != null && ensuredDayOfMonth >= 1 && ensuredDayOfMonth <= dayOfMonth) {
            signedDays.add(ensuredDayOfMonth);
        }
        String key = buildSignKey(userId, now);
        try {
            if (signedDays.isEmpty()) {
                // 原子 SET NX 写入 1 字节全零占位并设短 TTL，防穿透且不覆盖并发写入的真实签到
                stringRedisTemplate.opsForValue().setIfAbsent(
                        key,
                        "\u0000",
                        RedisConstants.USER_SIGN_EMPTY_TTL_MINUTES,
                        TimeUnit.MINUTES
                );
            } else {
                for (Integer day : signedDays) {
                    stringRedisTemplate.opsForValue().setBit(key, day - 1, true);
                }
                expireSignKeySafely(key);
            }
        } catch (Exception e) {
            log.warn("回填 Redis 签到 BitMap 失败，直接返回 DB 计算结果, userId={}, key={}", userId, key, e);
        }
        return computeSignBitsFromDates(signedDays, dayOfMonth);
    }

    private Set<Integer> queryMonthSignedDaysFromDb(Long userId, LocalDate today) {
        Set<Integer> days = new LinkedHashSet<>();
        if (userSignMapper == null || userId == null || today == null) {
            return days;
        }
        LocalDate monthStart = today.withDayOfMonth(1);
        List<UserSign> records = userSignMapper.selectList(new QueryWrapper<UserSign>()
                .select("sign_date")
                .eq("user_id", userId)
                .ge("sign_date", monthStart)
                .le("sign_date", today));
        if (records == null || records.isEmpty()) {
            return days;
        }
        for (UserSign r : records) {
            if (r != null && r.getSignDate() != null) {
                int d = r.getSignDate().getDayOfMonth();
                if (d >= 1 && d <= today.getDayOfMonth()) {
                    days.add(d);
                }
            }
        }
        return days;
    }

    private long computeSignBitsFromDates(Set<Integer> signedDays, int dayOfMonth) {
        if (signedDays == null || signedDays.isEmpty() || dayOfMonth <= 0) {
            return 0L;
        }
        long bits = 0L;
        for (Integer day : signedDays) {
            if (day != null && day >= 1 && day <= dayOfMonth) {
                bits |= (1L << (dayOfMonth - day));
            }
        }
        return bits;
    }

    private void expireSignKeySafely(String key) {
        if (stringRedisTemplate == null || StrUtil.isBlank(key)) {
            return;
        }
        try {
            stringRedisTemplate.expire(key, RedisConstants.USER_SIGN_TTL_DAYS, TimeUnit.DAYS);
        } catch (Exception e) {
            log.warn("设置签到 BitMap TTL 失败，降级忽略, key={}", key, e);
        }
    }

    private void runAfterCommit(Runnable action) {
        if (action == null) {
            return;
        }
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

    private int countConsecutiveDays(long bits) {
        if (bits == 0L) {
            return 0;
        }
        // 若今日已签从今日(bit 0)起算；若今日尚未打卡但昨日已签，从昨日(bit 1)起保留有效连签天数，避免次日零点连签瞬间归零
        long cursor = (bits & 1L) == 1L ? bits : (bits >>> 1);
        int count = 0;
        while ((cursor & 1L) == 1L) {
            count++;
            cursor >>>= 1;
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
