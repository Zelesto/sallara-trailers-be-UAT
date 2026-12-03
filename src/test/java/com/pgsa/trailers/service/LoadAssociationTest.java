package com.pgsa.trailers.service;

import com.pgsa.trailers.entity.ops.Load;
import com.pgsa.trailers.entity.ops.Trip;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LoadAssociationTest {
    @Test
    void builderLoadAddsAndRemovesTripUsingLoadNumber() {
        Load load = Load.builder().loadNumber("LOAD-2026-000015").build();
        Trip trip = new Trip();
        load.addTrip(trip);
        assertEquals(1, load.getTrips().size());
        assertSame(load, trip.getLoad());
        assertEquals("LOAD-2026-000015", trip.getLoadId());
        load.removeTrip(trip);
        assertNull(trip.getLoad());
        assertNull(trip.getLoadId());
    }

    @Test
    void addTripHandlesExplicitNullCollection() {
        Load load = Load.builder().loadNumber("LOAD-1").trips(null).build();
        load.addTrip(new Trip());
        assertEquals(1, load.getTrips().size());
    }
}
