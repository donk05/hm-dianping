package com.hmdp.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.CommentReplyCountDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.BlogComments;
import com.hmdp.entity.Notification;
import com.hmdp.entity.User;
import com.hmdp.mapper.BlogCommentsMapper;
import com.hmdp.mq.InteractionEventProducer;
import com.hmdp.service.IBlogCommentsService;
import com.hmdp.service.IBlogService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class BlogCommentsServiceImpl extends ServiceImpl<BlogCommentsMapper, BlogComments> implements IBlogCommentsService {

    private static final int MAX_CONTENT_LENGTH = 255;
    private static final int PREVIEW_REPLY_LIMIT = 3;
    private static final long LOCK_WAIT_MILLIS = 3000L;

    @Resource
    private IBlogService blogService;
    @Resource
    private IUserService userService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private RedissonClient redissonClient;
    @Autowired(required = false)
    private InteractionEventProducer interactionEventProducer;

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Result saveComment(BlogComments comment) {
        UserDTO loginUser = UserHolder.getUser();
        if (loginUser == null || loginUser.getId() == null) {
            return Result.fail("请先登录");
        }
        if (comment == null || comment.getBlogId() == null || comment.getBlogId() <= 0) {
            return Result.fail("笔记id不能为空");
        }
        if (StrUtil.isBlank(comment.getContent())) {
            return Result.fail("评论内容不能为空");
        }
        String trimmedContent = comment.getContent().trim();
        if (trimmedContent.length() > MAX_CONTENT_LENGTH) {
            return Result.fail("评论内容不能超过255字");
        }

        Long rawParentId = comment.getParentId();
        Long rawAnswerId = comment.getAnswerId();
        if ((rawParentId != null && rawParentId < 0) || (rawAnswerId != null && rawAnswerId < 0)) {
            return Result.fail("评论回复目标不合法");
        }

        Long blogId = comment.getBlogId();
        Blog blog = blogService.getById(blogId);
        if (blog == null) {
            return Result.fail("笔记不存在");
        }

        long rootParentId = 0L;
        long normalizedAnswerId = 0L;
        Long replyToUserId = null;

        boolean isReply = (rawParentId != null && rawParentId > 0L)
                || (rawAnswerId != null && rawAnswerId > 0L);
        if (isReply) {
            Long targetId = (rawAnswerId != null && rawAnswerId > 0L) ? rawAnswerId : rawParentId;
            BlogComments target = getById(targetId);
            if (target == null || !isVisible(target)) {
                return Result.fail("回复的目标评论不存在或已删除");
            }
            if (!Objects.equals(target.getBlogId(), blogId)) {
                return Result.fail("目标评论不属于当前笔记");
            }
            boolean targetIsRoot = isRootComment(target);
            rootParentId = targetIsRoot ? target.getId() : target.getParentId();
            if (!targetIsRoot) {
                BlogComments rootParent = getById(rootParentId);
                if (rootParent == null || !isVisible(rootParent) || !Objects.equals(rootParent.getBlogId(), blogId)) {
                    return Result.fail("目标评论所属主评论已删除");
                }
            }
            normalizedAnswerId = target.getId();
            replyToUserId = target.getUserId();
        }

        LocalDateTime now = LocalDateTime.now();
        BlogComments entity = new BlogComments();
        entity.setUserId(loginUser.getId());
        entity.setBlogId(blogId);
        entity.setParentId(rootParentId);
        entity.setAnswerId(normalizedAnswerId);
        entity.setContent(trimmedContent);
        entity.setLiked(0);
        entity.setStatus(BlogComments.STATUS_NORMAL);
        entity.setCreateTime(now);
        entity.setUpdateTime(now);

        boolean saved = save(entity);
        if (!saved || entity.getId() == null) {
            return Result.fail("发表评论失败");
        }

        boolean updated = blogService.update(new UpdateWrapper<Blog>()
                .setSql("comments = IFNULL(comments, 0) + 1")
                .eq("id", blogId));
        if (!updated) {
            throw new IllegalStateException("更新笔记评论数失败, blogId=" + blogId);
        }
        final Long blogAuthorId = blog.getUserId();
        final Long finalReplyToUserId = replyToUserId;
        final Long actorId = loginUser.getId();
        runAfterCommit(() -> {
            blogService.refreshBlogHotScoreSafely(blogId);
            if (interactionEventProducer != null) {
                interactionEventProducer.sendInteractionSafely(
                        blogAuthorId,
                        actorId,
                        Notification.TYPE_COMMENT,
                        Notification.TARGET_BLOG,
                        blogId,
                        trimmedContent
                );
                if (finalReplyToUserId != null && !Objects.equals(finalReplyToUserId, blogAuthorId)) {
                    interactionEventProducer.sendInteractionSafely(
                            finalReplyToUserId,
                            actorId,
                            Notification.TYPE_COMMENT,
                            Notification.TARGET_BLOG,
                            blogId,
                            trimmedContent
                    );
                }
            }
        });

        entity.setNickName(loginUser.getNickName());
        entity.setIcon(loginUser.getIcon());
        entity.setIsLike(false);
        if (rootParentId == 0L) {
            entity.setReplyCount(0L);
            entity.setReplies(Collections.emptyList());
        } else {
            entity.setReplyToUserId(replyToUserId);
            if (Objects.equals(replyToUserId, loginUser.getId())) {
                entity.setReplyToNickName(loginUser.getNickName());
            } else if (replyToUserId != null) {
                User replyToUser = userService.getById(replyToUserId);
                if (replyToUser != null) {
                    entity.setReplyToNickName(replyToUser.getNickName());
                }
            }
        }
        return Result.ok(entity);
    }

    @Override
    public Result queryCommentsByBlogId(Long blogId, Integer current) {
        if (blogId == null || blogId <= 0) {
            return Result.fail("笔记id不能为空");
        }
        int safeCurrent = normalizeCurrent(current);
        QueryWrapper<BlogComments> wrapper = new QueryWrapper<BlogComments>()
                .eq("blog_id", blogId)
                .eq("parent_id", 0L)
                .and(w -> w.isNull("status").or().eq("status", BlogComments.STATUS_NORMAL))
                .orderByDesc("IFNULL(liked, 0)")
                .orderByDesc("id");
        Page<BlogComments> page = page(new Page<>(safeCurrent, SystemConstants.MAX_PAGE_SIZE), wrapper);
        List<BlogComments> parents = (page == null || page.getRecords() == null)
                ? Collections.emptyList()
                : page.getRecords();
        long total = page == null ? 0L : page.getTotal();
        if (parents.isEmpty()) {
            return Result.ok(Collections.emptyList(), total);
        }

        List<Long> parentIds = new ArrayList<>(parents.size());
        Map<Long, BlogComments> knownComments = new LinkedHashMap<>(parents.size() * 2);
        for (BlogComments parent : parents) {
            if (parent != null && parent.getId() != null) {
                parentIds.add(parent.getId());
                knownComments.put(parent.getId(), parent);
            }
        }

        Map<Long, Long> replyCountMap = new HashMap<>();
        List<Long> parentIdsWithReplies = new ArrayList<>();
        if (!parentIds.isEmpty()) {
            List<CommentReplyCountDTO> countList = baseMapper.selectReplyCountsByParentIds(parentIds);
            if (countList != null) {
                for (CommentReplyCountDTO dto : countList) {
                    if (dto != null && dto.getParentId() != null) {
                        long cnt = dto.getReplyCount() == null ? 0L : dto.getReplyCount();
                        replyCountMap.put(dto.getParentId(), cnt);
                        if (cnt > 0L) {
                            parentIdsWithReplies.add(dto.getParentId());
                        }
                    }
                }
            }
        }

        Map<Long, List<BlogComments>> previewRepliesMap = new HashMap<>();
        List<BlogComments> allReplies = new ArrayList<>();
        if (!parentIdsWithReplies.isEmpty()) {
            List<BlogComments> fetchedReplies = baseMapper.selectPreviewRepliesByParentIds(
                    parentIdsWithReplies, PREVIEW_REPLY_LIMIT);
            if (fetchedReplies != null) {
                for (BlogComments reply : fetchedReplies) {
                    if (reply == null || reply.getParentId() == null) {
                        continue;
                    }
                    previewRepliesMap.computeIfAbsent(reply.getParentId(), k -> new ArrayList<>()).add(reply);
                }
            }
            for (Map.Entry<Long, List<BlogComments>> entry : previewRepliesMap.entrySet()) {
                List<BlogComments> group = entry.getValue();
                group.sort(Comparator.comparing(BlogComments::getId, Comparator.nullsLast(Comparator.naturalOrder())));
                if (group.size() > PREVIEW_REPLY_LIMIT) {
                    group = new ArrayList<>(group.subList(0, PREVIEW_REPLY_LIMIT));
                    entry.setValue(group);
                }
                for (BlogComments reply : group) {
                    if (reply.getId() != null) {
                        knownComments.put(reply.getId(), reply);
                    }
                    allReplies.add(reply);
                }
            }
        }

        for (BlogComments parent : parents) {
            if (parent == null || parent.getId() == null) {
                continue;
            }
            parent.setReplyCount(replyCountMap.getOrDefault(parent.getId(), 0L));
            List<BlogComments> replies = previewRepliesMap.get(parent.getId());
            parent.setReplies(replies == null ? Collections.emptyList() : replies);
        }

        List<BlogComments> allComments = new ArrayList<>(parents.size() + allReplies.size());
        allComments.addAll(parents);
        allComments.addAll(allReplies);

        resolveReplyTargets(allReplies, knownComments);
        enrichComments(allComments);
        return Result.ok(parents, total);
    }

    @Override
    public Result queryRepliesByParentId(Long parentId, Integer current) {
        if (parentId == null || parentId <= 0) {
            return Result.fail("主评论id不能为空");
        }
        BlogComments parent = getById(parentId);
        if (parent == null || !isVisible(parent)) {
            return Result.ok(Collections.emptyList(), 0L);
        }

        int safeCurrent = normalizeCurrent(current);
        QueryWrapper<BlogComments> wrapper = new QueryWrapper<BlogComments>()
                .eq("parent_id", parentId)
                .and(w -> w.isNull("status").or().eq("status", BlogComments.STATUS_NORMAL))
                .orderByAsc("id");
        Page<BlogComments> page = page(new Page<>(safeCurrent, SystemConstants.MAX_PAGE_SIZE), wrapper);
        List<BlogComments> replies = (page == null || page.getRecords() == null)
                ? Collections.emptyList()
                : page.getRecords();
        long total = page == null ? 0L : page.getTotal();
        if (replies.isEmpty()) {
            return Result.ok(Collections.emptyList(), total);
        }

        Map<Long, BlogComments> knownComments = new LinkedHashMap<>(replies.size() + 1);
        knownComments.put(parent.getId(), parent);
        for (BlogComments reply : replies) {
            if (reply != null && reply.getId() != null) {
                knownComments.put(reply.getId(), reply);
            }
        }

        resolveReplyTargets(replies, knownComments);
        enrichComments(replies);
        return Result.ok(replies, total);
    }

    @Override
    public Result likeComment(Long id) {
        if (id == null || id <= 0) {
            return Result.fail("评论id不能为空");
        }
        UserDTO loginUser = UserHolder.getUser();
        if (loginUser == null || loginUser.getId() == null) {
            return Result.fail("请先登录");
        }
        Long userId = loginUser.getId();
        String lockKey = RedisConstants.LOCK_COMMENT_LIKE_KEY + id + ":" + userId;
        RLock lock = redissonClient.getLock(lockKey);
        boolean locked = false;
        try {
            locked = lock.tryLock(LOCK_WAIT_MILLIS, TimeUnit.MILLISECONDS);
            if (!locked) {
                log.warn("评论点赞获取分布式锁超时, commentId={}, userId={}, lockKey={}", id, userId, lockKey);
                return Result.fail("操作过于频繁，请稍后重试");
            }
            BlogComments comment = getById(id);
            if (comment == null || !isVisible(comment)) {
                return Result.fail("评论不存在或已删除");
            }

            String key = RedisConstants.COMMENT_LIKED_KEY + id;
            String member = userId.toString();
            Double score = stringRedisTemplate.opsForZSet().score(key, member);
            int currentLiked = comment.getLiked() == null ? 0 : Math.max(0, comment.getLiked());
            boolean newIsLike;
            int newLiked;
            if (score == null) {
                boolean updated = update(new UpdateWrapper<BlogComments>()
                        .setSql("liked = IFNULL(liked, 0) + 1")
                        .eq("id", id)
                        .and(w -> w.isNull("status").or().eq("status", BlogComments.STATUS_NORMAL)));
                if (!updated) {
                    return Result.fail("点赞失败");
                }
                stringRedisTemplate.opsForZSet().add(key, member, System.currentTimeMillis());
                newIsLike = true;
                newLiked = currentLiked + 1;
            } else {
                boolean updated = update(new UpdateWrapper<BlogComments>()
                        .setSql("liked = CASE WHEN liked IS NOT NULL AND liked > 0 THEN liked - 1 ELSE 0 END")
                        .eq("id", id)
                        .and(w -> w.isNull("status").or().eq("status", BlogComments.STATUS_NORMAL)));
                if (!updated) {
                    return Result.fail("取消点赞失败");
                }
                stringRedisTemplate.opsForZSet().remove(key, member);
                newIsLike = false;
                newLiked = Math.max(0, currentLiked - 1);
            }

            Map<String, Object> resultData = new HashMap<>(4);
            resultData.put("isLike", newIsLike);
            resultData.put("liked", newLiked);
            return Result.ok(resultData);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("评论点赞等待分布式锁被中断, commentId={}, userId={}, lockKey={}", id, userId, lockKey, e);
            return Result.fail("操作被中断，请稍后重试");
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Result deleteComment(Long id) {
        if (id == null || id <= 0) {
            return Result.fail("评论id不能为空");
        }
        UserDTO loginUser = UserHolder.getUser();
        if (loginUser == null || loginUser.getId() == null) {
            return Result.fail("请先登录");
        }

        BlogComments comment = getById(id);
        if (comment == null || !isVisible(comment)) {
            return Result.fail("评论不存在或已删除");
        }

        Blog blog = blogService.getById(comment.getBlogId());
        boolean isCommentAuthor = Objects.equals(comment.getUserId(), loginUser.getId());
        boolean isBlogAuthor = blog != null && Objects.equals(blog.getUserId(), loginUser.getId());
        if (!isCommentAuthor && !isBlogAuthor) {
            return Result.fail("无权删除该评论");
        }

        int selfDeleted = baseMapper.update(null, new UpdateWrapper<BlogComments>()
                .set("status", BlogComments.STATUS_HIDDEN)
                .eq("id", id)
                .and(w -> w.isNull("status").or().eq("status", BlogComments.STATUS_NORMAL)));
        if (selfDeleted == 0) {
            return Result.fail("评论已删除");
        }

        int childDeleted = 0;
        if (isRootComment(comment)) {
            childDeleted = baseMapper.update(null, new UpdateWrapper<BlogComments>()
                    .set("status", BlogComments.STATUS_HIDDEN)
                    .eq("parent_id", id)
                    .and(w -> w.isNull("status").or().eq("status", BlogComments.STATUS_NORMAL)));
        }

        int delta = selfDeleted + childDeleted;
        if (delta > 0 && comment.getBlogId() != null) {
            blogService.update(new UpdateWrapper<Blog>()
                    .setSql("comments = CASE WHEN comments IS NOT NULL AND comments >= " + delta
                            + " THEN comments - " + delta + " ELSE 0 END")
                    .eq("id", comment.getBlogId()));
        }

        Long targetBlogId = comment.getBlogId();
        runAfterCommit(() -> {
            deleteCommentLikeKeySafely(id);
            if (targetBlogId != null) {
                blogService.refreshBlogHotScoreSafely(targetBlogId);
            }
        });
        return Result.ok(delta);
    }

    private void resolveReplyTargets(List<BlogComments> replies, Map<Long, BlogComments> knownComments) {
        if (replies == null || replies.isEmpty()) {
            return;
        }
        Set<Long> missingAnswerIds = new LinkedHashSet<>();
        for (BlogComments reply : replies) {
            if (reply == null) {
                continue;
            }
            Long answerId = reply.getAnswerId();
            if (answerId != null && answerId > 0L && !knownComments.containsKey(answerId)) {
                missingAnswerIds.add(answerId);
            }
        }
        if (!missingAnswerIds.isEmpty()) {
            List<BlogComments> extraTargets = listByIds(missingAnswerIds);
            if (extraTargets != null) {
                for (BlogComments target : extraTargets) {
                    if (target != null && target.getId() != null) {
                        knownComments.put(target.getId(), target);
                    }
                }
            }
        }
        for (BlogComments reply : replies) {
            if (reply == null) {
                continue;
            }
            Long answerId = reply.getAnswerId();
            BlogComments target = (answerId != null && answerId > 0L)
                    ? knownComments.get(answerId)
                    : knownComments.get(reply.getParentId());
            if (target != null) {
                reply.setReplyToUserId(target.getUserId());
            }
        }
    }

    private void enrichComments(List<BlogComments> comments) {
        if (comments == null || comments.isEmpty()) {
            return;
        }
        Set<Long> userIds = new LinkedHashSet<>();
        for (BlogComments comment : comments) {
            if (comment == null) {
                continue;
            }
            if (comment.getUserId() != null) {
                userIds.add(comment.getUserId());
            }
            if (comment.getReplyToUserId() != null) {
                userIds.add(comment.getReplyToUserId());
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

        List<BlogComments> validComments = new ArrayList<>(comments.size());
        for (BlogComments comment : comments) {
            if (comment == null) {
                continue;
            }
            if (comment.getLiked() == null) {
                comment.setLiked(0);
            }
            User author = comment.getUserId() == null ? null : userMap.get(comment.getUserId());
            if (author != null) {
                comment.setNickName(author.getNickName());
                comment.setIcon(author.getIcon());
            }
            if (comment.getReplyToUserId() != null) {
                User replyToUser = userMap.get(comment.getReplyToUserId());
                if (replyToUser != null) {
                    comment.setReplyToNickName(replyToUser.getNickName());
                }
            }
            if (comment.getId() != null) {
                validComments.add(comment);
            }
        }

        fillLikeStatus(validComments);
    }

    private void fillLikeStatus(List<BlogComments> validComments) {
        if (validComments.isEmpty()) {
            return;
        }
        UserDTO loginUser = UserHolder.getUser();
        if (loginUser == null || loginUser.getId() == null) {
            for (BlogComments comment : validComments) {
                comment.setIsLike(false);
            }
            return;
        }

        String loginUserIdStr = loginUser.getId().toString();
        if (validComments.size() == 1) {
            BlogComments single = validComments.get(0);
            try {
                Double score = stringRedisTemplate.opsForZSet()
                        .score(RedisConstants.COMMENT_LIKED_KEY + single.getId(), loginUserIdStr);
                single.setIsLike(score != null);
            } catch (Exception e) {
                log.warn("查询单条评论点赞状态失败, commentId={}, userId={}", single.getId(), loginUserIdStr, e);
                single.setIsLike(false);
            }
            return;
        }

        try {
            List<Object> scores = stringRedisTemplate.executePipelined(new SessionCallback<Object>() {
                @Override
                @SuppressWarnings("unchecked")
                public Object execute(RedisOperations operations) throws DataAccessException {
                    for (BlogComments comment : validComments) {
                        operations.opsForZSet().score(
                                RedisConstants.COMMENT_LIKED_KEY + comment.getId(), loginUserIdStr);
                    }
                    return null;
                }
            });
            for (int i = 0; i < validComments.size(); i++) {
                boolean liked = scores != null && i < scores.size() && scores.get(i) != null;
                validComments.get(i).setIsLike(liked);
            }
        } catch (Exception e) {
            log.warn("批量查询评论点赞状态失败, userId={}, commentCount={}", loginUserIdStr, validComments.size(), e);
            for (BlogComments comment : validComments) {
                comment.setIsLike(false);
            }
        }
    }

    private void deleteCommentLikeKeySafely(Long commentId) {
        try {
            stringRedisTemplate.delete(RedisConstants.COMMENT_LIKED_KEY + commentId);
        } catch (Exception e) {
            log.warn("事务提交后清理评论点赞Key失败, commentId={}", commentId, e);
        }
    }

    private boolean isVisible(BlogComments comment) {
        return comment != null && (comment.getStatus() == null || comment.getStatus() == BlogComments.STATUS_NORMAL);
    }

    private boolean isRootComment(BlogComments comment) {
        return comment.getParentId() == null || comment.getParentId() == 0L;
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
