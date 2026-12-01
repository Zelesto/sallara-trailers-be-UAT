package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.MonthEndReportData;
import com.pgsa.trailers.dto.MonthEndReportFilter;
import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.entity.assets.Vehicle;
import com.pgsa.trailers.entity.attendance.TimesheetEntry;
import com.pgsa.trailers.entity.finance.Expense;
import com.pgsa.trailers.entity.inventory.InventoryItem;
import com.pgsa.trailers.entity.inventory.InventoryLocation;
import com.pgsa.trailers.entity.inventory.InventoryQuantityHistory;
import com.pgsa.trailers.entity.inventory.StockMovement;
import com.pgsa.trailers.entity.ops.FuelSlip;
import com.pgsa.trailers.entity.ops.Trip;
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
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CreationHelper;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class MonthEndReportService {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final Set<String> ALL_SECTIONS = Set.of("inventory", "expenses", "fuel", "trips", "driver-hours");
    private static final Set<String> FINANCE_SECTIONS = Set.of("expenses", "fuel", "trips");
    private static final Set<String> DISPATCH_SECTIONS = Set.of("fuel", "trips", "driver-hours");
    private static final Set<String> DRIVER_SECTIONS = Set.of("trips", "driver-hours");

    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryLocationRepository inventoryLocationRepository;
    private final InventoryQuantityHistoryRepository inventoryQuantityHistoryRepository;
    private final StockMovementRepository stockMovementRepository;
    private final ExpenseRepository expenseRepository;
    private final FuelSlipRepository fuelSlipRepository;
    private final TripRepository tripRepository;
    private final TimesheetEntryRepository timesheetEntryRepository;
    private final DriverRepository driverRepository;
    private final VehicleRepository vehicleRepository;
    private final AppUserRepository appUserRepository;
    private final ReportBrandingService reportBrandingService;

    @Transactional(readOnly = true)
    public MonthEndReportData buildReport(MonthEndReportFilter filter, Authentication authentication) {
        validatePeriod(filter);
        Set<String> roles = getRoles(authentication);
        Set<String> permittedSections = permittedSections(roles);
        if (permittedSections.isEmpty()) {
            throw new AccessDeniedException("Your role is not permitted to access month-end reports");
        }

        String requestedSection = normalizeSection(filter.getSection());
        List<String> sectionIds;
        if ("all".equals(requestedSection)) {
            sectionIds = ALL_SECTIONS.stream()
                    .filter(permittedSections::contains)
                    .sorted()
                    .toList();
        } else {
            if (!ALL_SECTIONS.contains(requestedSection)) {
                throw new IllegalArgumentException("Unknown report section: " + filter.getSection());
            }
            if (!permittedSections.contains(requestedSection)) {
                throw new AccessDeniedException("Your role cannot access the " + requestedSection + " report");
            }
            sectionIds = List.of(requestedSection);
        }

        boolean driverOnly = roles.contains("DRIVER")
                && !roles.contains("SUPER_ADMIN")
                && !roles.contains("MANAGER")
                && !roles.contains("DISPATCHER")
                && !roles.contains("FINANCE");
        boolean selfScopedDriver = roles.contains("DRIVER")
                && !roles.contains("SUPER_ADMIN")
                && !roles.contains("MANAGER")
                && !roles.contains("DISPATCHER");
        Long selfDriverId = selfScopedDriver ? resolveDriverId(authentication) : null;
        Long effectiveDriverId = driverOnly ? selfDriverId : filter.getDriverId();
        if (driverOnly && filter.getDriverId() != null && !filter.getDriverId().equals(selfDriverId)) {
            throw new AccessDeniedException("Drivers can only request their own report data");
        }

        boolean includeFinancials = roles.contains("SUPER_ADMIN")
                || roles.contains("MANAGER")
                || roles.contains("FINANCE");
        List<String> warnings = new ArrayList<>();
        List<MonthEndReportData.Section> sections = new ArrayList<>();
        for (String sectionId : sectionIds) {
            switch (sectionId) {
                case "inventory" -> sections.add(buildInventorySection(filter, warnings));
                case "expenses" -> sections.add(buildExpenseSection(filter));
                case "fuel" -> sections.add(buildFuelSection(filter, effectiveDriverId, includeFinancials));
                case "trips" -> sections.add(buildTripSection(filter, effectiveDriverId, includeFinancials));
                case "driver-hours" -> sections.add(buildDriverHoursSection(
                        filter, selfScopedDriver ? selfDriverId : filter.getDriverId()));
                default -> throw new IllegalStateException("Unhandled report section: " + sectionId);
            }
        }

        return new MonthEndReportData(
                filter.getStartDate(),
                filter.getEndDate(),
                sections,
                warnings,
                reportBrandingService.getLogoDataUri()
        );
    }

    public String buildHtml(MonthEndReportData report) {
        StringBuilder html = new StringBuilder("""
                <!doctype html>
                <html><head><meta charset="utf-8"><title>Month-end report</title>
                <style>
                @page { size: A4 landscape; margin: 12mm; }
                * { box-sizing: border-box; }
                body { font: 12px Arial, sans-serif; color: #172033; margin: 0; }
                header { display:flex; align-items:center; gap:20px; border-bottom:3px solid #d88a00; padding: 0 0 12px; margin-bottom:18px; }
                header img { width:230px; max-height:72px; object-fit:contain; }
                h1 { font-size:22px; margin:0 0 5px; }
                h2 { font-size:17px; margin:25px 0 8px; page-break-after:avoid; }
                h3 { font-size:13px; margin:16px 0 6px; page-break-after:avoid; }
                .period, .muted { color:#596579; }
                .warning { background:#fff4d6; border-left:4px solid #d68a00; padding:8px 10px; margin:8px 0; }
                .metrics { display:flex; flex-wrap:wrap; gap:8px; margin:10px 0 14px; }
                .metric { border:1px solid #d7dce5; border-radius:5px; padding:8px 10px; min-width:130px; }
                .metric strong { display:block; font-size:15px; margin-top:3px; }
                table { border-collapse:collapse; width:100%; margin:6px 0 16px; }
                th, td { border:1px solid #ccd2dc; padding:5px 6px; vertical-align:top; }
                th { background:#e9edf4; text-align:left; }
                td.num { text-align:right; white-space:nowrap; }
                thead { display:table-header-group; }
                tr { page-break-inside:avoid; }
                .section { page-break-before:always; }
                @media screen { body { padding:24px; } }
                </style></head><body>
                """);
        html.append("<header><img src=\"").append(escapeHtml(report.logoDataUri()))
                .append("\" alt=\"Sallara Nationwide Logistics\"><div><h1>Month-end reports</h1><div class=\"period\">")
                .append(escapeHtml(DATE_FORMAT.format(report.startDate())))
                .append(" to ")
                .append(escapeHtml(DATE_FORMAT.format(report.endDate())))
                .append("</div></div></header>");

        for (String warning : report.warnings()) {
            html.append("<div class=\"warning\">").append(escapeHtml(warning)).append("</div>");
        }

        boolean firstSection = true;
        for (MonthEndReportData.Section section : report.sections()) {
            html.append(firstSection ? "<section>" : "<section class=\"section\">");
            firstSection = false;
            html.append("<h2>").append(escapeHtml(section.title())).append("</h2><div class=\"metrics\">");
            for (Map.Entry<String, Object> metric : section.metrics().entrySet()) {
                html.append("<div class=\"metric\"><span class=\"muted\">")
                        .append(escapeHtml(metric.getKey()))
                        .append("</span><strong>")
                        .append(escapeHtml(formatValue(metric.getValue())))
                        .append("</strong></div>");
            }
            html.append("</div>");
            for (MonthEndReportData.Sheet sheet : section.sheets()) {
                html.append("<h3>").append(escapeHtml(sheet.name())).append("</h3><table><thead><tr>");
                for (MonthEndReportData.Column column : sheet.columns()) {
                    html.append("<th>").append(escapeHtml(column.label())).append("</th>");
                }
                html.append("</tr></thead><tbody>");
                if (sheet.rows().isEmpty()) {
                    html.append("<tr><td colspan=\"").append(sheet.columns().size())
                            .append("\">No records match the selected filters.</td></tr>");
                } else {
                    for (Map<String, Object> row : sheet.rows()) {
                        html.append("<tr>");
                        for (MonthEndReportData.Column column : sheet.columns()) {
                            html.append("<td");
                            if (column.numeric()) html.append(" class=\"num\"");
                            html.append(">").append(escapeHtml(formatValue(row.get(column.key())))).append("</td>");
                        }
                        html.append("</tr>");
                    }
                }
                html.append("</tbody></table>");
            }
            html.append("</section>");
        }
        return html.append("</body></html>").toString();
    }

    public byte[] buildExcel(MonthEndReportData report) {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            CellStyle titleStyle = workbook.createCellStyle();
            Font titleFont = workbook.createFont();
            titleFont.setBold(true);
            titleFont.setFontHeightInPoints((short) 16);
            titleStyle.setFont(titleFont);

            CellStyle headerStyle = workbook.createCellStyle();
            Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerStyle.setFont(headerFont);
            headerStyle.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            headerStyle.setBorderBottom(BorderStyle.THIN);
            headerStyle.setAlignment(HorizontalAlignment.CENTER);

            Sheet summary = workbook.createSheet("Summary");
            writeTitle(summary, "Month-end Reports", report, titleStyle, workbook);
            Row summaryHeader = summary.createRow(3);
            summaryHeader.createCell(0).setCellValue("Report");
            summaryHeader.createCell(1).setCellValue("Metric");
            summaryHeader.createCell(2).setCellValue("Result");
            for (int i = 0; i < 3; i++) summaryHeader.getCell(i).setCellStyle(headerStyle);
            int summaryRow = 4;
            for (MonthEndReportData.Section section : report.sections()) {
                for (Map.Entry<String, Object> metric : section.metrics().entrySet()) {
                    Row row = summary.createRow(summaryRow++);
                    row.createCell(0).setCellValue(section.title());
                    row.createCell(1).setCellValue(metric.getKey());
                    writeCell(row.createCell(2), metric.getValue(), null);
                }
                for (MonthEndReportData.Sheet sectionSheet : section.sheets()) {
                    writeTable(workbook, safeSheetName(section.id() + " " + sectionSheet.name()),
                            sectionSheet, report, titleStyle, headerStyle);
                }
            }
            summary.createFreezePane(0, 4);
            summary.setAutoFilter(new CellRangeAddress(3, Math.max(summaryRow - 1, 3), 0, 2));
            summary.autoSizeColumn(0);
            summary.autoSizeColumn(1);
            summary.autoSizeColumn(2);
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to generate the month-end Excel workbook", e);
        }
    }

    private MonthEndReportData.Section buildInventorySection(
            MonthEndReportFilter filter,
            List<String> warnings
    ) {
        LocalDateTime asOf = filter.getEndDate().atTime(LocalTime.MAX);
        List<InventoryItem> catalog = inventoryItemRepository.findAll().stream()
                .filter(item -> item.getCreatedAt() == null
                        || !item.getCreatedAt().toLocalDate().isAfter(filter.getEndDate()))
                .filter(item -> filter.getLocationId() == null
                        || filter.getLocationId().equals(item.getLocationId()))
                .filter(item -> blank(filter.getCategory())
                        || equalsIgnoreCase(filter.getCategory(), item.getCategory()))
                .filter(item -> blank(filter.getSearch())
                        || contains(item.getName(), filter.getSearch())
                        || contains(item.getSku(), filter.getSearch()))
                .toList();

        Map<Long, InventoryQuantityHistory> snapshots = inventoryQuantityHistoryRepository
                .findLatestSnapshotPerItem(asOf).stream()
                .collect(Collectors.toMap(InventoryQuantityHistory::getItemId, item -> item, (a, b) -> a));
        List<InventoryItem> missingHistory = catalog.stream()
                .filter(item -> !snapshots.containsKey(item.getId()))
                .toList();
        Map<Long, Integer> estimatedQuantities = reconstructFromMovements(missingHistory, filter.getEndDate());
        Map<Long, String> locationNames = inventoryLocationRepository.findAll().stream()
                .collect(Collectors.toMap(InventoryLocation::getId, InventoryLocation::getName, (a, b) -> a));

        if (!missingHistory.isEmpty()) {
            warnings.add("Inventory history before the V6 audit baseline is incomplete. Quantities for "
                    + missingHistory.size()
                    + " item(s) are reconstructed from approved stock movements where possible and marked as estimates; "
                    + "direct legacy stock edits/issues may not be represented.");
        }

        List<Map<String, Object>> register = new ArrayList<>();
        List<Map<String, Object>> damaged = new ArrayList<>();
        List<Map<String, Object>> exceptions = new ArrayList<>();
        int totalUnits = 0;
        int availableUnits = 0;
        int damagedUnits = 0;
        int inStock = 0;
        int lowStock = 0;
        int outOfStock = 0;
        int belowReorder = 0;
        BigDecimal allValue = BigDecimal.ZERO;
        BigDecimal serviceableValue = BigDecimal.ZERO;

        for (InventoryItem item : catalog) {
            InventoryQuantityHistory snapshot = snapshots.get(item.getId());
            boolean audited = snapshot != null;
            Integer quantity = audited
                    ? snapshot.getNewQuantity()
                    : estimatedQuantities.get(item.getId());
            BigDecimal unitCost = audited ? snapshot.getNewUnitCost() : item.getUnitCost();
            BigDecimal reorderLevel = item.getReorderLevel() == null ? BigDecimal.ZERO : item.getReorderLevel();
            int reorder = reorderLevel.setScale(0, RoundingMode.CEILING).intValue();
            int qty = quantity == null ? 0 : quantity;
            BigDecimal lineValue = quantity == null || unitCost == null
                    ? BigDecimal.ZERO
                    : unitCost.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
            boolean isDamaged = item.getName() != null
                    && item.getName().stripLeading().toLowerCase(Locale.ROOT).startsWith("damaged ");
            String stockStatus = quantity == null ? "History Incomplete"
                    : qty <= 0 ? "Out of Stock"
                    : qty < reorder ? "Low Stock"
                    : "In Stock";
            String reorderStatus = quantity == null ? "History Incomplete"
                    : qty < reorder ? "Below reorder level" : "Above reorder level";
            if (!matchesInventoryStatus(filter.getStatus(), stockStatus, reorderStatus, isDamaged, audited)) {
                continue;
            }
            String applicability = applicability(item);

            Map<String, Object> row = row(
                    "itemCode", item.getSku(),
                    "itemDescription", item.getName(),
                    "itemId", item.getId(),
                    "category", item.getCategory(),
                    "quantity", quantity,
                    "unitCost", unitCost,
                    "stockType", Boolean.TRUE.equals(item.getIsConsumable()) ? "Consumable" : "Non-Consumable",
                    "applicability", applicability,
                    "reorderLevel", reorder,
                    "location", locationNames.getOrDefault(item.getLocationId(), "Unknown"),
                    "stockStatus", stockStatus,
                    "stockValue", quantity == null ? null : lineValue,
                    "stockVsReorder", reorderStatus,
                    "historyStatus", audited ? "Audited" : "Estimated");
            register.add(row);

            if (isDamaged) {
                damaged.add(row);
                if (quantity != null) damagedUnits += qty;
            }
            if (quantity != null) {
                totalUnits += qty;
                allValue = allValue.add(lineValue);
                if (isDamaged) damagedUnits += 0;
                else {
                    availableUnits += qty;
                    serviceableValue = serviceableValue.add(lineValue);
                }
                if (qty <= 0) outOfStock++;
                else if (qty < reorder) lowStock++;
                else inStock++;
                if (qty < reorder) belowReorder++;
                if (qty <= 0 || qty < reorder) exceptions.add(row);
            }
        }

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("Total unique inventory items", catalog.size());
        metrics.put("Total available units (excluding damaged stock)", availableUnits);
        metrics.put("Items marked In Stock", inStock);
        metrics.put("Items marked Low Stock", lowStock);
        metrics.put("Items marked Out of Stock", outOfStock);
        metrics.put("Items below recorded reorder level", belowReorder);
        metrics.put("Damaged equipment units recorded", damagedUnits);
        metrics.put("Estimated value of available stock (all records)", allValue);
        metrics.put("Estimated value of serviceable stock", serviceableValue);
        metrics.put("Historical quantities not reconstructed", missingHistory.size());

        List<MonthEndReportData.Column> registerColumns = List.of(
                col("Item Code", "itemCode"), col("Item Description", "itemDescription"),
                numberCol("Item ID", "itemId"), col("Category", "category"),
                numberCol("Available Qty", "quantity"), numberCol("Unit Cost (R)", "unitCost"),
                col("Stock Type", "stockType"), col("Applicability", "applicability"),
                numberCol("Reorder Level", "reorderLevel"), col("Location", "location"),
                col("Stock Status", "stockStatus"), numberCol("Stock Value (R)", "stockValue"),
                col("Stock vs Reorder", "stockVsReorder"), col("History", "historyStatus"));
        List<MonthEndReportData.Column> exceptionColumns = List.of(
                col("Item Code", "itemCode"), col("Item Description", "itemDescription"),
                col("Category", "category"), numberCol("Available Qty", "quantity"),
                numberCol("Reorder Level", "reorderLevel"), col("Stock Status", "stockStatus"),
                numberCol("Stock Value (R)", "stockValue"), col("History", "historyStatus"));

        return new MonthEndReportData.Section(
                "inventory",
                "Inventory Stock Register",
                metrics,
                List.of(
                        new MonthEndReportData.Sheet("Inventory Register", registerColumns, register),
                        new MonthEndReportData.Sheet("Damaged Stock", registerColumns, damaged),
                        new MonthEndReportData.Sheet("Reorder Exceptions", exceptionColumns, exceptions)
                )
        );
    }

    private boolean matchesInventoryStatus(
            String requestedStatus,
            String stockStatus,
            String reorderStatus,
            boolean damaged,
            boolean audited
    ) {
        if (blank(requestedStatus)) return true;
        return switch (requestedStatus.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_')) {
            case "IN_STOCK" -> "In Stock".equals(stockStatus);
            case "LOW_STOCK" -> "Low Stock".equals(stockStatus);
            case "OUT_OF_STOCK" -> "Out of Stock".equals(stockStatus);
            case "BELOW_REORDER", "BELOW_REORDER_LEVEL" -> "Below reorder level".equals(reorderStatus);
            case "DAMAGED" -> damaged;
            case "HISTORY_INCOMPLETE", "ESTIMATED" -> !audited;
            default -> throw new IllegalArgumentException("Unknown inventory status filter: " + requestedStatus);
        };
    }

    private Map<Long, Integer> reconstructFromMovements(List<InventoryItem> items, LocalDate endDate) {
        if (items.isEmpty()) return Map.of();
        LocalDateTime afterPeriod = endDate.atTime(LocalTime.MAX);
        List<StockMovement> laterMovements = stockMovementRepository.findByDateRange(afterPeriod, LocalDateTime.now());
        Map<Long, List<StockMovement>> byItem = laterMovements.stream()
                .filter(movement -> "APPROVED".equalsIgnoreCase(movement.getApprovalStatus()))
                .collect(Collectors.groupingBy(StockMovement::getItemId));
        Map<Long, Integer> quantities = new HashMap<>();
        for (InventoryItem item : items) {
            if (item.getQuantity() == null) {
                quantities.put(item.getId(), null);
                continue;
            }
            int quantity = item.getQuantity();
            boolean canReconstruct = true;
            List<StockMovement> itemMovements = byItem.getOrDefault(item.getId(), List.of()).stream()
                    .sorted(Comparator.comparing(StockMovement::getCreatedAt,
                            Comparator.nullsLast(Comparator.reverseOrder())))
                    .toList();
            for (StockMovement movement : itemMovements) {
                int moved = movement.getQuantity() == null ? 0 : movement.getQuantity();
                if ("IN".equalsIgnoreCase(movement.getMovementType())) {
                    quantity -= moved;
                } else if ("OUT".equalsIgnoreCase(movement.getMovementType())) {
                    quantity += moved;
                } else {
                    canReconstruct = false;
                    break;
                }
            }
            quantities.put(item.getId(), canReconstruct ? quantity : null);
        }
        return quantities;
    }

    private MonthEndReportData.Section buildExpenseSection(MonthEndReportFilter filter) {
        List<Expense> expenses = expenseRepository.findByExpenseDateBetween(
                filter.getStartDate(), filter.getEndDate()).stream()
                .filter(expense -> blank(filter.getCategory()) || equalsIgnoreCase(filter.getCategory(), expense.getCategory()))
                .filter(expense -> blank(filter.getStatus()) || equalsIgnoreCase(filter.getStatus(), expense.getStatus()))
                .filter(expense -> blank(filter.getApprovalStatus())
                        || equalsIgnoreCase(filter.getApprovalStatus(), expense.getApprovalStatus()))
                .filter(expense -> filter.getDriverId() == null || filter.getDriverId().equals(expense.getDriverId()))
                .filter(expense -> filter.getVehicleId() == null || filter.getVehicleId().equals(expense.getVehicleId()))
                .filter(expense -> filter.getTripId() == null || filter.getTripId().equals(expense.getTripId()))
                .filter(expense -> blank(filter.getSearch())
                        || contains(expense.getVendorName(), filter.getSearch())
                        || contains(expense.getDescription(), filter.getSearch()))
                .toList();

        Map<Long, String> driverNames = driverNames();
        Map<Long, String> vehicleNames = vehicleNames();
        List<Map<String, Object>> details = new ArrayList<>();
        Map<String, BigDecimal> categoryTotals = new LinkedHashMap<>();
        Map<String, Integer> categoryCounts = new LinkedHashMap<>();
        Map<String, BigDecimal> currencyTotals = new LinkedHashMap<>();
        int approved = 0;
        int pending = 0;
        int rejected = 0;
        BigDecimal taxTotal = BigDecimal.ZERO;

        for (Expense expense : expenses) {
            String currency = defaultText(expense.getCurrency(), "ZAR");
            BigDecimal amount = zero(expense.getAmount());
            String group = defaultText(expense.getCategory(), "Uncategorized") + " (" + currency + ")";
            categoryTotals.merge(group, amount, BigDecimal::add);
            categoryCounts.merge(group, 1, Integer::sum);
            currencyTotals.merge(currency, amount, BigDecimal::add);
            taxTotal = taxTotal.add(zero(expense.getTaxAmount()));
            if ("APPROVED".equalsIgnoreCase(expense.getApprovalStatus())) approved++;
            else if ("REJECTED".equalsIgnoreCase(expense.getApprovalStatus())) rejected++;
            else if ("PENDING".equalsIgnoreCase(expense.getApprovalStatus())) pending++;
            details.add(row(
                    "expenseNumber", expense.getExpenseNumber(),
                    "date", expense.getExpenseDate(),
                    "category", expense.getCategory(),
                    "subCategory", expense.getSubCategory(),
                    "vendor", expense.getVendorName(),
                    "description", expense.getDescription(),
                    "driver", driverNames.getOrDefault(expense.getDriverId(), "—"),
                    "vehicle", vehicleNames.getOrDefault(expense.getVehicleId(), "—"),
                    "tripId", expense.getTripId(),
                    "status", expense.getStatus(),
                    "approvalStatus", expense.getApprovalStatus(),
                    "amount", amount,
                    "taxAmount", zero(expense.getTaxAmount()),
                    "currency", currency,
                    "reference", expense.getReferenceNumber(),
                    "receiptNumber", expense.getReceiptNumber()));
        }

        List<Map<String, Object>> categories = new ArrayList<>();
        categoryTotals.forEach((key, total) -> {
            int separator = key.lastIndexOf(" (");
            categories.add(row(
                    "category", separator >= 0 ? key.substring(0, separator) : key,
                    "currency", separator >= 0 ? key.substring(separator + 2, key.length() - 1) : "",
                    "count", categoryCounts.getOrDefault(key, 0),
                    "amount", total));
        });

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("Expense records", expenses.size());
        metrics.put("Approved", approved);
        metrics.put("Pending approval", pending);
        metrics.put("Rejected", rejected);
        metrics.put("Tax amount", taxTotal);
        currencyTotals.forEach((currency, total) -> metrics.put("Total expenses (" + currency + ")", total));

        return new MonthEndReportData.Section(
                "expenses",
                "Expense Month-end",
                metrics,
                List.of(
                        new MonthEndReportData.Sheet("Expense Register", List.of(
                                col("Expense #", "expenseNumber"), col("Date", "date"),
                                col("Category", "category"), col("Subcategory", "subCategory"),
                                col("Vendor", "vendor"), col("Description", "description"),
                                col("Driver", "driver"), col("Vehicle", "vehicle"),
                                numberCol("Trip ID", "tripId"), col("Status", "status"),
                                col("Approval Status", "approvalStatus"), numberCol("Amount", "amount"),
                                numberCol("Tax", "taxAmount"), col("Currency", "currency"),
                                col("Reference", "reference"), col("Receipt #", "receiptNumber")
                        ), details),
                        new MonthEndReportData.Sheet("By Category", List.of(
                                col("Category", "category"), col("Currency", "currency"),
                                numberCol("Expense Count", "count"), numberCol("Total Amount", "amount")
                        ), categories)
                )
        );
    }

    private MonthEndReportData.Section buildFuelSection(
            MonthEndReportFilter filter,
            Long effectiveDriverId,
            boolean includeFinancials
    ) {
        LocalDateTime start = filter.getStartDate().atStartOfDay();
        LocalDateTime end = filter.getEndDate().atTime(LocalTime.MAX);
        List<FuelSlip> slips = fuelSlipRepository.findByTransactionDateBetween(start, end).stream()
                .filter(slip -> filter.getVehicleId() == null
                        || slip.getVehicle() != null && filter.getVehicleId().equals(slip.getVehicle().getId()))
                .filter(slip -> effectiveDriverId == null
                        || slip.getDriver() != null && effectiveDriverId.equals(slip.getDriver().getId()))
                .filter(slip -> filter.getDriverId() == null
                        || slip.getDriver() != null && filter.getDriverId().equals(slip.getDriver().getId()))
                .filter(slip -> filter.getTripId() == null || filter.getTripId().equals(slip.getTripId()))
                .filter(slip -> blank(filter.getFuelType()) || equalsIgnoreCase(filter.getFuelType(), slip.getFuelType()))
                .filter(slip -> filter.getFinalized() == null
                        || filter.getFinalized().equals(Boolean.TRUE.equals(slip.getFinalized())))
                .filter(slip -> blank(filter.getStatus())
                        || equalsIgnoreCase(filter.getStatus(),
                                Boolean.TRUE.equals(slip.getFinalized()) ? "FINALIZED" : "OPEN"))
                .filter(slip -> blank(filter.getSearch())
                        || contains(slip.getStationName(), filter.getSearch())
                        || contains(slip.getLocation(), filter.getSearch())
                        || contains(slip.getSlipNumber(), filter.getSearch()))
                .toList();

        BigDecimal liters = BigDecimal.ZERO;
        BigDecimal cost = BigDecimal.ZERO;
        Map<String, BigDecimal> vehicleLiters = new LinkedHashMap<>();
        Map<String, BigDecimal> vehicleCost = new LinkedHashMap<>();
        List<Map<String, Object>> details = new ArrayList<>();
        for (FuelSlip slip : slips) {
            BigDecimal quantity = zero(slip.getQuantity());
            BigDecimal amount = zero(slip.getTotalAmount());
            liters = liters.add(quantity);
            cost = cost.add(amount);
            String registration = slip.getVehicle() == null
                    ? "Unassigned" : defaultText(slip.getVehicle().getRegistrationNumber(), "Unassigned");
            vehicleLiters.merge(registration, quantity, BigDecimal::add);
            vehicleCost.merge(registration, amount, BigDecimal::add);
            Map<String, Object> row = row(
                    "date", slip.getTransactionDate(),
                    "slipNumber", slip.getSlipNumber(),
                    "vehicle", registration,
                    "driver", slip.getDriver() == null ? "—" : slip.getDriver().getFullName(),
                    "fuelType", slip.getFuelType(),
                    "station", defaultText(slip.getStationName(), slip.getLocation()),
                    "liters", quantity,
                    "odometer", slip.getOdometerReading(),
                    "finalized", Boolean.TRUE.equals(slip.getFinalized()) ? "Finalized" : "Open",
                    "tripId", slip.getTripId(),
                    "loadId", slip.getLoadId(),
                    "receiptNumber", slip.getReceiptNumber());
            if (includeFinancials) {
                row.put("unitPrice", slip.getUnitPrice());
                row.put("totalAmount", amount);
            }
            details.add(row);
        }
        List<Map<String, Object>> byVehicle = new ArrayList<>();
        vehicleLiters.forEach((registration, amount) -> {
            Map<String, Object> row = row(
                    "vehicle", registration,
                    "liters", amount,
                    "slipCount", slips.stream().filter(s -> s.getVehicle() != null
                            && registration.equals(s.getVehicle().getRegistrationNumber())).count());
            if (includeFinancials) row.put("totalCost", vehicleCost.getOrDefault(registration, BigDecimal.ZERO));
            byVehicle.add(row);
        });

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("Fuel slips", slips.size());
        metrics.put("Total fuel (litres)", liters);
        if (includeFinancials) {
            metrics.put("Total fuel cost (R)", cost);
            metrics.put("Average cost per litre (R)", liters.signum() == 0
                    ? BigDecimal.ZERO : cost.divide(liters, 2, RoundingMode.HALF_UP));
        }

        List<MonthEndReportData.Column> fuelColumns = new ArrayList<>(List.of(
                col("Date", "date"), col("Slip #", "slipNumber"), col("Vehicle", "vehicle"),
                col("Driver", "driver"), col("Fuel Type", "fuelType"), col("Station", "station"),
                numberCol("Litres", "liters"), numberCol("Odometer", "odometer"),
                col("Status", "finalized")));
        List<MonthEndReportData.Column> vehicleColumns = new ArrayList<>(List.of(
                col("Vehicle", "vehicle"), numberCol("Litres", "liters"), numberCol("Slip Count", "slipCount")));
        if (includeFinancials) {
            fuelColumns.add(numberCol("Unit Price (R)", "unitPrice"));
            fuelColumns.add(numberCol("Total (R)", "totalAmount"));
            vehicleColumns.add(numberCol("Total Cost (R)", "totalCost"));
        }
        fuelColumns.add(numberCol("Trip ID", "tripId"));
        fuelColumns.add(numberCol("Load ID", "loadId"));
        fuelColumns.add(col("Receipt #", "receiptNumber"));

        return new MonthEndReportData.Section(
                "fuel",
                "Fuel Month-end",
                metrics,
                List.of(
                        new MonthEndReportData.Sheet("Fuel Register", fuelColumns, details),
                        new MonthEndReportData.Sheet("By Vehicle", vehicleColumns, byVehicle)
                )
        );
    }

    private MonthEndReportData.Section buildTripSection(
            MonthEndReportFilter filter,
            Long effectiveDriverId,
            boolean includeFinancials
    ) {
        LocalDateTime start = filter.getStartDate().atStartOfDay();
        LocalDateTime end = filter.getEndDate().atTime(LocalTime.MAX);
        List<Trip> trips = tripRepository.findTripsOverlappingDateRange(start, end).stream()
                .filter(trip -> effectiveDriverId == null
                        || trip.getDriver() != null && effectiveDriverId.equals(trip.getDriver().getId()))
                .filter(trip -> filter.getDriverId() == null
                        || trip.getDriver() != null && filter.getDriverId().equals(trip.getDriver().getId()))
                .filter(trip -> filter.getVehicleId() == null
                        || trip.getVehicle() != null && filter.getVehicleId().equals(trip.getVehicle().getId()))
                .filter(trip -> filter.getTripId() == null || filter.getTripId().equals(trip.getId()))
                .filter(trip -> filter.getCustomerId() == null
                        || filter.getCustomerId().equals(trip.getCustomerId()))
                .filter(trip -> blank(filter.getStatus()) || equalsIgnoreCase(filter.getStatus(), trip.getStatus()))
                .filter(trip -> blank(filter.getSearch())
                        || contains(trip.getTripNumber(), filter.getSearch())
                        || contains(trip.getLoadNumber(), filter.getSearch())
                        || contains(trip.getOriginLocation(), filter.getSearch())
                        || contains(trip.getDestinationLocation(), filter.getSearch())
                        || trip.getCustomer() != null && contains(trip.getCustomer().getName(), filter.getSearch())
                        || trip.getDriver() != null && contains(trip.getDriver().getFullName(), filter.getSearch())
                        || trip.getVehicle() != null
                        && contains(trip.getVehicle().getRegistrationNumber(), filter.getSearch()))
                .toList();

        List<Map<String, Object>> details = new ArrayList<>();
        Map<String, Integer> byStatus = new LinkedHashMap<>();
        Map<String, BigDecimal> driverDistance = new LinkedHashMap<>();
        BigDecimal totalDistance = BigDecimal.ZERO;
        BigDecimal totalRevenue = BigDecimal.ZERO;
        BigDecimal totalCost = BigDecimal.ZERO;
        for (Trip trip : trips) {
            String driver = trip.getDriver() == null ? "Unassigned" : trip.getDriver().getFullName();
            String vehicle = trip.getVehicle() == null
                    ? "Unassigned" : defaultText(trip.getVehicle().getRegistrationNumber(), "Unassigned");
            String customer = trip.getCustomer() == null ? "—" : trip.getCustomer().getName();
            BigDecimal distance = zero(trip.getActualDistanceKm());
            totalDistance = totalDistance.add(distance);
            driverDistance.merge(driver, distance, BigDecimal::add);
            byStatus.merge(defaultText(trip.getStatus(), "Unknown"), 1, Integer::sum);
            totalRevenue = totalRevenue.add(zero(trip.getRevenueAmount()));
            totalCost = totalCost.add(zero(trip.getCostAmount()));
            Map<String, Object> row = row(
                    "tripNumber", trip.getTripNumber(),
                    "loadNumber", trip.getLoadNumber(),
                    "customer", customer,
                    "driver", driver,
                    "vehicle", vehicle,
                    "origin", trip.getOriginLocation(),
                    "destination", trip.getDestinationLocation(),
                    "status", trip.getStatus(),
                    "plannedStart", trip.getPlannedStartDate(),
                    "actualStart", trip.getActualStartDate(),
                    "actualEnd", trip.getActualEndDate(),
                    "plannedDistance", trip.getPlannedDistanceKm(),
                    "actualDistance", trip.getActualDistanceKm());
            if (includeFinancials) {
                row.put("revenue", zero(trip.getRevenueAmount()));
                row.put("cost", zero(trip.getCostAmount()));
            }
            details.add(row);
        }

        List<Map<String, Object>> statusRows = byStatus.entrySet().stream()
                .map(entry -> row("status", entry.getKey(), "tripCount", entry.getValue()))
                .toList();
        List<Map<String, Object>> driverRows = driverDistance.entrySet().stream()
                .map(entry -> row("driver", entry.getKey(), "actualDistance", entry.getValue()))
                .toList();
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("Trips", trips.size());
        metrics.put("Actual distance (km)", totalDistance);
        if (includeFinancials) {
            metrics.put("Revenue (R)", totalRevenue);
            metrics.put("Cost (R)", totalCost);
            metrics.put("Margin (R)", totalRevenue.subtract(totalCost));
        }

        List<MonthEndReportData.Column> tripColumns = new ArrayList<>(List.of(
                col("Trip #", "tripNumber"), col("Load #", "loadNumber"), col("Customer", "customer"),
                col("Driver", "driver"), col("Vehicle", "vehicle"), col("Origin", "origin"),
                col("Destination", "destination"), col("Status", "status"),
                col("Planned Start", "plannedStart"), col("Actual Start", "actualStart"),
                col("Actual End", "actualEnd"), numberCol("Planned Distance (km)", "plannedDistance"),
                numberCol("Actual Distance (km)", "actualDistance")));
        if (includeFinancials) {
            tripColumns.add(numberCol("Revenue (R)", "revenue"));
            tripColumns.add(numberCol("Cost (R)", "cost"));
        }
        return new MonthEndReportData.Section(
                "trips",
                "Trip Month-end",
                metrics,
                List.of(
                        new MonthEndReportData.Sheet("Trip Register", tripColumns, details),
                        new MonthEndReportData.Sheet("By Status", List.of(
                                col("Status", "status"), numberCol("Trip Count", "tripCount")
                        ), statusRows),
                        new MonthEndReportData.Sheet("By Driver", List.of(
                                col("Driver", "driver"), numberCol("Actual Distance (km)", "actualDistance")
                        ), driverRows)
                )
        );
    }

    private MonthEndReportData.Section buildDriverHoursSection(
            MonthEndReportFilter filter,
            Long effectiveDriverId
    ) {
        List<TimesheetEntry> entries = timesheetEntryRepository.findByEntryDateBetween(
                filter.getStartDate(), filter.getEndDate()).stream()
                .filter(entry -> effectiveDriverId == null
                        || entry.getDriver() != null && effectiveDriverId.equals(entry.getDriver().getId()))
                .filter(entry -> filter.getDriverId() == null || effectiveDriverId != null
                        || entry.getDriver() != null && filter.getDriverId().equals(entry.getDriver().getId()))
                .filter(entry -> blank(filter.getActivityType())
                        || equalsIgnoreCase(filter.getActivityType(), entry.getActivityType()))
                .filter(entry -> blank(filter.getStatus()) || equalsIgnoreCase(filter.getStatus(), entry.getStatus()))
                .filter(entry -> blank(filter.getSearch())
                        || entry.getDriver() != null && contains(entry.getDriver().getFullName(), filter.getSearch())
                        || contains(entry.getActivityType(), filter.getSearch())
                        || contains(entry.getPunchLocation(), filter.getSearch()))
                .toList();

        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, BigDecimal> hoursByDriver = new LinkedHashMap<>();
        Map<String, Integer> countByActivity = new LinkedHashMap<>();
        BigDecimal totalHours = BigDecimal.ZERO;
        BigDecimal approvedHours = BigDecimal.ZERO;
        int incomplete = 0;
        for (TimesheetEntry entry : entries) {
            BigDecimal hours = calculateHours(entry);
            if (hours == null) incomplete++;
            else {
                totalHours = totalHours.add(hours);
                if ("APPROVED".equalsIgnoreCase(entry.getStatus())) approvedHours = approvedHours.add(hours);
            }
            String driverName = entry.getDriver() == null ? "Unassigned" : entry.getDriver().getFullName();
            if (hours != null) hoursByDriver.merge(driverName, hours, BigDecimal::add);
            countByActivity.merge(defaultText(entry.getActivityType(), "Unspecified"), 1, Integer::sum);
            rows.add(row(
                    "date", entry.getEntryDate(),
                    "driver", driverName,
                    "activityType", entry.getActivityType(),
                    "startTime", entry.getClockInTime() != null ? entry.getClockInTime() : entry.getStartTime(),
                    "endTime", entry.getClockOutTime() != null ? entry.getClockOutTime() : entry.getEndTime(),
                    "breakMinutes", entry.getBreakDuration(),
                    "hours", hours,
                    "status", entry.getStatus(),
                    "punchStatus", entry.getPunchStatus(),
                    "location", entry.getPunchLocation()));
        }

        List<Map<String, Object>> driverRows = hoursByDriver.entrySet().stream()
                .map(entry -> row("driver", entry.getKey(), "hours", entry.getValue()))
                .toList();
        List<Map<String, Object>> activityRows = countByActivity.entrySet().stream()
                .map(entry -> row("activityType", entry.getKey(), "entryCount", entry.getValue()))
                .toList();
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("Timesheet entries", entries.size());
        metrics.put("Hours recorded", totalHours.setScale(2, RoundingMode.HALF_UP));
        metrics.put("Approved hours", approvedHours.setScale(2, RoundingMode.HALF_UP));
        metrics.put("Entries with incomplete clock times", incomplete);
        return new MonthEndReportData.Section(
                "driver-hours",
                "Driver Hours Month-end",
                metrics,
                List.of(
                        new MonthEndReportData.Sheet("Timesheet Register", List.of(
                                col("Date", "date"), col("Driver", "driver"), col("Activity", "activityType"),
                                col("Clock In", "startTime"), col("Clock Out", "endTime"),
                                numberCol("Break (minutes)", "breakMinutes"), numberCol("Hours", "hours"),
                                col("Timesheet Status", "status"), col("Punch Status", "punchStatus"),
                                col("Location", "location")
                        ), rows),
                        new MonthEndReportData.Sheet("By Driver", List.of(
                                col("Driver", "driver"), numberCol("Hours", "hours")
                        ), driverRows),
                        new MonthEndReportData.Sheet("By Activity", List.of(
                                col("Activity", "activityType"), numberCol("Entry Count", "entryCount")
                        ), activityRows)
                )
        );
    }

    private BigDecimal calculateHours(TimesheetEntry entry) {
        LocalDateTime start = entry.getClockInTime();
        LocalDateTime end = entry.getClockOutTime();
        if (start == null && entry.getStartTime() != null) {
            start = entry.getEntryDate().atTime(entry.getStartTime());
        }
        if (end == null && entry.getEndTime() != null) {
            end = entry.getEntryDate().atTime(entry.getEndTime());
            if (start != null && end.isBefore(start)) end = end.plusDays(1);
        }
        if (start != null && end != null && !end.isBefore(start)) {
            long minutes = Math.max(0, Duration.between(start, end).toMinutes()
                    - (entry.getBreakDuration() == null ? 0 : entry.getBreakDuration()));
            return BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
        }
        if (start == null && end == null && entry.getTotalHours() != null) {
            return entry.getTotalHours().max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        }
        return null;
    }

    private Long resolveDriverId(Authentication authentication) {
        String email = authentication == null ? null : authentication.getName();
        if (blank(email)) {
            throw new AccessDeniedException("Unable to identify the signed-in driver");
        }
        AppUser user = appUserRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new AccessDeniedException("No application account is linked to this driver"));
        Driver driver = driverRepository.findByAppUserId(user.getId())
                .orElseThrow(() -> new AccessDeniedException("No driver record is linked to this account"));
        return driver.getId();
    }

    private Set<String> getRoles(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new AccessDeniedException("Authentication is required for reports");
        }
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .map(role -> role.startsWith("ROLE_") ? role.substring(5) : role)
                .collect(Collectors.toSet());
    }

    private Set<String> permittedSections(Set<String> roles) {
        if (roles.contains("SUPER_ADMIN") || roles.contains("MANAGER")) return ALL_SECTIONS;
        Set<String> sections = new java.util.HashSet<>();
        if (roles.contains("FINANCE")) sections.addAll(FINANCE_SECTIONS);
        if (roles.contains("INVENTORY")) sections.add("inventory");
        if (roles.contains("DISPATCHER")) sections.addAll(DISPATCH_SECTIONS);
        if (roles.contains("DRIVER")) sections.addAll(DRIVER_SECTIONS);
        return sections;
    }

    private void validatePeriod(MonthEndReportFilter filter) {
        if (filter == null || filter.getStartDate() == null || filter.getEndDate() == null) {
            throw new IllegalArgumentException("Start date and end date are required");
        }
        if (filter.getStartDate().isAfter(filter.getEndDate())) {
            throw new IllegalArgumentException("Start date must be on or before end date");
        }
    }

    private String normalizeSection(String section) {
        return blank(section) ? "all" : section.trim().toLowerCase(Locale.ROOT);
    }

    private Map<Long, String> driverNames() {
        return driverRepository.findAll().stream()
                .collect(Collectors.toMap(Driver::getId, Driver::getFullName, (a, b) -> a));
    }

    private Map<Long, String> vehicleNames() {
        return vehicleRepository.findAll().stream()
                .collect(Collectors.toMap(Vehicle::getId, vehicle -> vehicle.getRegistrationNumber(), (a, b) -> a));
    }

    private String applicability(InventoryItem item) {
        boolean driver = Boolean.TRUE.equals(item.getIsDriverIssuable());
        boolean vehicle = Boolean.TRUE.equals(item.getIsVehicleIssuable());
        if (driver && vehicle) return "Both";
        if (driver) return "Driver";
        if (vehicle) return "Vehicle";
        return "";
    }

    private void writeTitle(
            Sheet sheet,
            String title,
            MonthEndReportData report,
            CellStyle titleStyle,
            Workbook workbook
    ) throws IOException {
        Row titleRow = sheet.createRow(0);
        Cell titleCell = titleRow.createCell(0);
        titleCell.setCellValue(title);
        titleCell.setCellStyle(titleStyle);
        Row periodRow = sheet.createRow(1);
        periodRow.createCell(0).setCellValue("Period");
        periodRow.createCell(1).setCellValue(report.startDate() + " to " + report.endDate());

        int pictureIndex = workbook.addPicture(reportBrandingService.getLogoBytes(), Workbook.PICTURE_TYPE_PNG);
        var drawing = sheet.createDrawingPatriarch();
        var anchor = workbook.getCreationHelper().createClientAnchor();
        anchor.setCol1(7);
        anchor.setRow1(0);
        anchor.setCol2(10);
        anchor.setRow2(2);
        drawing.createPicture(anchor, pictureIndex).resize(1.0);
    }

    private void writeTable(
            Workbook workbook,
            String name,
            MonthEndReportData.Sheet reportSheet,
            MonthEndReportData report,
            CellStyle titleStyle,
            CellStyle headerStyle
    ) throws IOException {
        Sheet sheet = workbook.createSheet(name);
        writeTitle(sheet, reportSheet.name(), report, titleStyle, workbook);
        Row header = sheet.createRow(3);
        for (int columnIndex = 0; columnIndex < reportSheet.columns().size(); columnIndex++) {
            Cell cell = header.createCell(columnIndex);
            cell.setCellValue(reportSheet.columns().get(columnIndex).label());
            cell.setCellStyle(headerStyle);
        }
        int rowIndex = 4;
        for (Map<String, Object> values : reportSheet.rows()) {
            Row row = sheet.createRow(rowIndex++);
            for (int columnIndex = 0; columnIndex < reportSheet.columns().size(); columnIndex++) {
                MonthEndReportData.Column column = reportSheet.columns().get(columnIndex);
                writeCell(row.createCell(columnIndex), values.get(column.key()), column);
            }
        }
        sheet.createFreezePane(0, 4);
        if (!reportSheet.columns().isEmpty()) {
            sheet.setAutoFilter(new CellRangeAddress(3, Math.max(rowIndex - 1, 3), 0, reportSheet.columns().size() - 1));
        }
        for (int i = 0; i < reportSheet.columns().size(); i++) {
            sheet.autoSizeColumn(i);
            sheet.setColumnWidth(i, Math.min(sheet.getColumnWidth(i), 12000));
        }
    }

    private void writeCell(Cell cell, Object value, MonthEndReportData.Column column) {
        if (value == null) return;
        if (value instanceof Number number) {
            cell.setCellValue(number.doubleValue());
            if (column != null && column.numeric()) {
                CellStyle style = cell.getSheet().getWorkbook().createCellStyle();
                style.setDataFormat(number instanceof BigDecimal
                        ? cell.getSheet().getWorkbook().createDataFormat().getFormat("#,##0.00")
                        : cell.getSheet().getWorkbook().createDataFormat().getFormat("#,##0"));
                cell.setCellStyle(style);
            }
        } else {
            cell.setCellValue(formatValue(value));
        }
    }

    private String safeSheetName(String value) {
        String name = value.replaceAll("[\\\\/?*\\[\\]:]", " ").trim();
        return name.length() > 31 ? name.substring(0, 31) : name;
    }

    private static MonthEndReportData.Column col(String label, String key) {
        return new MonthEndReportData.Column(label, key, false);
    }

    private static MonthEndReportData.Column numberCol(String label, String key) {
        return new MonthEndReportData.Column(label, key, true);
    }

    private static MonthEndReportData.Sheet sheet(
            String name,
            List<MonthEndReportData.Column> columns,
            List<Map<String, Object>> rows
    ) {
        return new MonthEndReportData.Sheet(name, columns, rows);
    }

    private static Map<String, Object> row(Object... values) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < values.length; index += 2) {
            result.put((String) values[index], values[index + 1]);
        }
        return result;
    }

    private static String formatValue(Object value) {
        if (value == null) return "";
        if (value instanceof LocalDate date) return DATE_FORMAT.format(date);
        if (value instanceof LocalDateTime dateTime) return dateTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        if (value instanceof BigDecimal decimal) return decimal.stripTrailingZeros().toPlainString();
        return String.valueOf(value);
    }

    private static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private static boolean contains(String value, String search) {
        return value != null && search != null
                && value.toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT));
    }

    private static boolean equalsIgnoreCase(String left, String right) {
        return left != null && right != null && left.equalsIgnoreCase(right);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String defaultText(String value, String fallback) {
        return blank(value) ? fallback : value;
    }

    private static BigDecimal zero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
