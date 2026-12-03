package com.pgsa.trailers.service;

import com.pgsa.trailers.entity.attendance.AppNotification;
import com.pgsa.trailers.repository.AppNotificationRepository;
import com.pgsa.trailers.repository.AppUserRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FuelNotificationTest {
    @Test
    void pendingFuelStaysVisibleAndCountedEvenAfterItWasRead() {
        AppNotificationRepository repository = mock(AppNotificationRepository.class);
        NotificationService service = new NotificationService(repository, mock(AppUserRepository.class));
        AppNotification notification = new AppNotification();
        notification.setType("FUEL_SLIP_PENDING");
        notification.setReadAt(LocalDateTime.now());
        when(repository.findPendingFuelSlips(1L)).thenReturn(List.of(notification));
        when(repository.findTop20ByRecipient_IdOrderByCreatedAtDesc(1L)).thenReturn(List.of(notification));
        when(repository.countUnreadNonFuel(1L)).thenReturn(2L);

        assertEquals(1, service.listForUser(1L).size());
        assertEquals(3L, service.countUnread(1L));
    }
}
