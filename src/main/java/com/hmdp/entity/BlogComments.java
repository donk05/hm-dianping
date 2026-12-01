package com.hmdp.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * <p>
 * 
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("tb_blog_comments")
public class BlogComments implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 用户id
     */
    private Long userId;

    /**
     * 探店id
     */
    private Long blogId;

    /**
     * 关联的1级评论id，如果是一级评论，则值为0
     */
    private Long parentId;

    /**
     * 回复的评论id
     */
    private Long answerId;

    /**
     * 回复的内容
     */
    private String content;

    /**
     * 点赞数
     */
    private Integer liked;

    public static final int STATUS_NORMAL = 0;
    public static final int STATUS_REPORTED = 1;
    public static final int STATUS_HIDDEN = 2;

    /**
     * 状态，0：正常，1：被举报，2：禁止查看
     */
    private Integer status;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 评论发布者昵称
     */
    @TableField(exist = false)
    private String nickName;

    /**
     * 评论发布者头像
     */
    @TableField(exist = false)
    private String icon;

    /**
     * 被回复用户id
     */
    @TableField(exist = false)
    private Long replyToUserId;

    /**
     * 被回复用户昵称
     */
    @TableField(exist = false)
    private String replyToNickName;

    /**
     * 当前用户是否已点赞
     */
    @TableField(exist = false)
    private Boolean isLike;

    /**
     * 一级评论下的有效子评论总数
     */
    @TableField(exist = false)
    private Long replyCount;

    /**
     * 一级评论默认预取的子评论列表
     */
    @TableField(exist = false)
    private List<BlogComments> replies;

}
