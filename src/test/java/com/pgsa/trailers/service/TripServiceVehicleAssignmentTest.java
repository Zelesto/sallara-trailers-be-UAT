package com.pgsa.trailers.service;

import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.entity.assets.Vehicle;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TripServiceVehicleAssignmentTest {

    @Test
    void updatesDriverAssignmentWhenTripUsesAnotherVehicle() {
        Driver driver = new Driver();
        driver.setAssignedVehicleId(10L);
        Vehicle vehicle = new Vehicle();
        vehicle.setId(20L);

        TripService.synchronizeDriverVehicleAssignment(driver, vehicle);

        assertEquals(20L, driver.getAssignedVehicleId());
    }

    @Test
    void leavesMatchingDriverAssignmentUnchanged() {
        Driver driver = new Driver();
        driver.setAssignedVehicleId(20L);
        Vehicle vehicle = new Vehicle();
        vehicle.setId(20L);

        TripService.synchronizeDriverVehicleAssignment(driver, vehicle);

        assertEquals(20L, driver.getAssignedVehicleId());
    }
}
