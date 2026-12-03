package com.pgsa.trailers.service;

import com.pgsa.trailers.service.routing.Coordinates;
import com.pgsa.trailers.service.routing.GeocodingService;
import com.pgsa.trailers.service.routing.RoutingEngine;
import com.pgsa.trailers.service.routing.RoutingProvider;
import com.pgsa.trailers.service.routing.RoutingResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RoutingEngineCoordinatesTest {
    @Test
    void routesCoordinatesAndAddressWithoutGeocodingTheCoordinates() {
        GeocodingService geocoder = mock(GeocodingService.class);
        RoutingProvider provider = mock(RoutingProvider.class);
        Coordinates origin = new Coordinates(-26.2, 28.0);
        Coordinates destination = new Coordinates(-29.8, 31.0);
        when(geocoder.geocode("Durban")).thenReturn(destination);
        when(provider.supports("CAR")).thenReturn(true);
        when(provider.calculate(eq(origin), eq(destination), eq("CAR"), any()))
                .thenReturn(new RoutingResult(origin, destination, BigDecimal.TEN, BigDecimal.ONE, "test", null));

        new RoutingEngine(List.of(provider), geocoder).calculateRoute("-26.2, 28.0", "Durban", "CAR");

        verify(geocoder, never()).geocode("-26.2, 28.0");
        verify(provider).calculate(eq(origin), eq(destination), eq("CAR"), any());
    }

    @Test
    void rejectsCoordinatesOutsideTheirValidRange() {
        GeocodingService geocoder = mock(GeocodingService.class);
        when(geocoder.geocode("Durban")).thenReturn(new Coordinates(-29.8, 31.0));
        RoutingEngine engine = new RoutingEngine(List.of(), geocoder);
        assertThrows(RuntimeException.class, () -> engine.calculateRoute("91,28", "Durban", "CAR"));
    }
}
