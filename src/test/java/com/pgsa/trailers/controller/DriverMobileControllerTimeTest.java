package com.pgsa.trailers.controller;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DriverMobileControllerTimeTest {

    private static final ZoneId SOUTH_AFRICA = ZoneId.of("Africa/Johannesburg");

    @Test
    void acceptsCurrentSouthAfricanLocalEventTimeOnUtcServer() {
        LocalDateTime eventTime = LocalDateTime.now(SOUTH_AFRICA).plusMinutes(1);

        assertFalse(DriverMobileController.isEventTimeTooFarAhead(eventTime));
    }

    @Test
    void stillRejectsEventTimeMoreThanFiveMinutesAhead() {
        LocalDateTime eventTime = LocalDateTime.now(SOUTH_AFRICA).plusMinutes(6);

        assertTrue(DriverMobileController.isEventTimeTooFarAhead(eventTime));
    }
}
