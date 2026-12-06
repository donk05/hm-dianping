package com.hmdp.mq;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 社区互动事件消息（O5：通过 RocketMQ 异步解耦写入 tb_notification 与未读计数）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class InteractionEventMessage implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 接收通知的用户 ID */
    private Long userId;

    /** 触发互动的用户 ID */
    private Long actorId;

    /** 通知类型：1点赞笔记 2评论回复 3新增关注 */
    private Integer type;

    /** 目标类型：1笔记 2评论 3用户 */
    private Integer targetType;

    /** 目标 ID（笔记 ID 或触发者用户 ID） */
    private Long targetId;

    /** 互动内容摘要 */
    private String content;

    /** 事件发生时间戳（毫秒） */
    private Long occurredAt;
}
