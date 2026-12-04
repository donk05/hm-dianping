package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.dto.ScrollResult;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Follow;
import com.hmdp.entity.Shop;
import com.hmdp.entity.User;
import com.hmdp.mapper.BlogMapper;
import com.hmdp.service.IBlogService;
import com.hmdp.service.IFollowService;
import com.hmdp.service.IShopService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Slf4j
@Service
public class BlogServiceImpl extends ServiceImpl<BlogMapper, Blog> implements IBlogService {

    private static final long LOCK_WAIT_MILLIS = 3000L;
    private static final int FEED_PAGE_SIZE = 2;
    private static final int FEED_PIPELINE_BATCH_SIZE = 500;

    @Resource
    private IUserService userService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private IFollowService followService;
    @Resource
    private IShopService shopService;
    @Resource
    private RedissonClient redissonClient;

    @Override
    public Result queryHotBlog(Integer current) {
        int safeCurrent = normalizeCurrent(current);
        QueryWrapper<Blog> wrapper = new QueryWrapper<Blog>()
                .orderByDesc("liked")
                .orderByDesc("id");
        Page<Blog> page = page(new Page<>(safeCurrent, SystemConstants.MAX_PAGE_SIZE), wrapper);
        List<Blog> records = page == null || page.getRecords() == null
                ? Collections.emptyList()
                : page.getRecords();
        enrichBlogs(records);
        return Result.ok(records);
    }

    @Override
    public Result queryBlogOfShop(Long shopId, Integer current) {
        if (shopId == null) {
            return Result.fail("商铺id不能为空");
        }
        int safeCurrent = normalizeCurrent(current);
        QueryWrapper<Blog> wrapper = new QueryWrapper<Blog>()
                .eq("shop_id", shopId)
                .orderByDesc("liked")
                .orderByDesc("id");
        Page<Blog> page = page(new Page<>(safeCurrent, SystemConstants.MAX_PAGE_SIZE), wrapper);
        List<Blog> records = page == null || page.getRecords() == null
                ? Collections.emptyList()
                : page.getRecords();
        enrichBlogs(records);
        long total = page == null ? 0L : page.getTotal();
        return Result.ok(records, total);
    }

    @Override
    public Result queryBlogById(Long id) {
        if (id == null) {
            return Result.fail("笔记id不能为空");
        }
        Blog blog = getById(id);
        if (blog == null) {
            return Result.fail("笔记不存在");
        }
        enrichBlogs(Collections.singletonList(blog));
        return Result.ok(blog);
    }

    @Override
    public Result queryMyBlog(Integer current) {
        UserDTO user = UserHolder.getUser();
        if (user == null || user.getId() == null) {
            return Result.fail("请先登录");
        }
        int safeCurrent = normalizeCurrent(current);
        QueryWrapper<Blog> wrapper = new QueryWrapper<Blog>()
                .eq("user_id", user.getId())
                .orderByDesc("create_time")
                .orderByDesc("id");
        Page<Blog> page = page(new Page<>(safeCurrent, SystemConstants.MAX_PAGE_SIZE), wrapper);
        List<Blog> records = page == null || page.getRecords() == null
                ? Collections.emptyList()
                : page.getRecords();
        enrichBlogs(records);
        return Result.ok(records);
    }

    @Override
    public Result queryBlogByUserId(Long userId, Integer current) {
        if (userId == null) {
            return Result.fail("用户id不能为空");
        }
        int safeCurrent = normalizeCurrent(current);
        QueryWrapper<Blog> wrapper = new QueryWrapper<Blog>()
                .eq("user_id", userId)
                .orderByDesc("create_time")
                .orderByDesc("id");
        Page<Blog> page = page(new Page<>(safeCurrent, SystemConstants.MAX_PAGE_SIZE), wrapper);
        List<Blog> records = page == null || page.getRecords() == null
                ? Collections.emptyList()
                : page.getRecords();
        enrichBlogs(records);
        return Result.ok(records);
    }

    @Override
    public Result likeBlog(Long id) {
        if (id == null) {
            return Result.fail("笔记id不能为空");
        }
        UserDTO user = UserHolder.getUser();
        if (user == null || user.getId() == null) {
            return Result.fail("请先登录");
        }
        Long userId = user.getId();
        String lockKey = RedisConstants.LOCK_BLOG_LIKE_KEY + id + ":" + userId;
        RLock lock = redissonClient.getLock(lockKey);
        boolean locked = false;
        try {
            locked = lock.tryLock(LOCK_WAIT_MILLIS, TimeUnit.MILLISECONDS);
            if (!locked) {
                log.warn("点赞操作获取分布式锁超时, blogId={}, userId={}, lockKey={}", id, userId, lockKey);
                return Result.fail("操作过于频繁，请稍后重试");
            }
            Blog blog = getById(id);
            if (blog == null) {
                return Result.fail("笔记不存在");
            }

            String key = RedisConstants.BLOG_LIKED_KEY + id;
            Double score = stringRedisTemplate.opsForZSet().score(key, userId.toString());
            if (score == null) {
                boolean updated = update(new UpdateWrapper<Blog>()
                        .setSql("liked = IFNULL(liked, 0) + 1")
                        .eq("id", id));
                if (!updated) {
                    return Result.fail("点赞失败");
                }
                stringRedisTemplate.opsForZSet().add(key, userId.toString(), System.currentTimeMillis());
            } else {
                boolean updated = update(new UpdateWrapper<Blog>()
                        .setSql("liked = CASE WHEN liked IS NOT NULL AND liked > 0 THEN liked - 1 ELSE 0 END")
                        .eq("id", id));
                if (!updated) {
                    return Result.fail("取消点赞失败");
                }
                stringRedisTemplate.opsForZSet().remove(key, userId.toString());
            }
            return Result.ok();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("点赞操作等待分布式锁被中断, blogId={}, userId={}, lockKey={}", id, userId, lockKey, e);
            return Result.fail("操作被中断，请稍后重试");
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Override
    public Result queryBlogLikes(Long id) {
        if (id == null) {
            return Result.fail("笔记id不能为空");
        }
        String key = RedisConstants.BLOG_LIKED_KEY + id;
        Set<String> top5 = stringRedisTemplate.opsForZSet().range(key, 0, 4);
        if (top5 == null || top5.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }
        List<Long> ids = new ArrayList<>(top5.size());
        for (String member : top5) {
            if (StrUtil.isBlank(member)) {
                continue;
            }
            try {
                ids.add(Long.valueOf(member));
            } catch (NumberFormatException e) {
                log.warn("忽略非法点赞成员ID, blogId={}, member={}", id, member);
            }
        }
        if (ids.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }
        String idStr = StrUtil.join(",", ids);
        List<User> users = userService.list(new QueryWrapper<User>()
                .in("id", ids)
                .last("ORDER BY FIELD(id," + idStr + ")"));
        if (users == null || users.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }
        List<UserDTO> userDTOS = users.stream()
                .filter(Objects::nonNull)
                .map(u -> BeanUtil.copyProperties(u, UserDTO.class))
                .collect(Collectors.toList());
        return Result.ok(userDTOS);
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Result saveBlog(Blog blog) {
        if (blog == null) {
            return Result.fail("笔记内容不能为空");
        }
        if (blog.getShopId() == null) {
            return Result.fail("请先关联商户");
        }
        if (StrUtil.isBlank(blog.getTitle())) {
            return Result.fail("笔记标题不能为空");
        }
        if (StrUtil.isBlank(blog.getContent())) {
            return Result.fail("笔记正文不能为空");
        }
        if (StrUtil.isBlank(blog.getImages())) {
            return Result.fail("请至少上传一张图片");
        }
        UserDTO user = UserHolder.getUser();
        if (user == null || user.getId() == null) {
            return Result.fail("请先登录");
        }

        blog.setUserId(user.getId());
        blog.setTitle(blog.getTitle().trim());
        blog.setLiked(0);
        blog.setComments(0);

        boolean isSuccess = save(blog);
        if (!isSuccess || blog.getId() == null) {
            return Result.fail("新增笔记失败");
        }

        List<Follow> follows = followService.list(new QueryWrapper<Follow>()
                .select("user_id")
                .eq("follow_user_id", user.getId()));
        List<Long> fanIds = follows == null ? Collections.emptyList() : follows.stream()
                .filter(Objects::nonNull)
                .map(Follow::getUserId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());

        Long blogId = blog.getId();
        long publishTime = System.currentTimeMillis();
        if (!fanIds.isEmpty()) {
            runAfterCommit(() -> pushBlogToFansSafely(blogId, fanIds, publishTime));
        }
        return Result.ok(blogId);
    }

    @Override
    public Result queryBlogOfFollow(Long max, Integer offset) {
        UserDTO user = UserHolder.getUser();
        if (user == null || user.getId() == null) {
            return Result.fail("请先登录");
        }
        long safeMax = (max == null || max < 0) ? System.currentTimeMillis() : max;
        int safeOffset = (offset == null || offset < 0) ? 0 : offset;

        String key = RedisConstants.FEED_KEY + user.getId();
        Set<ZSetOperations.TypedTuple<String>> typedTuples = stringRedisTemplate.opsForZSet()
                .reverseRangeByScoreWithScores(key, 0, safeMax, safeOffset, FEED_PAGE_SIZE);
        if (typedTuples == null || typedTuples.isEmpty()) {
            return Result.ok(buildEmptyScrollResult(safeMax, safeOffset));
        }

        List<Long> ids = new ArrayList<>(typedTuples.size());
        long minTime = 0L;
        int cnt = 0;
        boolean hasValidTuple = false;
        for (ZSetOperations.TypedTuple<String> tuple : typedTuples) {
            if (tuple == null || StrUtil.isBlank(tuple.getValue()) || tuple.getScore() == null) {
                continue;
            }
            Long blogId;
            try {
                blogId = Long.valueOf(tuple.getValue());
            } catch (NumberFormatException e) {
                log.warn("忽略收件箱非法笔记ID, userId={}, value={}", user.getId(), tuple.getValue());
                continue;
            }
            ids.add(blogId);
            long time = tuple.getScore().longValue();
            if (!hasValidTuple) {
                minTime = time;
                cnt = 1;
                hasValidTuple = true;
            } else if (time == minTime) {
                cnt++;
            } else {
                minTime = time;
                cnt = 1;
            }
        }
        if (!hasValidTuple || ids.isEmpty()) {
            return Result.ok(buildEmptyScrollResult(safeMax, safeOffset));
        }
        // 跨页同时间戳场景下累加历史 offset，防止重复拉取同一批元素
        if (minTime == safeMax) {
            cnt += safeOffset;
        }

        String idStr = StrUtil.join(",", ids);
        List<Blog> blogs = list(new QueryWrapper<Blog>()
                .in("id", ids)
                .last("ORDER BY FIELD(id," + idStr + ")"));
        if (blogs == null) {
            blogs = Collections.emptyList();
        }
        enrichBlogs(blogs);

        ScrollResult scrollResult = new ScrollResult();
        scrollResult.setList(blogs);
        scrollResult.setMinTime(minTime);
        scrollResult.setOffset(cnt);
        return Result.ok(scrollResult);
    }

    @Override
    public void enrichBlogList(List<Blog> blogs) {
        enrichBlogs(blogs);
    }

    private void enrichBlogs(List<Blog> blogs) {
        if (blogs == null || blogs.isEmpty()) {
            return;
        }
        Set<Long> userIds = new LinkedHashSet<>();
        Set<Long> shopIds = new LinkedHashSet<>();
        for (Blog blog : blogs) {
            if (blog != null && blog.getUserId() != null) {
                userIds.add(blog.getUserId());
            }
            if (blog != null && blog.getShopId() != null) {
                shopIds.add(blog.getShopId());
            }
        }
        Map<Long, User> userMap = Collections.emptyMap();
        if (!userIds.isEmpty()) {
            List<User> users = userService.listByIds(userIds);
            if (users != null && !users.isEmpty()) {
                userMap = users.stream()
                        .filter(Objects::nonNull)
                        .filter(u -> u.getId() != null)
                        .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
            }
        }
        Map<Long, Shop> shopMap = Collections.emptyMap();
        if (shopService != null && !shopIds.isEmpty()) {
            try {
                List<Shop> shops = shopService.listByIds(shopIds);
                if (shops != null && !shops.isEmpty()) {
                    shopMap = shops.stream()
                            .filter(Objects::nonNull)
                            .filter(s -> s.getId() != null)
                            .collect(Collectors.toMap(Shop::getId, Function.identity(), (a, b) -> a));
                }
            } catch (Exception e) {
                log.warn("批量查询笔记关联店铺摘要失败, shopIds={}", shopIds, e);
            }
        }

        List<Blog> validBlogs = new ArrayList<>(blogs.size());
        for (Blog blog : blogs) {
            if (blog == null) {
                continue;
            }
            User author = blog.getUserId() == null ? null : userMap.get(blog.getUserId());
            if (author != null) {
                blog.setName(author.getNickName());
                blog.setIcon(author.getIcon());
            }
            Shop relatedShop = blog.getShopId() == null ? null : shopMap.get(blog.getShopId());
            if (relatedShop != null) {
                blog.setShopName(relatedShop.getName());
                blog.setShopArea(relatedShop.getArea());
            }
            if (blog.getId() != null) {
                validBlogs.add(blog);
            }
        }

        UserDTO loginUser = UserHolder.getUser();
        if (loginUser == null || loginUser.getId() == null) {
            for (Blog blog : validBlogs) {
                blog.setIsLike(false);
            }
            return;
        }

        String loginUserIdStr = loginUser.getId().toString();
        if (validBlogs.size() == 1) {
            Blog single = validBlogs.get(0);
            try {
                Double score = stringRedisTemplate.opsForZSet()
                        .score(RedisConstants.BLOG_LIKED_KEY + single.getId(), loginUserIdStr);
                single.setIsLike(score != null);
            } catch (Exception e) {
                log.warn("查询单条笔记点赞状态失败, blogId={}, userId={}", single.getId(), loginUserIdStr, e);
                single.setIsLike(false);
            }
            return;
        }

        try {
            List<Object> scores = stringRedisTemplate.executePipelined(new SessionCallback<Object>() {
                @Override
                @SuppressWarnings("unchecked")
                public Object execute(RedisOperations operations) throws DataAccessException {
                    for (Blog blog : validBlogs) {
                        operations.opsForZSet().score(RedisConstants.BLOG_LIKED_KEY + blog.getId(), loginUserIdStr);
                    }
                    return null;
                }
            });
            for (int i = 0; i < validBlogs.size(); i++) {
                boolean liked = scores != null && i < scores.size() && scores.get(i) != null;
                validBlogs.get(i).setIsLike(liked);
            }
        } catch (Exception e) {
            log.warn("批量查询笔记点赞状态失败, userId={}, blogCount={}", loginUserIdStr, validBlogs.size(), e);
            for (Blog blog : validBlogs) {
                blog.setIsLike(false);
            }
        }
    }

    private void pushBlogToFansSafely(Long blogId, List<Long> fanIds, long publishTime) {
        String blogIdStr = blogId.toString();
        for (int start = 0; start < fanIds.size(); start += FEED_PIPELINE_BATCH_SIZE) {
            int end = Math.min(start + FEED_PIPELINE_BATCH_SIZE, fanIds.size());
            List<Long> batch = fanIds.subList(start, end);
            try {
                stringRedisTemplate.executePipelined(new SessionCallback<Object>() {
                    @Override
                    @SuppressWarnings("unchecked")
                    public Object execute(RedisOperations operations) throws DataAccessException {
                        for (Long fanId : batch) {
                            operations.opsForZSet().add(RedisConstants.FEED_KEY + fanId, blogIdStr, publishTime);
                        }
                        return null;
                    }
                });
            } catch (Exception e) {
                log.warn("事务提交后批量推送笔记到粉丝收件箱失败, blogId={}, batchStart={}, batchSize={}",
                        blogId, start, batch.size(), e);
            }
        }
    }

    private ScrollResult buildEmptyScrollResult(long minTime, int offset) {
        ScrollResult scrollResult = new ScrollResult();
        scrollResult.setList(Collections.emptyList());
        scrollResult.setMinTime(minTime);
        scrollResult.setOffset(offset);
        return scrollResult;
    }

    private int normalizeCurrent(Integer current) {
        return current == null || current < 1 ? 1 : current;
    }

    private void runAfterCommit(Runnable action) {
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
}
