package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.HomeFeedDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Banner;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Shop;
import com.hmdp.entity.ShopType;
import com.hmdp.entity.Voucher;
import com.hmdp.mapper.VoucherMapper;
import com.hmdp.service.IBannerService;
import com.hmdp.service.IBlogService;
import com.hmdp.service.IHomeService;
import com.hmdp.service.IShopService;
import com.hmdp.service.IShopTypeService;
import com.hmdp.utils.CacheClient;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Slf4j
@Service
public class HomeServiceImpl implements IHomeService {

    private static final DateTimeFormatter DAY_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final String HOME_CACHE_ID = "feed";
    private static final int FEATURED_SHOP_LIMIT = 6;
    private static final int DROP_VOUCHER_LIMIT = 6;
    private static final int HOME_BLOG_LIMIT = 12;

    @Resource
    private CacheClient cacheClient;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private IBannerService bannerService;
    @Resource
    private IShopTypeService shopTypeService;
    @Resource
    private IShopService shopService;
    @Resource
    private IBlogService blogService;
    @Resource
    private VoucherMapper voucherMapper;
    @Resource
    private VoucherServiceImpl voucherService;

    @Override
    public Result queryHomeFeed(String clientFingerprint) {
        HomeFeedDTO cached = cacheClient.queryWithLogicalExpire(
                RedisConstants.CACHE_HOME_KEY,
                RedisConstants.LOCK_HOME_KEY,
                HOME_CACHE_ID,
                HomeFeedDTO.class,
                id -> loadHomeFeedFromDb(),
                null,
                RedisConstants.CACHE_HOME_TTL,
                TimeUnit.MINUTES
        );
        if (cached == null) {
            cached = loadHomeFeedFromDb();
        }

        // 复制可变列表并在外层叠加实时库存、当前用户点赞态与 HyperLogLog UV
        List<Voucher> liveDrops = copyList(cached.getLiveDrops(), Voucher.class);
        if (voucherService != null && !liveDrops.isEmpty()) {
            voucherService.refreshLiveStockFromRedis(liveDrops);
        }

        List<Blog> hotBlogs = copyList(cached.getHotBlogs(), Blog.class);
        if (blogService != null && !hotBlogs.isEmpty()) {
            blogService.enrichBlogList(hotBlogs);
        }

        HomeFeedDTO result = new HomeFeedDTO();
        result.setBanners(cached.getBanners() == null ? Collections.emptyList() : cached.getBanners());
        result.setTypes(cached.getTypes() == null ? Collections.emptyList() : cached.getTypes());
        result.setLiveDrops(liveDrops);
        result.setFeaturedShops(cached.getFeaturedShops() == null ? Collections.emptyList() : cached.getFeaturedShops());
        result.setHotBlogs(hotBlogs);
        result.setTodayUv(recordAndCountTodayUv(clientFingerprint));
        result.setServerNowMillis(System.currentTimeMillis());
        return Result.ok(result);
    }

    @SuppressWarnings("unchecked")
    HomeFeedDTO loadHomeFeedFromDb() {
        List<Banner> banners = bannerService == null
                ? Collections.emptyList()
                : bannerService.listActiveBanners();

        List<ShopType> types = Collections.emptyList();
        if (shopTypeService != null) {
            Result typeRes = shopTypeService.queryList();
            if (typeRes != null && typeRes.getData() instanceof List) {
                types = (List<ShopType>) typeRes.getData();
            }
        }

        List<Voucher> drops = Collections.emptyList();
        if (voucherMapper != null) {
            try {
                List<Voucher> queried = voucherMapper.queryDropVouchers(DROP_VOUCHER_LIMIT);
                if (queried != null) {
                    drops = queried;
                }
            } catch (Exception e) {
                log.warn("查询首页限时好价券失败，降级为空列表", e);
            }
        }

        List<Shop> featuredShops = loadFeaturedShops();
        List<Blog> hotBlogs = loadHotBlogsSnapshot();

        HomeFeedDTO dto = new HomeFeedDTO();
        dto.setBanners(banners);
        dto.setTypes(types);
        dto.setLiveDrops(drops);
        dto.setFeaturedShops(featuredShops);
        dto.setHotBlogs(hotBlogs);
        dto.setTodayUv(0L);
        dto.setServerNowMillis(System.currentTimeMillis());
        return dto;
    }

    private List<Shop> loadFeaturedShops() {
        if (shopService == null) {
            return Collections.emptyList();
        }
        try {
            Page<Shop> page = shopService.page(
                    new Page<>(1, FEATURED_SHOP_LIMIT),
                    new QueryWrapper<Shop>()
                            .orderByDesc("featured")
                            .orderByDesc("score")
                            .orderByDesc("sold")
                            .orderByAsc("id")
            );
            return page == null || page.getRecords() == null
                    ? Collections.emptyList()
                    : page.getRecords();
        } catch (Exception e) {
            log.warn("查询首页精选商户失败，回退按评分排序查询", e);
            Page<Shop> fallback = shopService.page(
                    new Page<>(1, FEATURED_SHOP_LIMIT),
                    new QueryWrapper<Shop>().orderByDesc("score").orderByAsc("id")
            );
            return fallback == null || fallback.getRecords() == null
                    ? Collections.emptyList()
                    : fallback.getRecords();
        }
    }

    private List<Blog> loadHotBlogsSnapshot() {
        if (blogService == null) {
            return Collections.emptyList();
        }
        // 优先读取时间衰减热榜 ZSet，若为空则回退至数据库按点赞倒序查询
        if (stringRedisTemplate != null) {
            try {
                Set<String> hotIds = stringRedisTemplate.opsForZSet()
                        .reverseRange(RedisConstants.BLOG_HOT_KEY, 0, HOME_BLOG_LIMIT - 1);
                if (hotIds != null && !hotIds.isEmpty()) {
                    List<Long> ids = new ArrayList<>(hotIds.size());
                    for (String raw : hotIds) {
                        if (StrUtil.isNotBlank(raw)) {
                            try {
                                ids.add(Long.valueOf(raw.trim()));
                            } catch (NumberFormatException ignored) {
                            }
                        }
                    }
                    if (!ids.isEmpty()) {
                        String idStr = StrUtil.join(",", ids);
                        List<Blog> ordered = blogService.list(new QueryWrapper<Blog>()
                                .in("id", ids)
                                .last("ORDER BY FIELD(id," + idStr + ")"));
                        if (ordered != null && !ordered.isEmpty()) {
                            return ordered;
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("从 Redis blog:hot 读取热榜笔记失败，回退数据库查询", e);
            }
        }

        Page<Blog> page = blogService.page(
                new Page<>(1, HOME_BLOG_LIMIT),
                new QueryWrapper<Blog>().orderByDesc("liked").orderByDesc("id")
        );
        return page == null || page.getRecords() == null
                ? Collections.emptyList()
                : page.getRecords();
    }

    private long recordAndCountTodayUv(String clientFingerprint) {
        if (stringRedisTemplate == null) {
            return 0L;
        }
        try {
            String uvKey = RedisConstants.UV_SITE_KEY + LocalDate.now().format(DAY_FORMATTER);
            UserDTO user = UserHolder.getUser();
            String member = (user != null && user.getId() != null)
                    ? "u:" + user.getId()
                    : "g:" + (StrUtil.isBlank(clientFingerprint) ? "anonymous" : clientFingerprint.trim());
            stringRedisTemplate.opsForHyperLogLog().add(uvKey, member);
            stringRedisTemplate.expire(uvKey, 2, TimeUnit.DAYS);
            Long size = stringRedisTemplate.opsForHyperLogLog().size(uvKey);
            return size == null ? 0L : size;
        } catch (Exception e) {
            log.warn("统计全站 HyperLogLog UV 失败，降级返回 0", e);
            return 0L;
        }
    }

    private <T> List<T> copyList(List<T> source, Class<T> clazz) {
        if (source == null || source.isEmpty()) {
            return Collections.emptyList();
        }
        return source.stream()
                .map(item -> item == null ? null : BeanUtil.copyProperties(item, clazz))
                .collect(Collectors.toList());
    }
}
