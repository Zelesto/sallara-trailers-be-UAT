package com.pgsa.trailers.service;

import com.pgsa.trailers.entity.assets.Vehicle;
import com.pgsa.trailers.entity.ops.Load;
import com.pgsa.trailers.entity.ops.Trip;
import com.pgsa.trailers.entity.ops.auto.TripMetricsEventListener;
import com.pgsa.trailers.entity.ops.auto.TripPlannedEvent;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.properties.hibernate.hbm2ddl.auto=create-drop",
        "spring.jpa.properties.jakarta.persistence.schema-generation.database.action=drop-and-create"
})
@ActiveProfiles("test")
class LoadAndTripEventIntegrationTest {
    @Autowired EntityManager entityManager;
    @Autowired TransactionTemplate transactions;
    @Autowired ApplicationEventPublisher publisher;
    @SpyBean TripMetricsEventListener listener;

    @Test
    void persistsNewAndReassignedLoadAssociations() {
        transactions.executeWithoutResult(status -> {
            Vehicle vehicle = new Vehicle();
            vehicle.setRegistrationNumber("TEST-LOAD");
            vehicle.setVehicleType("TRUCK");
            vehicle.setStatus("ACTIVE");
            vehicle.setCreatedAt(LocalDateTime.now());
            entityManager.persist(vehicle);

            Load first = Load.builder().loadNumber("LOAD-TEST-1").build();
            Load second = Load.builder().loadNumber("LOAD-TEST-2").build();
            first.setCreatedAt(LocalDateTime.now());
            second.setCreatedAt(LocalDateTime.now());
            entityManager.persist(first);
            entityManager.persist(second);
            Trip trip = new Trip();
            trip.setTripNumber("TRIP-TEST-1");
            trip.setVehicle(vehicle);
            trip.setOriginLocation("Origin");
            trip.setDestinationLocation("Destination");
            trip.setStatus("PLANNED");
            trip.setCreatedAt(LocalDateTime.now());
            first.addTrip(trip);
            entityManager.persist(trip);
            entityManager.flush();
            Long tripId = trip.getId();
            entityManager.clear();

            Trip saved = entityManager.find(Trip.class, tripId);
            assertEquals("LOAD-TEST-1", saved.getLoadId());
            saved.setLoad(entityManager.find(Load.class, second.getId()));
            entityManager.flush();
            entityManager.clear();
            assertEquals("LOAD-TEST-2", entityManager.find(Trip.class, tripId).getLoadId());
            status.setRollbackOnly();
        });
    }

    @Test
    void plannedEventsRunAfterCommitButNotAfterRollback() {
        transactions.executeWithoutResult(status -> {
            publisher.publishEvent(new TripPlannedEvent(900001L));
            verify(listener, never()).onTripPlanned(argThat(event -> event.getTripId().equals(900001L)));
        });
        verify(listener, timeout(5000)).onTripPlanned(argThat(event -> event.getTripId().equals(900001L)));

        transactions.executeWithoutResult(status -> {
            publisher.publishEvent(new TripPlannedEvent(900002L));
            status.setRollbackOnly();
        });
        verify(listener, after(500).never()).onTripPlanned(argThat(event -> event.getTripId().equals(900002L)));
    }
}
