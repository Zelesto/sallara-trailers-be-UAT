package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.DriverDTO;
import com.pgsa.trailers.dto.DriverRequest;
import com.pgsa.trailers.dto.UserRequest;
import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.entity.security.AppUser;
import com.pgsa.trailers.entity.security.Role;
import com.pgsa.trailers.repository.DriverRepository;
import com.pgsa.trailers.repository.AppUserRepository;
import com.pgsa.trailers.repository.RoleRepository;
import com.pgsa.trailers.service.security.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

import java.util.Locale;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class DriverService {

    // ============================================================
    // CONSTANTS FOR STATUS VALUES (from enum_master table)
    // ============================================================
    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_INACTIVE = "INACTIVE";
    public static final String STATUS_AVAILABLE = "AVAILABLE";
    public static final String STATUS_ON_LEAVE = "ON_LEAVE";
    public static final String STATUS_SUSPENDED = "SUSPENDED";
    public static final String STATUS_ASSIGNED = "ASSIGNED";
    public static final String STATUS_ON_TRIP = "ON_TRIP";

    private final DriverRepository driverRepository;
    private final AppUserRepository appUserRepository;
    private final RoleRepository roleRepository;
    private final UserService userService;

    // ====== CREATE ======
    
    @Transactional
    public DriverDTO createDriver(DriverRequest request) {
        log.info("Creating driver record");
        
        // Validate required fields
        validateDriverRequest(request);
        
        // Check for duplicate license number
        String licenseNumber = request.getLicenseNumber().trim();
        if (driverRepository.findByLicenseNumberIgnoreCase(licenseNumber).isPresent()) {
            throw new RuntimeException("Driver with license number " + request.getLicenseNumber() + " already exists");
        }
        String nationalIdNumber = normalizeNationalId(request.getNationalIdNumber());
        ensureNationalIdAvailable(nationalIdNumber, null);
        
        // Get or create AppUser
        AppUser appUser;
        if (request.getAppUserId() != null) {
            appUser = appUserRepository.findById(request.getAppUserId())
                    .orElseThrow(() -> new RuntimeException("AppUser not found with ID: " + request.getAppUserId()));
            ensureDriverRole(appUser);
            ensureAppUserNotAlreadyLinked(appUser.getId(), null);
            if (!appUser.getEmail().equalsIgnoreCase(normalizeEmail(request.getEmail()))) {
                throw new IllegalArgumentException("The selected app account email must match the driver's email");
            }
        } else {
            // Create new AppUser if not provided
            appUser = createAppUser(request);
        }
        
        Driver driver = new Driver();
        mapRequestToEntity(request, driver);
        driver.setLicenseNumber(licenseNumber);
        driver.setNationalIdNumber(nationalIdNumber);
        driver.setEmail(normalizeEmail(request.getEmail()));
        driver.setAppUser(appUser);
        appUser.setFirstName(driver.getFirstName());
        appUser.setLastName(driver.getLastName());
        appUserRepository.save(appUser);
        
        // Set defaults
        if (driver.getStatus() == null) {
            driver.setStatus(STATUS_ACTIVE);
        }
        synchronizeAccountAccess(driver);
        
        Driver saved = driverRepository.save(driver);
        log.info("Successfully created driver with ID: {}", saved.getId());
        return convertToDTO(saved);
    }

    // ====== READ ======
    
    public List<DriverDTO> getAllDrivers() {
        log.debug("Fetching all drivers");
        return driverRepository.findAll().stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());
    }

    public DriverDTO getDriverById(Long id) {
        log.debug("Fetching driver by ID: {}", id);
        Driver driver = driverRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Driver not found with ID: " + id));
        return convertToDTO(driver);
    }

    public List<DriverDTO> getDriversByStatus(String status) {
        return driverRepository.findByStatus(status).stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());
    }

    // ====== UPDATE ======
    
    @Transactional
    public DriverDTO updateDriver(Long id, DriverRequest request) {
        log.info("Updating driver ID: {}", id);
        
        Driver driver = driverRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Driver not found with ID: " + id));
        
        log.info("Updating driver record ID: {}", driver.getId());
        String previousStatus = driver.getStatus();
        
        // Update basic fields
        if (request.getFirstName() != null) {
            driver.setFirstName(request.getFirstName().trim());
        }
        if (request.getLastName() != null) {
            driver.setLastName(request.getLastName().trim());
        }
        if (request.getEmail() != null) {
            driver.setEmail(normalizeEmail(request.getEmail()));
        }
        if (request.getPhoneNumber() != null) {
            driver.setPhoneNumber(request.getPhoneNumber().trim());
        }
        if (request.getNationalIdNumber() != null && !request.getNationalIdNumber().isBlank()) {
            String nationalIdNumber = normalizeNationalId(request.getNationalIdNumber());
            ensureNationalIdAvailable(nationalIdNumber, driver.getId());
            driver.setNationalIdNumber(nationalIdNumber);
        }
        if (request.getLicenseNumber() != null) {
            String licenseNumber = request.getLicenseNumber().trim();
            if (!driver.getLicenseNumber().equalsIgnoreCase(licenseNumber)) {
                if (driverRepository.findByLicenseNumberIgnoreCase(licenseNumber)
                        .filter(existing -> !existing.getId().equals(driver.getId())).isPresent()) {
                    throw new RuntimeException("License number " + request.getLicenseNumber() + " already exists");
                }
                driver.setLicenseNumber(licenseNumber);
            }
        }
        if (request.getLicenseType() != null) {
            driver.setLicenseType(request.getLicenseType().trim());
        }
        if (request.getLicenseExpiry() != null) {
            driver.setLicenseExpiry(request.getLicenseExpiry());
        }
        if (request.getHireDate() != null) {
            driver.setHireDate(request.getHireDate());
        }
        if (request.getStatus() != null) {
            driver.setStatus(request.getStatus().toUpperCase());
        }
        if (request.getEmploymentType() != null) {
            driver.setEmploymentType(request.getEmploymentType().trim());
        }
        if (request.getShiftPattern() != null) {
            driver.setShiftPattern(request.getShiftPattern().trim());
        }
        if (request.getTrainingCompleted() != null) {
            driver.setTrainingCompleted(request.getTrainingCompleted());
        }
        if (request.getMedicalClearanceDate() != null) {
            driver.setMedicalClearanceDate(request.getMedicalClearanceDate());
        }
        if (request.getNextMedicalDue() != null) {
            driver.setNextMedicalDue(request.getNextMedicalDue());
        }
        if (request.getNotes() != null) {
            driver.setNotes(request.getNotes().trim());
        }
        mapAdditionalFields(request, driver);
        
        // Handle AppUser update
        if (request.getAppUserId() != null) {
            AppUser appUser = appUserRepository.findById(request.getAppUserId())
                    .orElseThrow(() -> new RuntimeException("AppUser not found with ID: " + request.getAppUserId()));
            if (driver.getAppUser() != null && !driver.getAppUser().getId().equals(appUser.getId())) {
                throw new IllegalArgumentException("A driver's linked app account cannot be changed");
            }
            ensureDriverRole(appUser);
            ensureAppUserNotAlreadyLinked(appUser.getId(), driver.getId());
            driver.setAppUser(appUser);
            log.info("Updated linked app account for driver {}", driver.getId());
        }
        if (request.getEmail() != null && driver.getAppUser() != null) {
            updateLinkedAccountEmail(driver.getAppUser(), driver.getEmail());
        }
        if (driver.getAppUser() != null) {
            driver.getAppUser().setFirstName(driver.getFirstName());
            driver.getAppUser().setLastName(driver.getLastName());
            appUserRepository.save(driver.getAppUser());
        }
        
        if (request.getStatus() != null && !request.getStatus().equalsIgnoreCase(previousStatus)) {
            synchronizeAccountAccess(driver);
        }
        driver.setUpdatedAt(LocalDateTime.now());
        
        Driver saved = driverRepository.save(driver);
        log.info("Successfully updated driver ID: {}", saved.getId());
        return convertToDTO(saved);
    }

    // ====== DELETE ======
    
    @Transactional
    public void deleteDriver(Long id) {
        log.info("Deleting driver ID: {}", id);
        Driver driver = driverRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Driver not found with ID: " + id));
        if (driver.getAppUser() != null) {
            driver.getAppUser().setEnabled(false);
            appUserRepository.save(driver.getAppUser());
        }
        driverRepository.delete(driver);
        log.info("✅ Successfully deleted driver ID: {}", id);
    }

    @Transactional
    public void softDeleteDriver(Long id) {
        log.info("Soft deleting driver ID: {}", id);
        Driver driver = driverRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Driver not found with ID: " + id));
        driver.setIsActive(false);
        driver.setStatus(STATUS_INACTIVE);
        synchronizeAccountAccess(driver);
        driver.setUpdatedAt(LocalDateTime.now());
        driverRepository.save(driver);
        log.info("✅ Successfully soft deleted driver ID: {}", id);
    }

    @Transactional
    public void restoreDriver(Long id) {
        log.info("Restoring driver ID: {}", id);
        Driver driver = driverRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Driver not found with ID: " + id));
        driver.setIsActive(true);
        driver.setStatus(STATUS_ACTIVE);
        synchronizeAccountAccess(driver);
        driver.setUpdatedAt(LocalDateTime.now());
        driverRepository.save(driver);
        log.info("✅ Successfully restored driver ID: {}", id);
    }

    // ====== BUSINESS OPERATIONS ======
    
    @Transactional
    public void assignVehicle(Long driverId, Long vehicleId) {
        log.info("Assigning vehicle {} to driver {}", vehicleId, driverId);
        Driver driver = driverRepository.findById(driverId)
                .orElseThrow(() -> new RuntimeException("Driver not found with ID: " + driverId));
        driver.setAssignedVehicleId(vehicleId);
        driver.setUpdatedAt(LocalDateTime.now());
        driverRepository.save(driver);
        log.info("✅ Vehicle {} assigned to driver {}", vehicleId, driverId);
    }

    @Transactional
    public void unassignVehicle(Long driverId) {
        log.info("Unassigning vehicle from driver {}", driverId);
        Driver driver = driverRepository.findById(driverId)
                .orElseThrow(() -> new RuntimeException("Driver not found with ID: " + driverId));
        driver.setAssignedVehicleId(null);
        driver.setUpdatedAt(LocalDateTime.now());
        driverRepository.save(driver);
        log.info("✅ Vehicle unassigned from driver {}", driverId);
    }

    @Transactional
    public void updateStatus(Long driverId, String status) {
        log.info("Updating driver {} status to {}", driverId, status);
        Driver driver = driverRepository.findById(driverId)
                .orElseThrow(() -> new RuntimeException("Driver not found"));
        
        String statusUpper = status.toUpperCase();
        driver.setStatus(statusUpper);
        synchronizeAccountAccess(driver);
        driver.setUpdatedAt(LocalDateTime.now());
        driverRepository.save(driver);
        log.info("✅ Driver {} status updated to {}", driverId, statusUpper);
    }

    // ====== HELPER METHODS ======
    
    private void validateDriverRequest(DriverRequest request) {
        if (request.getFirstName() == null || request.getFirstName().trim().isEmpty()) {
            throw new RuntimeException("First name is required");
        }
        if (request.getLastName() == null || request.getLastName().trim().isEmpty()) {
            throw new RuntimeException("Last name is required");
        }
        if (request.getLicenseNumber() == null || request.getLicenseNumber().trim().isEmpty()) {
            throw new RuntimeException("License number is required");
        }
        normalizeEmail(request.getEmail());
        if (request.getAppUserId() == null && (request.getPassword() == null || request.getPassword().isEmpty())) {
            throw new RuntimeException("Either appUserId or password is required");
        }
    }

    private void mapRequestToEntity(DriverRequest request, Driver driver) {
        if (request.getFirstName() != null) {
            driver.setFirstName(request.getFirstName().trim());
        }
        if (request.getLastName() != null) {
            driver.setLastName(request.getLastName().trim());
        }
        if (request.getLicenseNumber() != null) {
            driver.setLicenseNumber(request.getLicenseNumber().trim());
        }
        if (request.getLicenseType() != null) {
            driver.setLicenseType(request.getLicenseType().trim());
        }
        if (request.getLicenseExpiry() != null) {
            driver.setLicenseExpiry(request.getLicenseExpiry());
        }
        if (request.getHireDate() != null) {
            driver.setHireDate(request.getHireDate());
        }
        if (request.getPhoneNumber() != null) {
            driver.setPhoneNumber(request.getPhoneNumber().trim());
        }
        if (request.getNationalIdNumber() != null && !request.getNationalIdNumber().isBlank()) {
            driver.setNationalIdNumber(normalizeNationalId(request.getNationalIdNumber()));
        }
        if (request.getEmail() != null) {
            driver.setEmail(request.getEmail().trim());
        }
        if (request.getStatus() != null) {
            driver.setStatus(request.getStatus().toUpperCase());
        }
        if (request.getEmploymentType() != null) {
            driver.setEmploymentType(request.getEmploymentType().trim());
        }
        if (request.getShiftPattern() != null) {
            driver.setShiftPattern(request.getShiftPattern().trim());
        }
        if (request.getTrainingCompleted() != null) {
            driver.setTrainingCompleted(request.getTrainingCompleted());
        }
        if (request.getMedicalClearanceDate() != null) {
            driver.setMedicalClearanceDate(request.getMedicalClearanceDate());
        }
        if (request.getNextMedicalDue() != null) {
            driver.setNextMedicalDue(request.getNextMedicalDue());
        }
        if (request.getNotes() != null) {
            driver.setNotes(request.getNotes().trim());
        }
        mapAdditionalFields(request, driver);
    }

    private void mapAdditionalFields(DriverRequest request, Driver driver) {
        if (request.getCurrentStatus() != null) {
            driver.setCurrentStatus(request.getCurrentStatus().trim());
        }
        if (request.getLastClockIn() != null) {
            driver.setLastClockIn(request.getLastClockIn());
        }
        if (request.getLastClockOut() != null) {
            driver.setLastClockOut(request.getLastClockOut());
        }
        if (request.getLastTripDate() != null) {
            driver.setLastTripDate(request.getLastTripDate());
        }
        if (request.getDateOfBirth() != null) {
            driver.setDateOfBirth(request.getDateOfBirth());
        }
        if (request.getGender() != null) {
            driver.setGender(request.getGender().trim());
        }
        if (request.getCountry() != null) {
            driver.setCountry(request.getCountry().trim());
        }
        if (request.getAddress() != null) {
            driver.setAddress(request.getAddress().trim());
        }
        if (request.getEmergencyContactName() != null) {
            driver.setEmergencyContactName(request.getEmergencyContactName().trim());
        }
        if (request.getEmergencyContactPhone() != null) {
            driver.setEmergencyContactPhone(request.getEmergencyContactPhone().trim());
        }
        if (request.getBankName() != null) {
            driver.setBankName(request.getBankName().trim());
        }
        if (request.getBankAccountNumber() != null) {
            driver.setBankAccountNumber(request.getBankAccountNumber().trim());
        }
        if (request.getBankBranchCode() != null) {
            driver.setBankBranchCode(request.getBankBranchCode().trim());
        }
        if (request.getTaxNumber() != null) {
            driver.setTaxNumber(request.getTaxNumber().trim());
        }
        if (request.getLastMedicalExamDate() != null) {
            driver.setLastMedicalExamDate(request.getLastMedicalExamDate());
        }
        if (request.getNextMedicalExamDate() != null) {
            driver.setNextMedicalExamDate(request.getNextMedicalExamDate());
        }
        if (request.getDriverLicenseClass() != null) {
            driver.setDriverLicenseClass(request.getDriverLicenseClass().trim());
        }
        if (request.getLicenseIssueDate() != null) {
            driver.setLicenseIssueDate(request.getLicenseIssueDate());
        }
        if (request.getLicenseRestrictions() != null) {
            driver.setLicenseRestrictions(request.getLicenseRestrictions().trim());
        }
        if (request.getEndorsements() != null) {
            driver.setEndorsements(request.getEndorsements().trim());
        }
        if (request.getDriverPhotoUrl() != null) {
            driver.setDriverPhotoUrl(request.getDriverPhotoUrl().trim());
        }
        if (request.getEmployeeId() != null) {
            driver.setEmployeeId(request.getEmployeeId().trim());
        }
        if (request.getDepartment() != null) {
            driver.setDepartment(request.getDepartment().trim());
        }
        if (request.getSupervisorId() != null) {
            driver.setSupervisorId(request.getSupervisorId());
        }
    }

    private AppUser createAppUser(DriverRequest request) {
        String email = normalizeEmail(request.getEmail());
        UserRequest userRequest = new UserRequest();
        userRequest.setUsername(email);
        userRequest.setFirstName(request.getFirstName());
        userRequest.setLastName(request.getLastName());
        userRequest.setEmail(email);
        userRequest.setPassword(request.getPassword());
        userRequest.setEnabled(isAccountAccessAllowed(request));

        Role driverRole = roleRepository.findByName("DRIVER")
                .orElseThrow(() -> new IllegalStateException("DRIVER role is not configured"));
        userRequest.setRoleIds(Set.of(driverRole.getId()));
        
        return userService.createUserEntity(userRequest);
    }

    private void ensureDriverRole(AppUser appUser) {
        if (appUser.getRoles() == null || appUser.getRoles().stream()
                .noneMatch(role -> "DRIVER".equalsIgnoreCase(role.getName()))) {
            throw new IllegalArgumentException("The selected app account does not have the DRIVER role");
        }
    }

    private void ensureAppUserNotAlreadyLinked(Long appUserId, Long currentDriverId) {
        driverRepository.findByAppUserId(appUserId).ifPresent(existingDriver -> {
            if (currentDriverId == null || !existingDriver.getId().equals(currentDriverId)) {
                throw new IllegalArgumentException("The app account is already linked to another driver");
            }
        });
    }

    private void updateLinkedAccountEmail(AppUser appUser, String email) {
        appUserRepository.findByEmailIgnoreCase(email).ifPresent(existing -> {
            if (!existing.getId().equals(appUser.getId())) {
                throw new IllegalArgumentException("An app account already exists for this email address");
            }
        });

        String currentEmail = appUser.getEmail();
        if (appUser.getUsername() != null && currentEmail != null
                && appUser.getUsername().equalsIgnoreCase(currentEmail)) {
            appUserRepository.findByUsernameIgnoreCase(email).ifPresent(existing -> {
                if (!existing.getId().equals(appUser.getId())) {
                    throw new IllegalArgumentException("An app account already uses this username");
                }
            });
            appUser.setUsername(email);
        }
        appUser.setEmail(email);
        appUserRepository.save(appUser);
    }

    private void synchronizeAccountAccess(Driver driver) {
        AppUser appUser = driver.getAppUser();
        if (appUser == null) {
            return;
        }
        appUser.setEnabled(Boolean.TRUE.equals(driver.getIsActive())
                && !STATUS_INACTIVE.equalsIgnoreCase(driver.getStatus())
                && !STATUS_SUSPENDED.equalsIgnoreCase(driver.getStatus()));
        appUserRepository.save(appUser);
    }

    private boolean isAccountAccessAllowed(DriverRequest request) {
        return !STATUS_INACTIVE.equalsIgnoreCase(request.getStatus())
                && !STATUS_SUSPENDED.equalsIgnoreCase(request.getStatus());
    }

    private String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email is required for driver app access");
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        if (!normalized.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new IllegalArgumentException("A valid email address is required for driver app access");
        }
        return normalized;
    }

    private String normalizeNationalId(String nationalIdNumber) {
        if (nationalIdNumber == null || nationalIdNumber.isBlank()) {
            return null;
        }
        String normalized = nationalIdNumber.trim().replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        if (normalized.length() > 50) {
            throw new IllegalArgumentException("National ID number must not exceed 50 characters");
        }
        return normalized.isEmpty() ? null : normalized;
    }

    private void ensureNationalIdAvailable(String nationalIdNumber, Long currentDriverId) {
        if (nationalIdNumber == null) {
            return;
        }
        driverRepository.findByNationalIdNumberIgnoreCase(nationalIdNumber).ifPresent(existing -> {
            if (currentDriverId == null || !existing.getId().equals(currentDriverId)) {
                throw new IllegalArgumentException("National ID number is already assigned to another driver");
            }
        });
    }

    private DriverDTO convertToDTO(Driver driver) {
        DriverDTO dto = new DriverDTO();
        dto.setId(driver.getId());
        dto.setFirstName(driver.getFirstName());
        dto.setLastName(driver.getLastName());
        dto.setLicenseNumber(driver.getLicenseNumber());
        dto.setLicenseType(driver.getLicenseType());
        dto.setLicenseExpiry(driver.getLicenseExpiry());
        dto.setHireDate(driver.getHireDate());
        dto.setPhoneNumber(driver.getPhoneNumber());
        dto.setEmail(driver.getEmail());
        dto.setStatus(driver.getStatus());
        dto.setTerminationDate(driver.getTerminationDate());
        dto.setTerminationReason(driver.getTerminationReason());
        dto.setEmploymentType(driver.getEmploymentType());
        dto.setShiftPattern(driver.getShiftPattern());
        dto.setAssignedVehicleId(driver.getAssignedVehicleId());
        dto.setTrainingCompleted(driver.getTrainingCompleted());
        dto.setMedicalClearanceDate(driver.getMedicalClearanceDate());
        dto.setNextMedicalDue(driver.getNextMedicalDue());
        dto.setIncidentsLogged(driver.getIncidentsLogged());
        dto.setTotalTrips(driver.getTotalTrips());
        dto.setTotalKmTravelled(driver.getTotalKmTravelled());
        dto.setTotalHoursActive(driver.getTotalHoursActive());
        dto.setPerformanceScore(driver.getPerformanceScore());
        dto.setNotes(driver.getNotes());
        dto.setIsActive(driver.isActive());
        dto.setVersion(driver.getVersion());
        dto.setAppUserId(driver.getAppUser() != null ? driver.getAppUser().getId() : null);
        dto.setCurrentStatus(driver.getCurrentStatus());
        dto.setLastClockIn(driver.getLastClockIn());
        dto.setLastClockOut(driver.getLastClockOut());
        dto.setLastTripDate(driver.getLastTripDate());
        dto.setDateOfBirth(driver.getDateOfBirth());
        dto.setGender(driver.getGender());
        dto.setCountry(driver.getCountry());
        dto.setAddress(driver.getAddress());
        dto.setEmergencyContactName(driver.getEmergencyContactName());
        dto.setEmergencyContactPhone(driver.getEmergencyContactPhone());
        dto.setBankName(driver.getBankName());
        dto.setBankAccountNumber(driver.getBankAccountNumber());
        dto.setBankBranchCode(driver.getBankBranchCode());
        dto.setTaxNumber(driver.getTaxNumber());
        dto.setLastMedicalExamDate(driver.getLastMedicalExamDate());
        dto.setNextMedicalExamDate(driver.getNextMedicalExamDate());
        dto.setDriverLicenseClass(driver.getDriverLicenseClass());
        dto.setLicenseIssueDate(driver.getLicenseIssueDate());
        dto.setLicenseRestrictions(driver.getLicenseRestrictions());
        dto.setEndorsements(driver.getEndorsements());
        dto.setDriverPhotoUrl(driver.getDriverPhotoUrl());
        dto.setEmployeeId(driver.getEmployeeId());
        dto.setDepartment(driver.getDepartment());
        dto.setSupervisorId(driver.getSupervisorId());
        return dto;
    }
}
