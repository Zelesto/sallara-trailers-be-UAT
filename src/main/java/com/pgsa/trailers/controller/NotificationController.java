package com.pgsa.trailers.controller;

import com.pgsa.trailers.dto.AppNotificationDTO;
import com.pgsa.trailers.service.NotificationService;
import com.pgsa.trailers.service.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class NotificationController {

    private final NotificationService notificationService;
    private final SecurityUtil securityUtil;

    @GetMapping
    public List<AppNotificationDTO> listNotifications() {
        return notificationService.listForUser(securityUtil.getCurrentUserId());
    }

    @GetMapping("/unread-count")
    public Map<String, Long> unreadCount() {
        return Map.of("count", notificationService.countUnread(securityUtil.getCurrentUserId()));
    }

    @PatchMapping("/{id}/read")
    public AppNotificationDTO markRead(@PathVariable Long id) {
        return notificationService.markRead(id, securityUtil.getCurrentUserId());
    }
}
