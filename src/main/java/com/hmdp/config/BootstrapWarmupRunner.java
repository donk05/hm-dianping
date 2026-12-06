package com.hmdp.config;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Follow;
import com.hmdp.entity.SeckillVoucher;
import com.hmdp.entity.Shop;
import com.hmdp.entity.UserSign;
import com.hmdp.entity.Voucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.UserSignMapper;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.IBlogService;
import com.hmdp.service.IFollowService;
import com.hmdp.service.ISeckillVoucherService;
import com.hmdp.service.IShopService;
import com.hmdp.service.IVoucherService;
import com.hmdp.utils.RedisConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.DefaultTypedTuple;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 启动期幂等重建 Redis 派生数据（GEO、秒杀库存/资格/元数据、点赞集合、时间衰减热榜与粉丝收件箱）。
 * 采用 Fail-Open 容错策略，不阻塞主进程正常启动。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "hmdp.warmup", name = "enabled", havingValue = "true", matchIfMissing = true)
public class BootstrapWarmupRunner implements ApplicationRunner {

    private static final List<String> SAMPLE_LIKER_USER_IDS = Arrays.asList("2", "3", "5", "10");
    private static final DateTimeFormatter SIGN_MONTH_FORMATTER = DateTimeFormatter.ofPattern("yyyyMM");

    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private IShopService shopService;
    @Resource
    private IVoucherService voucherService;
    @Resource
    private ISeckillVoucherService seckillVoucherService;
    @Resource
    private VoucherOrderMapper voucherOrderMapper;
    @Resource
    private IBlogService blogService;
    @Resource
    private IFollowService followService;
    @Autowired(required = false)
    private UserSignMapper userSignMapper;

    @Override
    public void run(ApplicationArguments args) {
        int geoCount = warmupShopGeoSafely();
        int seckillCount = warmupSeckillSafely();
        int blogCount = warmupBlogsAndHotRankSafely();
        int feedCount = warmupFanFeedsSafely();
        int signUserCount = warmupCurrentMonthSignsSafely();
        log.info("BootstrapWarmupRunner 幂等预热完成: shopGeo={}, seckillVouchers={}, blogs={}, fanInboxes={}, signUsers={}",
                geoCount, seckillCount, blogCount, feedCount, signUserCount);
    }

    int warmupShopGeoSafely() {
        try {
            List<Shop> shops = shopService.list();
            if (shops == null || shops.isEmpty()) {
                return 0;
            }
            Map<Long, List<Shop>> byType = shops.stream()
                    .filter(Objects::nonNull)
                    .filter(s -> s.getId() != null && s.getTypeId() != null && isValidCoord(s.getX(), s.getY()))
                    .collect(Collectors.groupingBy(Shop::getTypeId));
            int total = 0;
            List<RedisGeoCommands.GeoLocation<String>> allLocations = new ArrayList<>();
            for (Map.Entry<Long, List<Shop>> entry : byType.entrySet()) {
                String key = RedisConstants.SHOP_GEO_KEY + entry.getKey();
                List<RedisGeoCommands.GeoLocation<String>> locations = new ArrayList<>(entry.getValue().size());
                for (Shop shop : entry.getValue()) {
                    RedisGeoCommands.GeoLocation<String> loc = new RedisGeoCommands.GeoLocation<>(
                            shop.getId().toString(),
                            new Point(shop.getX(), shop.getY())
                    );
                    locations.add(loc);
                    allLocations.add(loc);
                }
                if (!locations.isEmpty()) {
                    stringRedisTemplate.opsForGeo().add(key, locations);
                    total += locations.size();
                }
            }
            if (!allLocations.isEmpty()) {
                stringRedisTemplate.opsForGeo().add(RedisConstants.SHOP_GEO_ALL_KEY, allLocations);
            }
            return total;
        } catch (Exception e) {
            log.warn("启动预热商户 GEO 坐标失败，已降级跳过", e);
            return 0;
        }
    }

    int warmupSeckillSafely() {
        try {
            List<SeckillVoucher> seckillVouchers = seckillVoucherService.list();
            if (seckillVouchers == null || seckillVouchers.isEmpty()) {
                return 0;
            }
            Set<Long> voucherIds = seckillVouchers.stream()
                    .filter(Objects::nonNull)
                    .map(SeckillVoucher::getVoucherId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            if (voucherIds.isEmpty()) {
                return 0;
            }
            List<Voucher> vouchers = voucherService.listByIds(voucherIds);
            Map<Long, Voucher> voucherMap = vouchers == null ? Collections.emptyMap() : vouchers.stream()
                    .filter(Objects::nonNull)
                    .filter(v -> v.getId() != null)
                    .collect(Collectors.toMap(Voucher::getId, Function.identity(), (a, b) -> a));

            List<VoucherOrder> orders = voucherOrderMapper.selectList(
                    new QueryWrapper<VoucherOrder>().in("voucher_id", voucherIds)
            );
            Map<Long, List<VoucherOrder>> ordersByVoucher = orders == null ? Collections.emptyMap() : orders.stream()
                    .filter(Objects::nonNull)
                    .filter(o -> o.getVoucherId() != null && o.getUserId() != null)
                    .collect(Collectors.groupingBy(VoucherOrder::getVoucherId));

            int count = 0;
            for (SeckillVoucher sv : seckillVouchers) {
                if (sv == null || sv.getVoucherId() == null) {
                    continue;
                }
                Long vid = sv.getVoucherId();
                int safeStock = sv.getStock() == null ? 0 : Math.max(0, sv.getStock());
                int safeInitStock = (sv.getInitStock() != null && sv.getInitStock() > 0)
                        ? sv.getInitStock()
                        : safeStock;

                // SETNX 写入库存，避免覆盖线上已发生的预扣库存
                stringRedisTemplate.opsForValue().setIfAbsent(
                        RedisConstants.SECKILL_STOCK_KEY + vid,
                        String.valueOf(safeStock)
                );

                Voucher base = voucherMap.get(vid);
                Map<String, String> meta = new HashMap<>(6);
                meta.put("status", String.valueOf(base != null && base.getStatus() != null ? base.getStatus() : 1));
                meta.put("initStock", String.valueOf(safeInitStock));
                if (sv.getBeginTime() != null) {
                    meta.put("beginTime", String.valueOf(toEpochMillis(sv.getBeginTime())));
                }
                if (sv.getEndTime() != null) {
                    meta.put("endTime", String.valueOf(toEpochMillis(sv.getEndTime())));
                }
                stringRedisTemplate.opsForHash().putAll(RedisConstants.SECKILL_META_KEY + vid, meta);

                List<VoucherOrder> vOrders = ordersByVoucher.get(vid);
                if (vOrders != null && !vOrders.isEmpty()) {
                    String[] userIds = vOrders.stream()
                            .map(o -> o.getUserId().toString())
                            .distinct()
                            .toArray(String[]::new);
                    if (userIds.length > 0) {
                        stringRedisTemplate.opsForSet().add(RedisConstants.SECKILL_ORDER_KEY + vid, userIds);
                    }
                }
                count++;
            }
            return count;
        } catch (Exception e) {
            log.warn("启动预热秒杀库存与资格集合失败，已降级跳过", e);
            return 0;
        }
    }

    int warmupBlogsAndHotRankSafely() {
        try {
            List<Blog> blogs = blogService.list();
            if (blogs == null || blogs.isEmpty()) {
                return 0;
            }
            LocalDateTime now = LocalDateTime.now();
            Set<ZSetOperations.TypedTuple<String>> hotTuples = new HashSet<>(blogs.size());
            long baseMillis = System.currentTimeMillis() - 3600_000L;

            for (Blog blog : blogs) {
                if (blog == null || blog.getId() == null) {
                    continue;
                }
                double hotScore = computeHotScore(blog, now);
                hotTuples.add(new DefaultTypedTuple<>(blog.getId().toString(), hotScore));

                int liked = blog.getLiked() == null ? 0 : blog.getLiked();
                if (liked > 0) {
                    String likedKey = RedisConstants.BLOG_LIKED_KEY + blog.getId();
                    if (!Boolean.TRUE.equals(stringRedisTemplate.hasKey(likedKey))) {
                        int seedSize = Math.min(liked, SAMPLE_LIKER_USER_IDS.size());
                        for (int i = 0; i < seedSize; i++) {
                            stringRedisTemplate.opsForZSet().add(
                                    likedKey,
                                    SAMPLE_LIKER_USER_IDS.get(i),
                                    baseMillis + i * 1000L
                            );
                        }
                    }
                }
            }
            if (!hotTuples.isEmpty()) {
                stringRedisTemplate.opsForZSet().add(RedisConstants.BLOG_HOT_KEY, hotTuples);
            }
            return hotTuples.size();
        } catch (Exception e) {
            log.warn("启动预热笔记热榜与点赞集合失败，已降级跳过", e);
            return 0;
        }
    }

    int warmupFanFeedsSafely() {
        try {
            List<Follow> follows = followService.list();
            List<Blog> blogs = blogService.list();
            if (follows == null || follows.isEmpty() || blogs == null || blogs.isEmpty()) {
                return 0;
            }
            Map<Long, List<Blog>> blogsByAuthor = blogs.stream()
                    .filter(Objects::nonNull)
                    .filter(b -> b.getId() != null && b.getUserId() != null)
                    .collect(Collectors.groupingBy(Blog::getUserId));
            Map<Long, List<Follow>> followsByFan = follows.stream()
                    .filter(Objects::nonNull)
                    .filter(f -> f.getUserId() != null && f.getFollowUserId() != null)
                    .collect(Collectors.groupingBy(Follow::getUserId));

            int inboxCount = 0;
            for (Map.Entry<Long, List<Follow>> entry : followsByFan.entrySet()) {
                String feedKey = RedisConstants.FEED_KEY + entry.getKey();
                if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(feedKey))) {
                    continue;
                }
                Set<ZSetOperations.TypedTuple<String>> feedTuples = new HashSet<>();
                for (Follow f : entry.getValue()) {
                    List<Blog> authorBlogs = blogsByAuthor.get(f.getFollowUserId());
                    if (authorBlogs == null) {
                        continue;
                    }
                    for (Blog b : authorBlogs) {
                        long score = b.getCreateTime() != null
                                ? toEpochMillis(b.getCreateTime())
                                : System.currentTimeMillis();
                        feedTuples.add(new DefaultTypedTuple<>(b.getId().toString(), (double) score));
                    }
                }
                if (!feedTuples.isEmpty()) {
                    stringRedisTemplate.opsForZSet().add(feedKey, feedTuples);
                    inboxCount++;
                }
            }
            return inboxCount;
        } catch (Exception e) {
            log.warn("启动预热关注收件箱失败，已降级跳过", e);
            return 0;
        }
    }

    int warmupCurrentMonthSignsSafely() {
        if (userSignMapper == null) {
            return 0;
        }
        try {
            LocalDate today = LocalDate.now();
            LocalDate monthStart = today.withDayOfMonth(1);
            List<UserSign> signs = userSignMapper.selectList(new QueryWrapper<UserSign>()
                    .select("user_id", "sign_date")
                    .ge("sign_date", monthStart)
                    .le("sign_date", today));
            if (signs == null || signs.isEmpty()) {
                return 0;
            }
            Map<Long, Set<Integer>> daysByUser = new HashMap<>();
            for (UserSign s : signs) {
                if (s == null || s.getUserId() == null || s.getSignDate() == null) {
                    continue;
                }
                int day = s.getSignDate().getDayOfMonth();
                if (day >= 1 && day <= today.getDayOfMonth()) {
                    daysByUser.computeIfAbsent(s.getUserId(), k -> new HashSet<>()).add(day);
                }
            }
            String monthSuffix = today.format(SIGN_MONTH_FORMATTER);
            for (Map.Entry<Long, Set<Integer>> entry : daysByUser.entrySet()) {
                String key = RedisConstants.USER_SIGN_KEY + entry.getKey() + ":" + monthSuffix;
                for (Integer day : entry.getValue()) {
                    stringRedisTemplate.opsForValue().setBit(key, day - 1, true);
                }
                stringRedisTemplate.expire(key, RedisConstants.USER_SIGN_TTL_DAYS, TimeUnit.DAYS);
            }
            return daysByUser.size();
        } catch (Exception e) {
            log.warn("启动预热当月签到 BitMap 失败，已降级跳过（首次查询时将按需回源重建）", e);
            return 0;
        }
    }

    public static double computeHotScore(Blog blog, LocalDateTime now) {
        int liked = blog.getLiked() == null ? 0 : Math.max(0, blog.getLiked());
        int comments = blog.getComments() == null ? 0 : Math.max(0, blog.getComments());
        int favorites = blog.getFavorites() == null ? 0 : Math.max(0, blog.getFavorites());
        double rawWeight = liked * 2.0D + comments * 4.0D + favorites * 3.0D + 10.0D;
        double ageHours = 1.0D;
        if (blog.getCreateTime() != null && now != null && now.isAfter(blog.getCreateTime())) {
            ageHours = Math.max(0.0D, Duration.between(blog.getCreateTime(), now).toMinutes() / 60.0D);
        }
        return rawWeight / Math.pow(ageHours + 2.0D, 1.15D);
    }

    private boolean isValidCoord(Double x, Double y) {
        return x != null && y != null
                && !Double.isNaN(x) && !Double.isNaN(y)
                && x >= -180.0D && x <= 180.0D
                && y >= -85.05112878D && y <= 85.05112878D;
    }

    private long toEpochMillis(LocalDateTime time) {
        return time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
}
