package com.hmdp.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 互动消息通知实体（点赞、评论回复、关注）
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("tb_notification")
public class Notification implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final int TYPE_LIKE = 1;
    public static final int TYPE_COMMENT = 2;
    public static final int TYPE_FOLLOW = 3;

    public static final int TARGET_BLOG = 1;
    public static final int TARGET_COMMENT = 2;
    public static final int TARGET_USER = 3;

    @TableId(value = "id", type = IdType.AUTO)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long userId;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long actorId;

    /**
     * 通知类型：1点赞笔记 2评论回复 3新增关注
     */
    private Integer type;

    /**
     * 关联目标类型：1笔记 2评论 3用户
     */
    private Integer targetType;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long targetId;

    /**
     * 互动摘要内容（评论片段或笔记标题）
     */
    private String content;

    /**
     * 是否已读：0未读 1已读
     */
    private Integer isRead;

    private LocalDateTime createTime;

    @TableField(exist = false)
    private String actorNickName;

    @TableField(exist = false)
    private String actorIcon;

    @TableField(exist = false)
    private String targetTitle;

    @TableField(exist = false)
    private String targetCover;
}
