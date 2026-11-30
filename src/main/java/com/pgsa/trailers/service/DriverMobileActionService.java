package com.pgsa.trailers.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.entity.attendance.DriverMobileActionReceipt;
import com.pgsa.trailers.repository.DriverMobileActionReceiptRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class DriverMobileActionService {

    private final DriverMobileActionReceiptRepository receiptRepository;
    private final ObjectMapper objectMapper;

    @Transactional
    public <T> T execute(Driver driver, String clientActionId, String actionType,
                         Class<T> responseType, Supplier<T> action) {
        validateActionId(clientActionId);
        var existing = receiptRepository.findByDriverIdAndClientActionId(driver.getId(), clientActionId);
        if (existing.isPresent()) {
            DriverMobileActionReceipt receipt = existing.get();
            if (!receipt.getActionType().equals(actionType)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "This action ID was already used for a different action");
            }
            return deserialize(receipt.getResponseJson(), responseType);
        }

        T response = action.get();
        DriverMobileActionReceipt receipt = new DriverMobileActionReceipt();
        receipt.setDriver(driver);
        receipt.setClientActionId(clientActionId);
        receipt.setActionType(actionType);
        receipt.setResponseJson(serialize(response));
        receipt.setCreatedAt(LocalDateTime.now());
        receiptRepository.save(receipt);
        return response;
    }

    private void validateActionId(String clientActionId) {
        try {
            UUID.fromString(clientActionId);
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "A valid client action ID is required");
        }
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not persist the driver action response", exception);
        }
    }

    private <T> T deserialize(String value, Class<T> responseType) {
        try {
            return objectMapper.readValue(value, responseType);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not replay the driver action response", exception);
        }
    }
}
