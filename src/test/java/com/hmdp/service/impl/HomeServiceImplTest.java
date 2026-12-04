package com.hmdp.service.impl;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.hmdp.controller.UserController;
import com.hmdp.dto.HomeFeedDTO;
import com.hmdp.dto.PublicUserInfoDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Banner;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Shop;
import com.hmdp.entity.ShopType;
import com.hmdp.entity.UserInfo;
import com.hmdp.entity.Voucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.VoucherMapper;
import com.hmdp.service.IBannerService;
import com.hmdp.service.IBlogService;
import com.hmdp.service.IShopService;
import com.hmdp.service.IShopTypeService;
import com.hmdp.service.IUserInfoService;
import com.hmdp.utils.CacheClient;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.RedisData;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.HyperLogLogOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class HomeServiceImplTest {

    private StringRedisTemplate stringRedisTemplate;
    private ValueOperations<String, String> valueOps;
    private HyperLogLogOperations<String, String> hllOps;
    private ZSetOperations<String, String> zSetOps;
    private RedissonClient redissonClient;
    private CacheClient cacheClient;
    private IBannerService bannerService;
    private IShopTypeService shopTypeService;
    private IShopService shopService;
    private IBlogService blogService;
    private VoucherMapper voucherMapper;
    private VoucherServiceImpl voucherService;
    private HomeServiceImpl homeService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        stringRedisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        hllOps = mock(HyperLogLogOperations.class);
        zSetOps = mock(ZSetOperations.class);
        redissonClient = mock(RedissonClient.class);
        RLock lock = mock(RLock.class);

        when(stringRedisTemplate.opsForValue()).thenReturn(valueOps);
        when(stringRedisTemplate.opsForHyperLogLog()).thenReturn(hllOps);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOps);
        when(redissonClient.getLock(anyString())).thenReturn(lock);

        cacheClient = new CacheClient(stringRedisTemplate, redissonClient);
        bannerService = mock(IBannerService.class);
        shopTypeService = mock(IShopTypeService.class);
        shopService = mock(IShopService.class);
        blogService = mock(IBlogService.class);
        voucherMapper = mock(VoucherMapper.class);

        voucherService = new VoucherServiceImpl();
        ReflectionTestUtils.setField(voucherService, "stringRedisTemplate", stringRedisTemplate);

        homeService = new HomeServiceImpl();
        ReflectionTestUtils.setField(homeService, "cacheClient", cacheClient);
        ReflectionTestUtils.setField(homeService, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(homeService, "bannerService", bannerService);
        ReflectionTestUtils.setField(homeService, "shopTypeService", shopTypeService);
        ReflectionTestUtils.setField(homeService, "shopService", shopService);
        ReflectionTestUtils.setField(homeService, "blogService", blogService);
        ReflectionTestUtils.setField(homeService, "voucherMapper", voucherMapper);
        ReflectionTestUtils.setField(homeService, "voucherService", voucherService);
    }

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
        cacheClient.destroy();
    }

    @Test
    void queryHomeFeed_overlaysRealtimeStockAndUvOnCachedLogicalData() {
        Banner banner = new Banner().setId(1L).setTitle("秋日咖啡企划").setImage("/imgs/seed/photos/hero-coffee-bar.jpg");
        ShopType type = new ShopType().setId(1L).setName("精品咖啡").setIcon("/imgs/seed/types/type-1.svg");
        Voucher drop = new Voucher().setId(10L).setShopId(1L).setTitle("手冲礼遇").setType(1)
                .setPayValue(6800L).setActualValue(11800L).setStock(50).setInitStock(100);
        Shop shop = new Shop().setId(1L).setName("隅光手冲").setAvgPrice(58L).setScore(49).setFeatured(true);
        Blog blog = new Blog().setId(20L).setShopId(1L).setUserId(2L).setTitle("天目里手冲").setCoverWidth(896).setCoverHeight(1200);

        HomeFeedDTO snapshot = new HomeFeedDTO(
                Collections.singletonList(banner),
                Collections.singletonList(type),
                Collections.singletonList(drop),
                Collections.singletonList(shop),
                Collections.singletonList(blog),
                0L,
                1000L
        );
        RedisData redisData = new RedisData();
        redisData.setExpireTime(LocalDateTime.now().plusMinutes(10));
        redisData.setData(snapshot);

        when(valueOps.get(RedisConstants.CACHE_HOME_KEY + "feed")).thenReturn(JSONUtil.toJsonStr(redisData));
        when(valueOps.multiGet(Collections.singletonList(RedisConstants.SECKILL_STOCK_KEY + 10L)))
                .thenReturn(Collections.singletonList("19"));
        when(hllOps.size(anyString())).thenReturn(42L);

        Result res = homeService.queryHomeFeed("127.0.0.1");
        assertTrue(res.getSuccess());
        HomeFeedDTO actual = (HomeFeedDTO) res.getData();
        assertNotNull(actual);
        assertEquals(1, actual.getBanners().size());
        assertEquals(19, actual.getLiveDrops().get(0).getStock());
        assertEquals(100, actual.getLiveDrops().get(0).getInitStock());
        assertEquals(42L, actual.getTodayUv());
        verify(blogService, times(1)).enrichBlogList(anyList());
    }

    @Test
    void jacksonSerializesIdsAsStringsWhileKeepingNumericMetricsAsNumbers() throws Exception {
        long unsafeJsOrderId = 667458529484800005L;
        VoucherOrder order = new VoucherOrder()
                .setId(unsafeJsOrderId)
                .setUserId(1001L)
                .setVoucherId(88L)
                .setStatus(1);
        Shop shop = new Shop()
                .setId(1L)
                .setTypeId(2L)
                .setAvgPrice(268L)
                .setScore(49);

        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        JsonNode orderNode = mapper.readTree(mapper.writeValueAsString(order));
        assertTrue(orderNode.get("id").isTextual());
        assertEquals("667458529484800005", orderNode.get("id").asText());
        assertTrue(orderNode.get("userId").isTextual());
        assertTrue(orderNode.get("status").isNumber());

        JsonNode shopNode = mapper.readTree(mapper.writeValueAsString(shop));
        assertTrue(shopNode.get("id").isTextual());
        assertTrue(shopNode.get("avgPrice").isNumber());
        assertEquals(268L, shopNode.get("avgPrice").asLong());
    }

    @Test
    void userInfoEndpointMasksPrivateFieldsForAnonymousOrOtherUsers() {
        IUserInfoService userInfoService = mock(IUserInfoService.class);
        UserInfo full = new UserInfo()
                .setUserId(2L)
                .setCity("杭州")
                .setIntroduce("建筑摄影师")
                .setFans(96)
                .setFollowee(5)
                .setGender(false)
                .setBirthday(LocalDate.of(1997, 9, 16))
                .setCredits(210)
                .setLevel(true);
        when(userInfoService.getById(2L)).thenReturn(full);

        UserController controller = new UserController();
        ReflectionTestUtils.setField(controller, "userInfoService", userInfoService);

        // 访客访问：只返回 PublicUserInfoDTO
        Result guestRes = controller.info(2L);
        assertTrue(guestRes.getData() instanceof PublicUserInfoDTO);
        PublicUserInfoDTO pub = (PublicUserInfoDTO) guestRes.getData();
        assertEquals("杭州", pub.getCity());
        assertEquals(96, pub.getFans());

        // 本人访问：返回完整 UserInfo
        UserDTO owner = new UserDTO();
        owner.setId(2L);
        UserHolder.saveUser(owner);
        Result ownerRes = controller.info(2L);
        assertTrue(ownerRes.getData() instanceof UserInfo);
        assertEquals(210, ((UserInfo) ownerRes.getData()).getCredits());
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryBlogOfShopReturnsPagedBlogsWithTotal() {
        com.hmdp.mapper.BlogMapper blogMapper = mock(com.hmdp.mapper.BlogMapper.class);
        BlogServiceImpl realBlogService = new BlogServiceImpl();
        ReflectionTestUtils.setField(realBlogService, "baseMapper", blogMapper);
        ReflectionTestUtils.setField(realBlogService, "userService", mock(com.hmdp.service.IUserService.class));
        ReflectionTestUtils.setField(realBlogService, "stringRedisTemplate", stringRedisTemplate);

        Page<Blog> page = new Page<>(1, 10);
        page.setTotal(1L);
        page.setRecords(Collections.singletonList(new Blog().setId(5L).setShopId(1L).setTitle("探店1")));
        when(blogMapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenReturn(page);

        Result res = realBlogService.queryBlogOfShop(1L, 1);
        assertTrue(res.getSuccess());
        assertEquals(1L, res.getTotal());
    }
}
