package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.MonthEndReportData;
import com.pgsa.trailers.dto.MonthEndReportFilter;
import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.entity.ops.FuelSlip;
import com.pgsa.trailers.entity.ops.Trip;
import com.pgsa.trailers.entity.inventory.InventoryItem;
import com.pgsa.trailers.entity.security.AppUser;
import com.pgsa.trailers.repository.AppUserRepository;
import com.pgsa.trailers.repository.DriverRepository;
import com.pgsa.trailers.repository.FuelSlipRepository;
import com.pgsa.trailers.repository.InventoryItemRepository;
import com.pgsa.trailers.repository.InventoryLocationRepository;
import com.pgsa.trailers.repository.InventoryQuantityHistoryRepository;
import com.pgsa.trailers.repository.StockMovementRepository;
import com.pgsa.trailers.repository.TimesheetEntryRepository;
import com.pgsa.trailers.repository.TripRepository;
import com.pgsa.trailers.repository.VehicleRepository;
import com.pgsa.trailers.repository.finance.ExpenseRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MonthEndReportServiceTest {

    @Mock private InventoryItemRepository inventoryItemRepository;
    @Mock private InventoryLocationRepository inventoryLocationRepository;
    @Mock private InventoryQuantityHistoryRepository inventoryQuantityHistoryRepository;
    @Mock private StockMovementRepository stockMovementRepository;
    @Mock private ExpenseRepository expenseRepository;
    @Mock private FuelSlipRepository fuelSlipRepository;
    @Mock private TripRepository tripRepository;
    @Mock private TimesheetEntryRepository timesheetEntryRepository;
    @Mock private DriverRepository driverRepository;
    @Mock private VehicleRepository vehicleRepository;
    @Mock private AppUserRepository appUserRepository;
    @Mock private ReportBrandingService reportBrandingService;
    @InjectMocks private MonthEndReportService reportService;

    @Test
    void dispatcherReportExcludesFinancialValuesAndExpenseSection() {
        FuelSlip fuelSlip = new FuelSlip();
        fuelSlip.setSlipNumber("FUEL-1");
        fuelSlip.setTransactionDate(LocalDateTime.of(2026, 10, 4, 10, 0));
        fuelSlip.setQuantity(new BigDecimal("100"));
        fuelSlip.setTotalAmount(new BigDecimal("2500"));
        fuelSlip.setUnitPrice(new BigDecimal("25"));
        fuelSlip.setFinalized(true);

        Trip trip = new Trip();
        trip.setTripNumber("TRIP-1");
        trip.setRevenueAmount(new BigDecimal("10000"));
        trip.setCostAmount(new BigDecimal("8000"));

        when(fuelSlipRepository.findByTransactionDateBetween(any(), any())).thenReturn(List.of(fuelSlip));
        when(tripRepository.findTripsOverlappingDateRange(any(), any())).thenReturn(List.of(trip));
        when(timesheetEntryRepository.findByEntryDateBetween(any(), any())).thenReturn(List.of());
        when(reportBrandingService.getLogoDataUri()).thenReturn("data:image/png;base64,test");

        MonthEndReportFilter filter = new MonthEndReportFilter();
        filter.setStartDate(LocalDate.of(2026, 10, 1));
        filter.setEndDate(LocalDate.of(2026, 10, 31));
        filter.setSection("all");

        MonthEndReportData report = reportService.buildReport(filter, authentication("DISPATCHER"));

        assertThat(report.sections()).extracting(MonthEndReportData.Section::id)
                .containsExactly("driver-hours", "fuel", "trips");
        MonthEndReportData.Section fuel = section(report, "fuel");
        assertThat(fuel.metrics()).doesNotContainKeys("Total fuel cost (R)", "Average cost per litre (R)");
        assertThat(fuel.sheets().get(0).columns())
                .extracting(MonthEndReportData.Column::key)
                .doesNotContain("unitPrice", "totalAmount");
        assertThat(fuel.sheets().get(0).rows().get(0))
                .doesNotContainKeys("unitPrice", "totalAmount");

        MonthEndReportData.Section trips = section(report, "trips");
        assertThat(trips.metrics()).doesNotContainKeys("Revenue (R)", "Cost (R)", "Margin (R)");
        assertThat(trips.sheets().get(0).columns())
                .extracting(MonthEndReportData.Column::key)
                .doesNotContain("revenue", "cost");
        assertThat(trips.sheets().get(0).rows().get(0))
                .doesNotContainKeys("revenue", "cost");
    }

    @Test
    void driverCannotRequestAnotherDriversReport() {
        AppUser user = new AppUser();
        user.setId(7L);
        Driver driver = new Driver();
        driver.setId(42L);
        when(appUserRepository.findByEmailIgnoreCase("driver@example.com")).thenReturn(Optional.of(user));
        when(driverRepository.findByAppUserId(7L)).thenReturn(Optional.of(driver));

        MonthEndReportFilter filter = new MonthEndReportFilter();
        filter.setStartDate(LocalDate.of(2026, 10, 1));
        filter.setEndDate(LocalDate.of(2026, 10, 31));
        filter.setSection("trips");
        filter.setDriverId(99L);

        assertThrows(AccessDeniedException.class,
                () -> reportService.buildReport(filter, authentication("DRIVER")));
    }

    @Test
    void inventoryStockStatusFilterIsAppliedToTheRegister() {
        InventoryItem item = new InventoryItem();
        item.setId(5L);
        item.setSku("PART-5");
        item.setName("Brake pad");
        item.setCategory("Spare Parts");
        item.setQuantity(3);
        item.setUnitCost(new BigDecimal("15.00"));
        item.setReorderLevel(new BigDecimal("5"));
        item.setCreatedAt(LocalDateTime.of(2026, 9, 1, 0, 0));

        when(inventoryItemRepository.findAll()).thenReturn(List.of(item));
        when(inventoryQuantityHistoryRepository.findLatestSnapshotPerItem(any())).thenReturn(List.of());
        when(inventoryLocationRepository.findAll()).thenReturn(List.of());
        when(stockMovementRepository.findByDateRange(any(), any())).thenReturn(List.of());
        when(reportBrandingService.getLogoDataUri()).thenReturn("data:image/png;base64,test");

        MonthEndReportFilter filter = new MonthEndReportFilter();
        filter.setStartDate(LocalDate.of(2026, 10, 1));
        filter.setEndDate(LocalDate.of(2026, 10, 31));
        filter.setSection("inventory");
        filter.setStatus("LOW_STOCK");

        MonthEndReportData report = reportService.buildReport(filter, authentication("SUPER_ADMIN"));

        assertThat(report.sections().get(0).sheets().get(0).rows()).hasSize(1);
        assertThat(report.sections().get(0).sheets().get(0).rows().get(0).get("stockStatus"))
                .isEqualTo("Low Stock");
    }

    private UsernamePasswordAuthenticationToken authentication(String role) {
        return new UsernamePasswordAuthenticationToken(
                "driver@example.com",
                "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    private MonthEndReportData.Section section(MonthEndReportData report, String id) {
        return report.sections().stream()
                .filter(section -> section.id().equals(id))
                .findFirst()
                .orElseThrow();
    }
}
