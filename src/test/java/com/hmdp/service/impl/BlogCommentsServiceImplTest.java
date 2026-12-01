package com.hmdp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.CommentReplyCountDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.BlogComments;
import com.hmdp.entity.User;
import com.hmdp.mapper.BlogCommentsMapper;
import com.hmdp.service.IBlogService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BlogCommentsServiceImplTest {

    private BlogCommentsMapper blogCommentsMapper;
    private IBlogService blogService;
    private IUserService userService;
    private StringRedisTemplate stringRedisTemplate;
    private ZSetOperations<String, String> zSetOperations;
    private RedissonClient redissonClient;
    private RLock lock;
    private BlogCommentsServiceImpl commentService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        blogCommentsMapper = mock(BlogCommentsMapper.class);
        blogService = mock(IBlogService.class);
        userService = mock(IUserService.class);
        stringRedisTemplate = mock(StringRedisTemplate.class);
        zSetOperations = mock(ZSetOperations.class);
        redissonClient = mock(RedissonClient.class);
        lock = mock(RLock.class);

        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(redissonClient.getLock(anyString())).thenReturn(lock);

        commentService = new BlogCommentsServiceImpl();
        ReflectionTestUtils.setField(commentService, "baseMapper", blogCommentsMapper);
        ReflectionTestUtils.setField(commentService, "blogService", blogService);
        ReflectionTestUtils.setField(commentService, "userService", userService);
        ReflectionTestUtils.setField(commentService, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(commentService, "redissonClient", redissonClient);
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
    void saveCommentCreatesRootCommentAndIncrementsNullableBlogComments() {
        // 1. 未登录拦截
        BlogComments req = new BlogComments();
        req.setBlogId(10L);
        req.setContent("  这家店太好吃了！  ");
        assertEquals("请先登录", commentService.saveComment(req).getErrorMsg());

        loginAs(5L, "吃货小王", "/imgs/u5.png");

        // 2. 空内容 / 超长内容 / 非法父 ID 校验
        BlogComments blankReq = new BlogComments().setBlogId(10L).setContent("   ");
        assertEquals("评论内容不能为空", commentService.saveComment(blankReq).getErrorMsg());

        StringBuilder tooLong = new StringBuilder();
        for (int i = 0; i < 256; i++) {
            tooLong.append('评');
        }
        BlogComments longReq = new BlogComments().setBlogId(10L).setContent(tooLong.toString());
        assertEquals("评论内容不能超过255字", commentService.saveComment(longReq).getErrorMsg());

        BlogComments negativeParentReq = new BlogComments().setBlogId(10L).setContent("ok").setParentId(-1L);
        assertEquals("评论回复目标不合法", commentService.saveComment(negativeParentReq).getErrorMsg());

        // 3. 笔记不存在
        when(blogService.getById(999L)).thenReturn(null);
        assertEquals("笔记不存在", commentService.saveComment(new BlogComments().setBlogId(999L).setContent("hello")).getErrorMsg());

        // 4. 正常发表一级评论（原 tb_blog.comments 为 NULL）
        Blog blogWithNullComments = buildBlog(10L, 2L, null);
        when(blogService.getById(10L)).thenReturn(blogWithNullComments);
        doAnswer(inv -> {
            BlogComments entity = inv.getArgument(0);
            entity.setId(101L);
            return 1;
        }).when(blogCommentsMapper).insert(any(BlogComments.class));
        when(blogService.update(any(UpdateWrapper.class))).thenReturn(true);

        Result result = commentService.saveComment(req);

        assertTrue(result.getSuccess());
        BlogComments saved = (BlogComments) result.getData();
        assertNotNull(saved);
        assertEquals(101L, saved.getId());
        assertEquals(0L, saved.getParentId());
        assertEquals(0L, saved.getAnswerId());
        assertEquals("这家店太好吃了！", saved.getContent());
        assertEquals(0, saved.getLiked());
        assertEquals(BlogComments.STATUS_NORMAL, saved.getStatus());
        assertEquals("吃货小王", saved.getNickName());
        assertEquals("/imgs/u5.png", saved.getIcon());
        assertFalse(saved.getIsLike());
        assertEquals(0L, saved.getReplyCount());
        assertTrue(saved.getReplies().isEmpty());

        ArgumentCaptor<UpdateWrapper<Blog>> blogUpdateCaptor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(blogService, times(1)).update(blogUpdateCaptor.capture());
        assertEquals("comments = IFNULL(comments, 0) + 1", blogUpdateCaptor.getValue().getSqlSet());
    }

    @Test
    @SuppressWarnings("unchecked")
    void saveCommentFlattensNestedReplyToRootParentAndValidatesTarget() {
        loginAs(8L, "回复者", "/imgs/u8.png");
        when(blogService.getById(10L)).thenReturn(buildBlog(10L, 2L, 3));
        when(blogService.update(any(UpdateWrapper.class))).thenReturn(true);
        doAnswer(inv -> {
            BlogComments entity = inv.getArgument(0);
            entity.setId(301L);
            return 1;
        }).when(blogCommentsMapper).insert(any(BlogComments.class));

        BlogComments rootComment = buildComment(100L, 10L, 2L, 0L, 0L, "一级主评", 5, BlogComments.STATUS_NORMAL);
        BlogComments secondLevelComment = buildComment(200L, 10L, 6L, 100L, 100L, "二级回复", 1, BlogComments.STATUS_NORMAL);
        BlogComments deletedComment = buildComment(201L, 10L, 6L, 100L, 100L, "已删评论", 0, BlogComments.STATUS_HIDDEN);
        BlogComments otherBlogComment = buildComment(202L, 99L, 6L, 0L, 0L, "其他笔记评论", 0, BlogComments.STATUS_NORMAL);

        when(blogCommentsMapper.selectById(100L)).thenReturn(rootComment);
        when(blogCommentsMapper.selectById(200L)).thenReturn(secondLevelComment);
        when(blogCommentsMapper.selectById(201L)).thenReturn(deletedComment);
        when(blogCommentsMapper.selectById(202L)).thenReturn(otherBlogComment);
        when(userService.getById(6L)).thenReturn(buildUser(6L, "被回复的二级作者", "/imgs/u6.png"));

        // 1. 拦截已软删目标
        Result deletedResp = commentService.saveComment(
                new BlogComments().setBlogId(10L).setAnswerId(201L).setContent("回复已删"));
        assertFalse(deletedResp.getSuccess());
        assertEquals("回复的目标评论不存在或已删除", deletedResp.getErrorMsg());

        // 2. 拦截跨笔记回复
        Result crossBlogResp = commentService.saveComment(
                new BlogComments().setBlogId(10L).setAnswerId(202L).setContent("跨笔记"));
        assertFalse(crossBlogResp.getSuccess());
        assertEquals("目标评论不属于当前笔记", crossBlogResp.getErrorMsg());

        // 3. 回复二级评论 -> 归一化挂载到一级主评 100L，answerId 仍指向 200L
        BlogComments nestedReq = new BlogComments()
                .setBlogId(10L)
                .setParentId(200L)
                .setAnswerId(200L)
                .setContent("赞同楼上！");
        Result nestedResp = commentService.saveComment(nestedReq);

        assertTrue(nestedResp.getSuccess());
        BlogComments savedReply = (BlogComments) nestedResp.getData();
        assertEquals(100L, savedReply.getParentId());
        assertEquals(200L, savedReply.getAnswerId());
        assertEquals(6L, savedReply.getReplyToUserId());
        assertEquals("被回复的二级作者", savedReply.getReplyToNickName());

        // 4. 一级主评已软删时，不允许往其二级子评论继续孤儿挂载
        rootComment.setStatus(BlogComments.STATUS_HIDDEN);
        Result orphanResp = commentService.saveComment(
                new BlogComments().setBlogId(10L).setAnswerId(200L).setContent("孤儿回复"));
        assertFalse(orphanResp.getSuccess());
        assertEquals("目标评论所属主评论已删除", orphanResp.getErrorMsg());
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryCommentsByBlogIdBatchesRepliesUsersAndLikeStatusWithoutNPlusOne() {
        loginAs(1L, "当前用户", "/imgs/u1.png");

        BlogComments p1 = buildComment(10L, 5L, 101L, 0L, 0L, "热评一", 12, BlogComments.STATUS_NORMAL);
        BlogComments p2 = buildComment(11L, 5L, 102L, 0L, 0L, "新评二", null, null);
        Page<BlogComments> page = new Page<>(1, 10);
        page.setRecords(Arrays.asList(p1, p2));
        page.setTotal(2L);
        when(blogCommentsMapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenReturn(page);

        // p1 有 5 条二级回复，p2 无回复
        when(blogCommentsMapper.selectReplyCountsByParentIds(Arrays.asList(10L, 11L)))
                .thenReturn(Collections.singletonList(new CommentReplyCountDTO(10L, 5L)));

        // 预取 p1 前 3 条：r1 回复主评 10L，r2 回复已删除的二级评论 88L（不在预取集合内）
        BlogComments r1 = buildComment(21L, 5L, 103L, 10L, 10L, "回复主评", 2, BlogComments.STATUS_NORMAL);
        BlogComments r2 = buildComment(22L, 5L, 104L, 10L, 88L, "回复已删评论", null, BlogComments.STATUS_NORMAL);
        when(blogCommentsMapper.selectPreviewRepliesByParentIds(Collections.singletonList(10L), 3))
                .thenReturn(Arrays.asList(r2, r1));

        // 补齐缺失的 answerId=88L（即使状态为 2 也保留原被回复人昵称）
        BlogComments deletedTarget = buildComment(88L, 5L, 105L, 10L, 10L, "已删", 0, BlogComments.STATUS_HIDDEN);
        when(blogCommentsMapper.selectBatchIds(any(Collection.class)))
                .thenReturn(Collections.singletonList(deletedTarget));

        when(userService.listByIds(any(Collection.class))).thenReturn(Arrays.asList(
                buildUser(101L, "作者101", "/101.png"),
                buildUser(102L, "作者102", "/102.png"),
                buildUser(103L, "作者103", "/103.png"),
                buildUser(104L, "作者104", "/104.png"),
                buildUser(105L, "原被回复人105", "/105.png")
        ));

        // Pipeline 返回 4 条评论（p1, p2, r1, r2）的点赞分数
        when(stringRedisTemplate.executePipelined(any(SessionCallback.class)))
                .thenReturn(Arrays.asList(1000.0D, null, 2000.0D, null));

        Result result = commentService.queryCommentsByBlogId(5L, 0);

        assertTrue(result.getSuccess());
        assertEquals(2L, result.getTotal());
        List<BlogComments> list = (List<BlogComments>) result.getData();
        assertEquals(2, list.size());

        BlogComments first = list.get(0);
        assertEquals("作者101", first.getNickName());
        assertTrue(first.getIsLike());
        assertEquals(5L, first.getReplyCount());
        assertEquals(2, first.getReplies().size());
        // 二级回复按 id ASC 保序
        assertEquals(21L, first.getReplies().get(0).getId());
        assertEquals("作者101", first.getReplies().get(0).getReplyToNickName());
        assertTrue(first.getReplies().get(0).getIsLike());
        assertEquals(22L, first.getReplies().get(1).getId());
        assertEquals(0, first.getReplies().get(1).getLiked());
        assertEquals(105L, first.getReplies().get(1).getReplyToUserId());
        assertEquals("原被回复人105", first.getReplies().get(1).getReplyToNickName());
        assertFalse(first.getReplies().get(1).getIsLike());

        BlogComments second = list.get(1);
        assertEquals(0, second.getLiked());
        assertEquals(0L, second.getReplyCount());
        assertTrue(second.getReplies().isEmpty());
        assertFalse(second.getIsLike());

        // 零 N+1 验证
        verify(blogCommentsMapper, times(1)).selectReplyCountsByParentIds(anyList());
        verify(blogCommentsMapper, times(1)).selectPreviewRepliesByParentIds(anyList(), anyInt());
        verify(userService, times(1)).listByIds(any(Collection.class));
        verify(userService, never()).getById(anyLong());

        // 游客模式跳过 Redis，isLike 全为 false
        UserHolder.removeUser();
        Result guestResult = commentService.queryCommentsByBlogId(5L, 1);
        assertTrue(guestResult.getSuccess());
        List<BlogComments> guestList = (List<BlogComments>) guestResult.getData();
        assertFalse(guestList.get(0).getIsLike());
        assertFalse(guestList.get(0).getReplies().get(0).getIsLike());
        verify(stringRedisTemplate, times(1)).executePipelined(any(SessionCallback.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryRepliesByParentIdPaginatesAndBatchEnrichesWithoutNPlusOne() {
        loginAs(2L, "登录用户", "/u2.png");

        // 父评论已软删 -> 返回空列表
        when(blogCommentsMapper.selectById(999L))
                .thenReturn(buildComment(999L, 5L, 10L, 0L, 0L, "已删主评", 0, BlogComments.STATUS_HIDDEN));
        Result hiddenParentRes = commentService.queryRepliesByParentId(999L, 1);
        assertTrue(hiddenParentRes.getSuccess());
        assertEquals(0L, hiddenParentRes.getTotal());
        assertTrue(((List<?>) hiddenParentRes.getData()).isEmpty());

        BlogComments parent = buildComment(10L, 5L, 100L, 0L, 0L, "主评", 3, BlogComments.STATUS_NORMAL);
        when(blogCommentsMapper.selectById(10L)).thenReturn(parent);

        BlogComments r1 = buildComment(31L, 5L, 201L, 10L, 10L, "回复1", 1, BlogComments.STATUS_NORMAL);
        BlogComments r2 = buildComment(32L, 5L, 202L, 10L, 31L, "回复2", 0, BlogComments.STATUS_NORMAL);
        Page<BlogComments> replyPage = new Page<>(1, 10);
        replyPage.setRecords(Arrays.asList(r1, r2));
        replyPage.setTotal(2L);
        when(blogCommentsMapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenReturn(replyPage);
        when(userService.listByIds(any(Collection.class))).thenReturn(Arrays.asList(
                buildUser(100L, "主评作者", "/100.png"),
                buildUser(201L, "用户201", "/201.png"),
                buildUser(202L, "用户202", "/202.png")
        ));
        when(stringRedisTemplate.executePipelined(any(SessionCallback.class)))
                .thenReturn(Arrays.asList(null, 5000.0D));

        Result res = commentService.queryRepliesByParentId(10L, 1);

        assertTrue(res.getSuccess());
        assertEquals(2L, res.getTotal());
        List<BlogComments> replies = (List<BlogComments>) res.getData();
        assertEquals("主评作者", replies.get(0).getReplyToNickName());
        assertFalse(replies.get(0).getIsLike());
        assertEquals("用户201", replies.get(1).getReplyToNickName());
        assertTrue(replies.get(1).getIsLike());
        verify(userService, times(1)).listByIds(any(Collection.class));
        verify(userService, never()).getById(anyLong());
    }

    @Test
    @SuppressWarnings("unchecked")
    void likeCommentTogglesWithUnderflowProtectionAndHandlesErrors() throws Exception {
        loginAs(7L, "测试员", "/u7.png");
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        BlogComments comment = buildComment(50L, 10L, 2L, 0L, 0L, "好喝", null, BlogComments.STATUS_NORMAL);
        when(blogCommentsMapper.selectById(50L)).thenReturn(comment);
        when(blogCommentsMapper.update(eq(null), any(UpdateWrapper.class))).thenReturn(1);

        // 1. 首次点赞（原 liked 为 NULL）
        when(zSetOperations.score(RedisConstants.COMMENT_LIKED_KEY + 50L, "7")).thenReturn(null);
        Result likeRes = commentService.likeComment(50L);
        assertTrue(likeRes.getSuccess());
        Map<String, Object> likeData = (Map<String, Object>) likeRes.getData();
        assertEquals(true, likeData.get("isLike"));
        assertEquals(1, likeData.get("liked"));

        ArgumentCaptor<UpdateWrapper<BlogComments>> captor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(blogCommentsMapper, times(1)).update(eq(null), captor.capture());
        assertEquals("liked = IFNULL(liked, 0) + 1", captor.getValue().getSqlSet());
        verify(zSetOperations).add(eq(RedisConstants.COMMENT_LIKED_KEY + 50L), eq("7"), anyDouble());

        // 2. 取消点赞（防 UNSIGNED 下溢）
        comment.setLiked(1);
        when(zSetOperations.score(RedisConstants.COMMENT_LIKED_KEY + 50L, "7")).thenReturn(12345.0D);
        Result unlikeRes = commentService.likeComment(50L);
        assertTrue(unlikeRes.getSuccess());
        Map<String, Object> unlikeData = (Map<String, Object>) unlikeRes.getData();
        assertEquals(false, unlikeData.get("isLike"));
        assertEquals(0, unlikeData.get("liked"));

        ArgumentCaptor<UpdateWrapper<BlogComments>> unlikeCaptor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(blogCommentsMapper, times(2)).update(eq(null), unlikeCaptor.capture());
        assertEquals(
                "liked = CASE WHEN liked IS NOT NULL AND liked > 0 THEN liked - 1 ELSE 0 END",
                unlikeCaptor.getAllValues().get(1).getSqlSet()
        );
        verify(zSetOperations).remove(RedisConstants.COMMENT_LIKED_KEY + 50L, "7");
        verify(redissonClient, times(2)).getLock(RedisConstants.LOCK_COMMENT_LIKE_KEY + "50:7");
        verify(lock, times(2)).unlock();

        // 3. 已软删评论不可点赞
        comment.setStatus(BlogComments.STATUS_HIDDEN);
        Result hiddenRes = commentService.likeComment(50L);
        assertFalse(hiddenRes.getSuccess());
        assertEquals("评论不存在或已删除", hiddenRes.getErrorMsg());

        // 4. 锁超时兜底
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(false);
        Result busyRes = commentService.likeComment(50L);
        assertFalse(busyRes.getSuccess());
        assertEquals("操作过于频繁，请稍后重试", busyRes.getErrorMsg());
    }

    @Test
    @SuppressWarnings("unchecked")
    void likeCommentSerializesConcurrentDoubleClickWithoutDriftOrUnderflow() throws Exception {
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

        when(blogCommentsMapper.selectById(60L)).thenAnswer(inv ->
                buildComment(60L, 10L, 2L, 0L, 0L, "并发测试", dbLiked.get(), BlogComments.STATUS_NORMAL));
        when(zSetOperations.score(RedisConstants.COMMENT_LIKED_KEY + 60L, "9"))
                .thenAnswer(inv -> redisLiked.get() ? 1000.0D : null);
        when(blogCommentsMapper.update(eq(null), any(UpdateWrapper.class))).thenAnswer(inv -> {
            UpdateWrapper<BlogComments> wrapper = inv.getArgument(1);
            if (wrapper.getSqlSet().contains("+ 1")) {
                dbLiked.incrementAndGet();
            } else {
                dbLiked.updateAndGet(v -> v > 0 ? v - 1 : 0);
            }
            return 1;
        });
        when(zSetOperations.add(eq(RedisConstants.COMMENT_LIKED_KEY + 60L), eq("9"), anyDouble())).thenAnswer(inv -> {
            redisLiked.set(true);
            return true;
        });
        when(zSetOperations.remove(RedisConstants.COMMENT_LIKED_KEY + 60L, "9")).thenAnswer(inv -> {
            redisLiked.set(false);
            return 1L;
        });

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Result> task = () -> {
                loginAs(9L, "双击用户", "/u9.png");
                try {
                    return commentService.likeComment(60L);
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

        assertEquals(0, dbLiked.get());
        assertFalse(redisLiked.get());
    }

    @Test
    @SuppressWarnings("unchecked")
    void deleteCommentEnforcesPermissionCascadesSoftDeleteAndDecrementsBlogCommentsSafely() {
        Blog blog = buildBlog(10L, 2L, 5);
        BlogComments rootComment = buildComment(100L, 10L, 5L, 0L, 0L, "主评论", 2, BlogComments.STATUS_NORMAL);
        BlogComments childComment = buildComment(200L, 10L, 6L, 100L, 100L, "二级回复", 0, BlogComments.STATUS_NORMAL);

        when(blogService.getById(10L)).thenReturn(blog);
        when(blogCommentsMapper.selectById(100L)).thenReturn(rootComment);
        when(blogCommentsMapper.selectById(200L)).thenReturn(childComment);
        when(blogService.update(any(UpdateWrapper.class))).thenReturn(true);

        // 1. 第三方用户（既非评论作者也非笔记作者）越权删除被拦截
        loginAs(99L, "路人", "/u99.png");
        Result forbidden = commentService.deleteComment(100L);
        assertFalse(forbidden.getSuccess());
        assertEquals("无权删除该评论", forbidden.getErrorMsg());
        verify(blogCommentsMapper, never()).update(eq(null), any(UpdateWrapper.class));

        // 2. 笔记作者（userId=2）可删除他人的二级回复（仅删 1 条，不级联）
        loginAs(2L, "笔记作者", "/u2.png");
        when(blogCommentsMapper.update(eq(null), any(UpdateWrapper.class))).thenReturn(1);
        Result childDelRes = commentService.deleteComment(200L);
        assertTrue(childDelRes.getSuccess());
        assertEquals(1, childDelRes.getData());

        ArgumentCaptor<UpdateWrapper<Blog>> blogCaptor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(blogService, times(1)).update(blogCaptor.capture());
        assertEquals(
                "comments = CASE WHEN comments IS NOT NULL AND comments >= 1 THEN comments - 1 ELSE 0 END",
                blogCaptor.getValue().getSqlSet()
        );
        verify(blogCommentsMapper, times(1)).update(eq(null), any(UpdateWrapper.class));

        // 3. 评论作者（userId=5）删除一级主评论 -> 级联软删 3 条可见子回复，精确扣减 delta = 4，且事务提交后清理 Redis Key
        loginAs(5L, "主评作者", "/u5.png");
        when(blogCommentsMapper.update(eq(null), any(UpdateWrapper.class)))
                .thenReturn(1)  // 软删主评论本身
                .thenReturn(3); // 级联软删 3 条可见二级回复

        TransactionSynchronizationManager.initSynchronization();
        Result rootDelRes = commentService.deleteComment(100L);

        assertTrue(rootDelRes.getSuccess());
        assertEquals(4, rootDelRes.getData());
        ArgumentCaptor<UpdateWrapper<Blog>> rootBlogCaptor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(blogService, times(2)).update(rootBlogCaptor.capture());
        assertEquals(
                "comments = CASE WHEN comments IS NOT NULL AND comments >= 4 THEN comments - 4 ELSE 0 END",
                rootBlogCaptor.getAllValues().get(1).getSqlSet()
        );
        // 事务未提交前不得清理 Redis Key
        verify(stringRedisTemplate, never()).delete(RedisConstants.COMMENT_LIKED_KEY + 100L);

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }
        verify(stringRedisTemplate, times(1)).delete(RedisConstants.COMMENT_LIKED_KEY + 100L);

        // 4. 并发重复删除 CAS 受影响行数为 0 时不重复扣减 tb_blog.comments
        when(blogCommentsMapper.update(eq(null), any(UpdateWrapper.class))).thenReturn(0);
        Result duplicateDelRes = commentService.deleteComment(100L);
        assertFalse(duplicateDelRes.getSuccess());
        assertEquals("评论已删除", duplicateDelRes.getErrorMsg());
        verify(blogService, times(2)).update(any(UpdateWrapper.class));
    }

    private void loginAs(Long userId, String nickName, String icon) {
        UserDTO user = new UserDTO();
        user.setId(userId);
        user.setNickName(nickName);
        user.setIcon(icon);
        UserHolder.saveUser(user);
    }

    private Blog buildBlog(Long id, Long userId, Integer comments) {
        Blog blog = new Blog();
        blog.setId(id);
        blog.setUserId(userId);
        blog.setShopId(1L);
        blog.setTitle("测试探店");
        blog.setComments(comments);
        return blog;
    }

    private BlogComments buildComment(Long id, Long blogId, Long userId, Long parentId, Long answerId,
                                      String content, Integer liked, Integer status) {
        BlogComments c = new BlogComments();
        c.setId(id);
        c.setBlogId(blogId);
        c.setUserId(userId);
        c.setParentId(parentId);
        c.setAnswerId(answerId);
        c.setContent(content);
        c.setLiked(liked);
        c.setStatus(status);
        return c;
    }

    private User buildUser(Long id, String nickName, String icon) {
        User u = new User();
        u.setId(id);
        u.setNickName(nickName);
        u.setIcon(icon);
        return u;
    }
}
