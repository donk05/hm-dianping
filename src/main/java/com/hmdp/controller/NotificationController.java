package com.hmdp.controller;

import com.hmdp.dto.Result;
import com.hmdp.service.INotificationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

/**
 * 互动消息通知接口（O5：未读计数、分类分页列表、单条/全部已读）
 */
@RestController
@RequestMapping("/notification")
public class NotificationController {

    @Resource
    private INotificationService notificationService;

    @GetMapping("/unread-count")
    public Result queryUnreadCount() {
        return notificationService.queryUnreadCount();
    }

    @GetMapping("/list")
    public Result queryNotifications(
            @RequestParam(value = "current", defaultValue = "1") Integer current,
            @RequestParam(value = "type", required = false) Integer type
    ) {
        return notificationService.queryNotifications(current, type);
    }

    @PutMapping("/read/{id}")
    public Result markRead(@PathVariable("id") Long id) {
        return notificationService.markRead(id);
    }

    @PutMapping("/read-all")
    public Result markAllRead() {
        return notificationService.markAllRead();
    }
}
