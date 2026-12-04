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
import java.util.List;

@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("tb_blog_comments")
public class BlogComments implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long userId;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long blogId;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long parentId;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long answerId;

    private String content;

    private Integer liked;

    public static final int STATUS_NORMAL = 0;
    public static final int STATUS_REPORTED = 1;
    public static final int STATUS_HIDDEN = 2;

    private Integer status;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    @TableField(exist = false)
    private String nickName;

    @TableField(exist = false)
    private String icon;

    @TableField(exist = false)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long replyToUserId;

    @TableField(exist = false)
    private String replyToNickName;

    @TableField(exist = false)
    private Boolean isLike;

    @TableField(exist = false)
    private Long replyCount;

    @TableField(exist = false)
    private List<BlogComments> replies;
}
