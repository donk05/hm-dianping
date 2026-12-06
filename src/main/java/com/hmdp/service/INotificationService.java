package com.hmdp.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.hmdp.dto.Result;
import com.hmdp.entity.Notification;

public interface INotificationService extends IService<Notification> {

    /**
     * 持久化互动消息并同步维护未读计数缓存
     */
    void recordNotification(Notification notification);

    /**
     * 查询当前登录用户的未读消息总数
     */
    Result queryUnreadCount();

    /**
     * 分页查询当前用户的互动消息列表（支持按 type 筛选：1点赞 2评论 3关注）
     */
    Result queryNotifications(Integer current, Integer type);

    /**
     * 将单条消息标记为已读
     */
    Result markRead(Long id);

    /**
     * 将当前用户全部消息一键标记为已读
     */
    Result markAllRead();
}
