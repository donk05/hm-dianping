package com.hmdp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.dto.ScrollResult;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Follow;
import com.hmdp.entity.User;
import com.hmdp.mapper.BlogMapper;
import com.hmdp.service.IFollowService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.DefaultTypedTuple;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BlogServiceImplTest {

    private BlogMapper blogMapper;
    private IUserService userService;
    private IFollowService followService;
    private StringRedisTemplate stringRedisTemplate;
    private ZSetOperations<String, String> zSetOperations;
    private RedissonClient redissonClient;
    private RLock lock;
    private BlogServiceImpl blogService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        blogMapper = mock(BlogMapper.class);
        userService = mock(IUserService.class);
        followService = mock(IFollowService.class);
        stringRedisTemplate = mock(StringRedisTemplate.class);
        zSetOperations = mock(ZSetOperations.class);
        redissonClient = mock(RedissonClient.class);
        lock = mock(RLock.class);

        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(redissonClient.getLock(anyString())).thenReturn(lock);

        blogService = new BlogServiceImpl();
        ReflectionTestUtils.setField(blogService, "baseMapper", blogMapper);
        ReflectionTestUtils.setField(blogService, "userService", userService);
        ReflectionTestUtils.setField(blogService, "followService", followService);
        ReflectionTestUtils.setField(blogService, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(blogService, "redissonClient", redissonClient);
    }

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryBlogOfFollowComputesOffsetForDistinctTimestamps() {
        loginAs(1L);
        Set<ZSetOperations.TypedTuple<String>> tuples = new LinkedHashSet<>(Arrays.asList(
                new DefaultTypedTuple<>("10", 5000.0D),
                new DefaultTypedTuple<>("9", 4000.0D)
        ));
        when(zSetOperations.reverseRangeByScoreWithScores(RedisConstants.FEED_KEY + 1L, 0, 9999L, 0, 2))
                .thenReturn(tuples);

        Blog b10 = buildBlog(10L, 100L, "笔记10");
        Blog b9 = buildBlog(9L, 200L, "笔记9");
        when(blogMapper.selectList(any(QueryWrapper.class))).thenReturn(Arrays.asList(b10, b9));
        when(userService.listByIds(any(Collection.class))).thenReturn(Arrays.asList(
                buildUser(100L, "作者A", "/a.png"),
                buildUser(200L, "作者B", "/b.png")
        ));
        when(stringRedisTemplate.executePipelined(any(SessionCallback.class)))
                .thenReturn(Arrays.asList(1000.0D, null));

        Result result = blogService.queryBlogOfFollow(9999L, 0);

        assertTrue(result.getSuccess());
        ScrollResult scroll = (ScrollResult) result.getData();
        assertNotNull(scroll);
        assertEquals(4000L, scroll.getMinTime());
        assertEquals(1, scroll.getOffset());
        List<Blog> blogs = (List<Blog>) scroll.getList();
        assertEquals(2, blogs.size());
        assertEquals("作者A", blogs.get(0).getName());
        assertTrue(blogs.get(0).getIsLike());
        assertEquals("作者B", blogs.get(1).getName());
        assertFalse(blogs.get(1).getIsLike());
        verify(userService, times(1)).listByIds(any(Collection.class));
        verify(userService, never()).getById(anyLong());
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryBlogOfFollowComputesOffsetForSamePageAndCrossPageDuplicateTimestamps() {
        loginAs(1L);
        Set<ZSetOperations.TypedTuple<String>> page1Tuples = new LinkedHashSet<>(Arrays.asList(
                new DefaultTypedTuple<>("10", 5000.0D),
                new DefaultTypedTuple<>("9", 5000.0D)
        ));
        when(zSetOperations.reverseRangeByScoreWithScores(RedisConstants.FEED_KEY + 1L, 0, 9999L, 0, 2))
                .thenReturn(page1Tuples);
        when(blogMapper.selectList(any(QueryWrapper.class))).thenReturn(Arrays.asList(
                buildBlog(10L, 100L, "笔记10"),
                buildBlog(9L, 100L, "笔记9")
        ));
        when(userService.listByIds(any(Collection.class)))
                .thenReturn(Collections.singletonList(buildUser(100L, "作者A", "/a.png")));
        when(stringRedisTemplate.executePipelined(any(SessionCallback.class)))
                .thenReturn(Arrays.asList(null, null));

        ScrollResult page1 = (ScrollResult) blogService.queryBlogOfFollow(9999L, 0).getData();
        assertEquals(5000L, page1.getMinTime());
        assertEquals(2, page1.getOffset());

        // 下一页仍全是 5000ms，需在原有 offset=2 基础上累加为 4，防止死循环
        Set<ZSetOperations.TypedTuple<String>> page2Tuples = new LinkedHashSet<>(Arrays.asList(
                new DefaultTypedTuple<>("8", 5000.0D),
                new DefaultTypedTuple<>("7", 5000.0D)
        ));
        when(zSetOperations.reverseRangeByScoreWithScores(RedisConstants.FEED_KEY + 1L, 0, 5000L, 2, 2))
                .thenReturn(page2Tuples);

        ScrollResult page2 = (ScrollResult) blogService.queryBlogOfFollow(5000L, 2).getData();
        assertEquals(5000L, page2.getMinTime());
        assertEquals(4, page2.getOffset());
    }

    @Test
    void queryBlogOfFollowReturnsEmptyScrollResultWhenInboxEmpty() {
        loginAs(1L);
        when(zSetOperations.reverseRangeByScoreWithScores(RedisConstants.FEED_KEY + 1L, 0, 8888L, 0, 2))
                .thenReturn(Collections.emptySet());

        Result result = blogService.queryBlogOfFollow(8888L, 0);

        assertTrue(result.getSuccess());
        ScrollResult scroll = (ScrollResult) result.getData();
        assertNotNull(scroll);
        assertTrue(scroll.getList().isEmpty());
        assertEquals(8888L, scroll.getMinTime());
        assertEquals(0, scroll.getOffset());
    }

    @Test
    @SuppressWarnings("unchecked")
    void likeBlogTogglesLikeAndUnlikeWithUnderflowProtectionAndWatchdogLock() throws Exception {
        loginAs(7L);
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(blogMapper.selectById(100L)).thenReturn(buildBlog(100L, 2L, "火锅探店"));
        when(blogMapper.update(eq(null), any(UpdateWrapper.class))).thenReturn(1);

        // 1. 首次点赞
        when(zSetOperations.score(RedisConstants.BLOG_LIKED_KEY + 100L, "7")).thenReturn(null);
        Result likeResult = blogService.likeBlog(100L);
        assertTrue(likeResult.getSuccess());

        ArgumentCaptor<UpdateWrapper<Blog>> likeCaptor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(blogMapper, times(1)).update(eq(null), likeCaptor.capture());
        assertEquals("liked = IFNULL(liked, 0) + 1", likeCaptor.getValue().getSqlSet());
        verify(zSetOperations).add(eq(RedisConstants.BLOG_LIKED_KEY + 100L), eq("7"), anyDouble());

        // 2. 再次点击取消点赞（校验无符号防下溢 CASE WHEN SQL）
        when(zSetOperations.score(RedisConstants.BLOG_LIKED_KEY + 100L, "7")).thenReturn(123456.0D);
        Result unlikeResult = blogService.likeBlog(100L);
        assertTrue(unlikeResult.getSuccess());

        ArgumentCaptor<UpdateWrapper<Blog>> unlikeCaptor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(blogMapper, times(2)).update(eq(null), unlikeCaptor.capture());
        assertEquals(
                "liked = CASE WHEN liked IS NOT NULL AND liked > 0 THEN liked - 1 ELSE 0 END",
                unlikeCaptor.getAllValues().get(1).getSqlSet()
        );
        verify(zSetOperations).remove(RedisConstants.BLOG_LIKED_KEY + 100L, "7");
        verify(redissonClient, times(2)).getLock(RedisConstants.LOCK_BLOG_LIKE_KEY + "100:7");
        verify(lock, times(2)).unlock();
    }

    @Test
    @SuppressWarnings("unchecked")
    void likeBlogSerializesConcurrentDoubleClickWithoutDriftOrUnderflow() throws Exception {
        ReentrantLock realLock = new ReentrantLock();
        AtomicBoolean redisLiked = new AtomicBoolean(false);
        AtomicInteger dbLiked = new AtomicInteger(0);

        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS)))
                .thenAnswer(inv -> realLock.tryLock(inv.getArgument(0), inv.getArgument(1)));
        when(lock.isHeldByCurrentThread()).thenAnswer(inv -> realLock.isHeldByCurrentThread());
        doAnswer(inv -> {
            realLock.unlock();
            return null;
        }).when(lock).unlock();

        when(blogMapper.selectById(200L)).thenReturn(buildBlog(200L, 2L, "甜品店"));
        when(zSetOperations.score(RedisConstants.BLOG_LIKED_KEY + 200L, "9"))
                .thenAnswer(inv -> redisLiked.get() ? 1000.0D : null);
        when(blogMapper.update(eq(null), any(UpdateWrapper.class))).thenAnswer(inv -> {
            UpdateWrapper<Blog> wrapper = inv.getArgument(1);
            if (wrapper.getSqlSet().contains("+ 1")) {
                dbLiked.incrementAndGet();
            } else {
                dbLiked.updateAndGet(v -> v > 0 ? v - 1 : 0);
            }
            return 1;
        });
        when(zSetOperations.add(eq(RedisConstants.BLOG_LIKED_KEY + 200L), eq("9"), anyDouble())).thenAnswer(inv -> {
            redisLiked.set(true);
            return true;
        });
        when(zSetOperations.remove(RedisConstants.BLOG_LIKED_KEY + 200L, "9")).thenAnswer(inv -> {
            redisLiked.set(false);
            return 1L;
        });

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Result> task = () -> {
                loginAs(9L);
                try {
                    return blogService.likeBlog(200L);
                } finally {
                    UserHolder.removeUser();
                }
            };
            List<Future<Result>> futures = pool.invokeAll(Arrays.asList(task, task));
            for (Future<Result> future : futures) {
                assertTrue(future.get().getSuccess());
            }
        } finally {
            pool.shutdownNow();
        }

        // 并发双击串行化：一次点赞 + 一次取消点赞，最终 DB 与 Redis 完全一致且不下溢
        assertEquals(0, dbLiked.get());
        assertFalse(redisLiked.get());
    }

    @Test
    void likeBlogHandlesMissingBlogAndLockTimeoutSafely() throws Exception {
        loginAs(7L);
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(blogMapper.selectById(404L)).thenReturn(null);

        Result missing = blogService.likeBlog(404L);
        assertFalse(missing.getSuccess());
        assertEquals("笔记不存在", missing.getErrorMsg());
        verify(lock, times(1)).unlock();

        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(false);
        Result busy = blogService.likeBlog(404L);
        assertFalse(busy.getSuccess());
        assertEquals("操作过于频繁，请稍后重试", busy.getErrorMsg());
        verify(lock, times(1)).unlock();
    }

    @Test
    @SuppressWarnings("unchecked")
    void saveBlogValidatesParamsAndPushesViaPipelineOnlyAfterCommit() {
        loginAs(5L);

        assertFalse(blogService.saveBlog(null).getSuccess());
        Blog invalid = new Blog();
        invalid.setTitle("标题");
        invalid.setContent("正文");
        invalid.setImages("/imgs/a.jpg");
        assertEquals("请先关联商户", blogService.saveBlog(invalid).getErrorMsg());

        Blog valid = new Blog();
        valid.setShopId(1L);
        valid.setTitle("  周末探店  ");
        valid.setContent("环境很好");
        valid.setImages("/imgs/a.jpg");

        doAnswer(inv -> {
            Blog arg = inv.getArgument(0);
            arg.setId(88L);
            return 1;
        }).when(blogMapper).insert(any(Blog.class));

        Follow f1 = new Follow();
        f1.setUserId(101L);
        Follow f2 = new Follow();
        f2.setUserId(102L);
        Follow fDup = new Follow();
        fDup.setUserId(101L);
        when(followService.list(any(QueryWrapper.class))).thenReturn(Arrays.asList(f1, f2, fDup));

        List<Double> recordedScores = new ArrayList<>();
        when(stringRedisTemplate.executePipelined(any(SessionCallback.class))).thenAnswer(inv -> {
            SessionCallback<Object> callback = inv.getArgument(0);
            callback.execute(stringRedisTemplate);
            return Collections.emptyList();
        });
        when(zSetOperations.add(anyString(), anyString(), anyDouble())).thenAnswer(inv -> {
            recordedScores.add(inv.getArgument(2));
            return true;
        });

        TransactionSynchronizationManager.initSynchronization();
        Result result = blogService.saveBlog(valid);

        assertTrue(result.getSuccess());
        assertEquals(88L, result.getData());
        assertEquals("周末探店", valid.getTitle());
        assertEquals(0, valid.getLiked());
        assertEquals(0, valid.getComments());
        // 事务未提交前不得推流
        verify(stringRedisTemplate, never()).executePipelined(any(SessionCallback.class));

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }

        verify(stringRedisTemplate, times(1)).executePipelined(any(SessionCallback.class));
        verify(zSetOperations).add(eq(RedisConstants.FEED_KEY + 101L), eq("88"), anyDouble());
        verify(zSetOperations).add(eq(RedisConstants.FEED_KEY + 102L), eq("88"), anyDouble());
        assertEquals(2, recordedScores.size());
        assertEquals(recordedScores.get(0), recordedScores.get(1));
    }

    @Test
    @SuppressWarnings("unchecked")
    void saveBlogSwallowsRedisErrorAfterCommit() {
        loginAs(5L);
        Blog valid = new Blog();
        valid.setShopId(1L);
        valid.setTitle("探店");
        valid.setContent("好吃");
        valid.setImages("/imgs/a.jpg");
        doAnswer(inv -> {
            Blog arg = inv.getArgument(0);
            arg.setId(99L);
            return 1;
        }).when(blogMapper).insert(any(Blog.class));
        Follow f = new Follow();
        f.setUserId(201L);
        when(followService.list(any(QueryWrapper.class))).thenReturn(Collections.singletonList(f));
        when(stringRedisTemplate.executePipelined(any(SessionCallback.class)))
                .thenThrow(new RuntimeException("redis connection refused"));

        TransactionSynchronizationManager.initSynchronization();
        Result result = blogService.saveBlog(valid);
        assertTrue(result.getSuccess());

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }
        verify(stringRedisTemplate, times(1)).executePipelined(any(SessionCallback.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryHotAndUserBlogsBatchLoadAuthorsAndNormalizeCurrent() {
        loginAs(1L);
        List<Blog> records = Arrays.asList(
                buildBlog(1L, 10L, "热门1"),
                buildBlog(2L, 20L, "热门2"),
                buildBlog(3L, 999L, "作者已删除")
        );
        Page<Blog> mockPage = new Page<>(1, 10);
        mockPage.setRecords(records);

        when(blogMapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenReturn(mockPage);
        when(userService.listByIds(any(Collection.class))).thenReturn(Arrays.asList(
                buildUser(10L, "用户10", "/10.png"),
                buildUser(20L, "用户20", "/20.png")
        ));
        when(stringRedisTemplate.executePipelined(any(SessionCallback.class)))
                .thenReturn(Arrays.asList(100.0D, null, 200.0D));

        Result hotResult = blogService.queryHotBlog(0);
        assertTrue(hotResult.getSuccess());
        List<Blog> hotList = (List<Blog>) hotResult.getData();
        assertEquals(3, hotList.size());
        assertEquals("用户10", hotList.get(0).getName());
        assertTrue(hotList.get(0).getIsLike());
        assertEquals("用户20", hotList.get(1).getName());
        assertFalse(hotList.get(1).getIsLike());
        assertNull(hotList.get(2).getName());
        assertTrue(hotList.get(2).getIsLike());

        ArgumentCaptor<Page<Blog>> pageCaptor = ArgumentCaptor.forClass(Page.class);
        verify(blogMapper).selectPage(pageCaptor.capture(), any(QueryWrapper.class));
        assertEquals(1L, pageCaptor.getValue().getCurrent());
        verify(userService, times(1)).listByIds(any(Collection.class));
        verify(userService, never()).getById(anyLong());

        // 验证 /blog/of/me 和 /blog/of/user 同样收拢并做页码防呆
        assertTrue(blogService.queryMyBlog(-3).getSuccess());
        assertTrue(blogService.queryBlogByUserId(10L, null).getSuccess());
        assertFalse(blogService.queryBlogByUserId(null, 1).getSuccess());
    }

    private void loginAs(Long userId) {
        UserDTO user = new UserDTO();
        user.setId(userId);
        user.setNickName("user_" + userId);
        UserHolder.saveUser(user);
    }

    private Blog buildBlog(Long id, Long userId, String title) {
        Blog blog = new Blog();
        blog.setId(id);
        blog.setUserId(userId);
        blog.setShopId(1L);
        blog.setTitle(title);
        blog.setImages("/imgs/test.jpg");
        blog.setLiked(1);
        blog.setComments(0);
        return blog;
    }

    private User buildUser(Long id, String nickName, String icon) {
        User user = new User();
        user.setId(id);
        user.setNickName(nickName);
        user.setIcon(icon);
        return user;
    }
}
