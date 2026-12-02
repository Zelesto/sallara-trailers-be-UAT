package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.VehicleDTO;
import com.pgsa.trailers.entity.assets.Vehicle;
import com.pgsa.trailers.entity.assets.VehicleMapper;
import com.pgsa.trailers.repository.CertificateRepository;
import com.pgsa.trailers.repository.DriverRepository;
import com.pgsa.trailers.repository.MaintenanceRepository;
import com.pgsa.trailers.repository.VehicleRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VehicleServiceTest {

    @Mock
    private VehicleRepository vehicleRepository;
    @Mock
    private DriverRepository driverRepository;
    @Mock
    private VehicleMapper vehicleMapper;
    @Mock
    private CertificateRepository certificateRepository;
    @Mock
    private MaintenanceRepository maintenanceRepository;
    @InjectMocks
    private VehicleService vehicleService;

    @Test
    void updateVehicleRejectsRegistrationAlreadyUsedByAnotherVehicle() {
        Vehicle current = new Vehicle();
        current.setId(1L);
        current.setRegistrationNumber("OLD-1");
        Vehicle duplicate = new Vehicle();
        duplicate.setId(2L);

        when(vehicleRepository.findById(1L)).thenReturn(Optional.of(current));
        when(vehicleRepository.findByRegistrationNumberIgnoreCase("TAKEN-1"))
                .thenReturn(Optional.of(duplicate));

        VehicleDTO request = new VehicleDTO();
        request.setRegistrationNumber("TAKEN-1");

        assertThrows(IllegalArgumentException.class, () -> vehicleService.updateVehicle(1L, request));
        verify(vehicleRepository, never()).save(any(Vehicle.class));
    }

    @Test
    void resetFuelToFullRejectsVehiclesWithoutConfiguredCapacity() {
        Vehicle vehicle = new Vehicle();
        when(vehicleRepository.findById(1L)).thenReturn(Optional.of(vehicle));

        assertThrows(IllegalStateException.class, () -> vehicleService.resetFuelToFull(1L, null));
        verify(vehicleRepository, never()).save(any(Vehicle.class));
    }
}
