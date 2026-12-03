package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.AppNotificationDTO;
import com.pgsa.trailers.entity.attendance.AppNotification;
import com.pgsa.trailers.entity.security.AppUser;
import com.pgsa.trailers.repository.AppNotificationRepository;
import com.pgsa.trailers.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class NotificationService {

    private final AppNotificationRepository notificationRepository;
    private final AppUserRepository userRepository;

    public void notifyRoles(Collection<String> roleNames, String title, String message,
                            String type, String entityType, Long entityId, String targetPath) {
        if (roleNames.isEmpty()) {
            return;
        }
        for (AppUser recipient : userRepository.findEnabledUsersByRoleNames(roleNames)) {
            AppNotification notification = new AppNotification();
            notification.setRecipient(recipient);
            notification.setTitle(title);
            notification.setMessage(message);
            notification.setType(type);
            notification.setEntityType(entityType);
            notification.setEntityId(entityId);
            notification.setTargetPath(targetPath);
            notificationRepository.save(notification);
        }
    }

    @Transactional(readOnly = true)
    public List<AppNotificationDTO> listForUser(Long recipientId) {
        List<AppNotificationDTO> notifications = new java.util.ArrayList<>(
                notificationRepository.findPendingFuelSlips(recipientId).stream().map(this::toDto).toList());
        notifications.addAll(notificationRepository.findTop20ByRecipient_IdOrderByCreatedAtDesc(recipientId)
                .stream()
                .filter(notification -> !"FUEL_SLIP_PENDING".equals(notification.getType()))
                .map(this::toDto)
                .toList());
        return notifications;
    }

    @Transactional(readOnly = true)
    public long countUnread(Long recipientId) {
        return notificationRepository.countUnreadNonFuel(recipientId)
                + notificationRepository.findPendingFuelSlips(recipientId).size();
    }

    public AppNotificationDTO markRead(Long id, Long recipientId) {
        AppNotification notification = notificationRepository.findByIdAndRecipient_Id(id, recipientId)
                .orElseThrow(() -> new IllegalArgumentException("Notification not found"));
        if (notification.getReadAt() == null) {
            notification.setReadAt(LocalDateTime.now());
        }
        return toDto(notificationRepository.save(notification));
    }

    private AppNotificationDTO toDto(AppNotification notification) {
        return new AppNotificationDTO(notification.getId(), notification.getTitle(), notification.getMessage(),
                notification.getType(), notification.getEntityType(), notification.getEntityId(),
                notification.getTargetPath(), notification.getReadAt(), notification.getCreatedAt());
    }
}
