package com.hmdp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.controller.UploadController;
import com.hmdp.dto.Result;
import com.hmdp.dto.SearchResultDTO;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Favorite;
import com.hmdp.entity.Shop;
import com.hmdp.entity.User;
import com.hmdp.mapper.BlogMapper;
import com.hmdp.mapper.FavoriteMapper;
import com.hmdp.service.IBlogService;
import com.hmdp.service.IFollowService;
import com.hmdp.service.IShopService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.HyperLogLogOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.test.util.ReflectionTestUtils;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CommunityPhase3Test {

    @TempDir
    Path tempDir;

    private BlogMapper blogMapper;
    private FavoriteMapper favoriteMapper;
    private IUserService userService;
    private IShopService shopService;
    private IFollowService followService;
    private StringRedisTemplate stringRedisTemplate;
    private ZSetOperations<String, String> zSetOperations;
    private HyperLogLogOperations<String, String> hllOperations;
    private BlogServiceImpl blogService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        blogMapper = mock(BlogMapper.class);
        favoriteMapper = mock(FavoriteMapper.class);
        userService = mock(IUserService.class);
        shopService = mock(IShopService.class);
        followService = mock(IFollowService.class);
        stringRedisTemplate = mock(StringRedisTemplate.class);
        zSetOperations = mock(ZSetOperations.class);
        hllOperations = mock(HyperLogLogOperations.class);

        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(stringRedisTemplate.opsForHyperLogLog()).thenReturn(hllOperations);

        blogService = new BlogServiceImpl();
        ReflectionTestUtils.setField(blogService, "baseMapper", blogMapper);
        ReflectionTestUtils.setField(blogService, "favoriteMapper", favoriteMapper);
        ReflectionTestUtils.setField(blogService, "userService", userService);
        ReflectionTestUtils.setField(blogService, "shopService", shopService);
        ReflectionTestUtils.setField(blogService, "followService", followService);
        ReflectionTestUtils.setField(blogService, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(blogService, "uploadController", new UploadController(tempDir.toString()));
    }

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryHotBlog_readsFromRedisHotZSetFirstInOrder() {
        when(zSetOperations.reverseRange(RedisConstants.BLOG_HOT_KEY, 0, 9))
                .thenReturn(new LinkedHashSet<>(Arrays.asList("22", "11")));
        Blog b22 = new Blog().setId(22L).setUserId(1L).setTitle("热榜第一");
        Blog b11 = new Blog().setId(11L).setUserId(1L).setTitle("热榜第二");
        when(blogMapper.selectList(any(QueryWrapper.class))).thenReturn(Arrays.asList(b22, b11));
        when(userService.listByIds(anyCollection()))
                .thenReturn(Collections.singletonList(new User().setId(1L).setNickName("林深")));

        Result res = blogService.queryHotBlog(1);
        assertTrue(res.getSuccess());
        List<Blog> list = (List<Blog>) res.getData();
        assertEquals(2, list.size());
        assertEquals(22L, list.get(0).getId());
        verify(blogMapper, never()).selectPage(any(), any());
    }

    @Test
    void queryBlogById_recordsHyperLogLogUvAndAddsToViews() {
        Blog blog = new Blog().setId(30L).setUserId(2L).setViews(100);
        when(blogMapper.selectById(30L)).thenReturn(blog);
        when(hllOperations.size(RedisConstants.UV_BLOG_KEY + 30L)).thenReturn(15L);
        when(userService.listByIds(anyCollection()))
                .thenReturn(Collections.singletonList(new User().setId(2L).setNickName("探店官")));

        Result res = blogService.queryBlogById(30L, "10.0.0.1");
        assertTrue(res.getSuccess());
        Blog data = (Blog) res.getData();
        assertEquals(115, data.getViews());
        verify(hllOperations).add(RedisConstants.UV_BLOG_KEY + 30L, "g:10.0.0.1");
    }

    @Test
    @SuppressWarnings("unchecked")
    void saveBlog_honorsClientCoverDimensionsAndFallsBackToImageIOForPng() throws Exception {
        UserDTO u = new UserDTO();
        u.setId(3L);
        UserHolder.saveUser(u);

        doAnswer(inv -> {
            Blog arg = inv.getArgument(0);
            arg.setId(501L);
            return 1;
        }).when(blogMapper).insert(any(Blog.class));
        when(followService.list(any(QueryWrapper.class))).thenReturn(Collections.emptyList());

        // 1. WebP image: frontend-measured coverWidth/coverHeight preserved (F6)
        Blog webpBlog = new Blog();
        webpBlog.setShopId(1L);
        webpBlog.setTitle("天目里手冲");
        webpBlog.setContent("好喝");
        webpBlog.setImages("/blogs/1/2/cover.webp");
        webpBlog.setCoverWidth(1080);
        webpBlog.setCoverHeight(1440);
        webpBlog.setTags("#手冲咖啡，天目里,手冲咖啡");

        Result res1 = blogService.saveBlog(webpBlog);
        assertTrue(res1.getSuccess());
        assertEquals(1080, webpBlog.getCoverWidth());
        assertEquals(1440, webpBlog.getCoverHeight());
        assertEquals("手冲咖啡,天目里", webpBlog.getTags());
        verify(zSetOperations, atLeastOnce()).add(eq(RedisConstants.BLOG_HOT_KEY), anySet());

        // 2. Local PNG missing coverWidth/coverHeight -> ImageIO probes real dimensions
        Path pngPath = tempDir.resolve("blogs/0/0/sample.png");
        Files.createDirectories(pngPath.getParent());
        BufferedImage img = new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB);
        ImageIO.write(img, "png", pngPath.toFile());

        Blog pngBlog = new Blog();
        pngBlog.setShopId(1L);
        pngBlog.setTitle("PNG兜底");
        pngBlog.setContent("测试");
        pngBlog.setImages("/blogs/0/0/sample.png");

        Result res2 = blogService.saveBlog(pngBlog);
        assertTrue(res2.getSuccess());
        assertEquals(640, pngBlog.getCoverWidth());
        assertEquals(480, pngBlog.getCoverHeight());
    }

    @Test
    @SuppressWarnings("unchecked")
    void favoriteService_togglesIdempotentlyUpdatesBlogCountAndRefreshesHotScore() {
        UserDTO u = new UserDTO();
        u.setId(9L);
        UserHolder.saveUser(u);

        IBlogService mockBlogService = mock(IBlogService.class);
        FavoriteServiceImpl favoriteService = new FavoriteServiceImpl();
        ReflectionTestUtils.setField(favoriteService, "baseMapper", favoriteMapper);
        ReflectionTestUtils.setField(favoriteService, "shopService", shopService);
        ReflectionTestUtils.setField(favoriteService, "blogService", mockBlogService);

        Blog blog = new Blog().setId(77L).setFavorites(4);
        when(mockBlogService.getById(77L)).thenReturn(blog);
        when(favoriteMapper.delete(any(QueryWrapper.class))).thenReturn(0, 1);
        when(favoriteMapper.insert(any(Favorite.class))).thenReturn(1);

        // Add favorite
        Result addRes = favoriteService.toggleFavorite(Favorite.TYPE_BLOG, 77L);
        assertTrue(addRes.getSuccess());
        Map<String, Object> addData = (Map<String, Object>) addRes.getData();
        assertEquals(true, addData.get("isFavorite"));
        assertEquals(5, addData.get("favorites"));
        verify(mockBlogService).update(any(UpdateWrapper.class));
        verify(mockBlogService).refreshBlogHotScoreSafely(77L);

        // Remove favorite
        Result removeRes = favoriteService.toggleFavorite(Favorite.TYPE_BLOG, 77L);
        assertTrue(removeRes.getSuccess());
        Map<String, Object> removeData = (Map<String, Object>) removeRes.getData();
        assertEquals(false, removeData.get("isFavorite"));

        // Duplicate insert idempotency
        when(favoriteMapper.delete(any(QueryWrapper.class))).thenReturn(0);
        when(favoriteMapper.insert(any(Favorite.class))).thenThrow(new DuplicateKeyException("dup"));
        Result dupRes = favoriteService.toggleFavorite(Favorite.TYPE_BLOG, 77L);
        assertTrue(dupRes.getSuccess());
        assertEquals(true, ((Map<String, Object>) dupRes.getData()).get("isFavorite"));

        // Batch check
        when(favoriteMapper.selectList(any(QueryWrapper.class)))
                .thenReturn(Collections.singletonList(new Favorite().setTargetId(77L)));
        Result checkRes = favoriteService.checkFavorite(Favorite.TYPE_BLOG, null, Arrays.asList(77L, 88L));
        assertTrue(checkRes.getSuccess());
        Map<String, Boolean> map = (Map<String, Boolean>) checkRes.getData();
        assertEquals(true, map.get("77"));
        assertEquals(false, map.get("88"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchService_aggregatesEntitiesAndRecordsHotKeywords() {
        SearchServiceImpl searchService = new SearchServiceImpl();
        ReflectionTestUtils.setField(searchService, "shopService", shopService);
        ReflectionTestUtils.setField(searchService, "blogService", blogService);
        ReflectionTestUtils.setField(searchService, "userService", userService);
        ReflectionTestUtils.setField(searchService, "stringRedisTemplate", stringRedisTemplate);

        Page<Shop> shopPage = new Page<>(1, 6);
        shopPage.setTotal(1);
        shopPage.setRecords(Collections.singletonList(new Shop().setId(1L).setName("手冲实验室")));
        when(shopService.page(any(Page.class), any(QueryWrapper.class))).thenReturn(shopPage);

        Page<Blog> blogPage = new Page<>(1, 6);
        blogPage.setTotal(0);
        blogPage.setRecords(Collections.emptyList());
        when(blogMapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenReturn(blogPage);

        Page<User> userPage = new Page<>(1, 6);
        userPage.setTotal(1);
        userPage.setRecords(Collections.singletonList(new User().setId(5L).setNickName("手冲达人")));
        when(userService.page(any(Page.class), any(QueryWrapper.class))).thenReturn(userPage);

        Result res = searchService.search("手冲", "all", 1);
        assertTrue(res.getSuccess());
        SearchResultDTO dto = (SearchResultDTO) res.getData();
        assertEquals(1, dto.getShops().size());
        assertEquals(1, dto.getUsers().size());
        verify(zSetOperations).incrementScore(RedisConstants.SEARCH_HOT_KEY, "手冲", 1.0D);

        when(zSetOperations.reverseRange(RedisConstants.SEARCH_HOT_KEY, 0, 7))
                .thenReturn(new LinkedHashSet<>(Arrays.asList("手冲", "法甜")));
        Result hotRes = searchService.queryHotKeywords(8);
        assertTrue(hotRes.getSuccess());
        List<String> hotWords = (List<String>) hotRes.getData();
        assertEquals("手冲", hotWords.get(0));
        assertEquals(8, hotWords.size());
    }
}
