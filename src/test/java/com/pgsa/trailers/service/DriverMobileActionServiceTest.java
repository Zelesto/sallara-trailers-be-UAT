package com.pgsa.trailers.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.entity.attendance.DriverMobileActionReceipt;
import com.pgsa.trailers.repository.DriverMobileActionReceiptRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class DriverMobileActionServiceTest {

    private DriverMobileActionReceiptRepository receiptRepository;
    private DriverMobileActionService service;
    private Driver driver;

    @BeforeEach
    void setUp() {
        receiptRepository = mock(DriverMobileActionReceiptRepository.class);
        service = new DriverMobileActionService(receiptRepository, new ObjectMapper());
        driver = new Driver();
        driver.setId(42L);
    }

    @Test
    void repeatedActionReturnsStoredResponseWithoutRepeatingMutation() {
        String actionId = "e75f95c8-a61a-46f8-b203-7245c93d81f7";
        AtomicInteger mutations = new AtomicInteger();
        DriverMobileActionReceipt receipt = new DriverMobileActionReceipt();
        receipt.setActionType("PUNCH");
        receipt.setResponseJson("{\"result\":\"saved\"}");
        when(receiptRepository.findByDriverIdAndClientActionId(42L, actionId))
                .thenReturn(Optional.empty(), Optional.of(receipt));

        ActionResponse first = service.execute(driver, actionId, "PUNCH", ActionResponse.class, () -> {
            mutations.incrementAndGet();
            return new ActionResponse("saved");
        });
        ActionResponse replay = service.execute(driver, actionId, "PUNCH", ActionResponse.class, () -> {
            mutations.incrementAndGet();
            return new ActionResponse("duplicated");
        });

        assertEquals(first, replay);
        assertEquals(1, mutations.get());
        verify(receiptRepository, times(1)).save(any(DriverMobileActionReceipt.class));
    }

    @Test
    void actionIdCannotBeReusedForAnotherActionType() {
        String actionId = "e75f95c8-a61a-46f8-b203-7245c93d81f7";
        DriverMobileActionReceipt receipt = new DriverMobileActionReceipt();
        receipt.setActionType("PUNCH");
        receipt.setResponseJson("{\"result\":\"saved\"}");
        when(receiptRepository.findByDriverIdAndClientActionId(42L, actionId))
                .thenReturn(Optional.of(receipt));

        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.execute(driver, actionId, "TRIP_START", ActionResponse.class,
                        () -> new ActionResponse("unexpected")));
        verify(receiptRepository, never()).save(any(DriverMobileActionReceipt.class));
    }

    private record ActionResponse(String result) {}
}
