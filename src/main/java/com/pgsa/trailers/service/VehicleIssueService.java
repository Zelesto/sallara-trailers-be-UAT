package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.*;
import com.pgsa.trailers.entity.inventory.*;
import com.pgsa.trailers.exception.EntityNotFoundException;
import com.pgsa.trailers.exception.InsufficientStockException;
import com.pgsa.trailers.exception.InvalidOperationException;
import com.pgsa.trailers.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class VehicleIssueService {

    private static final String ISSUE_NUMBER_PREFIX = "ISS-";
    private static final String STATUS_ISSUED = "ISSUED";
    private static final String STATUS_RETURNED = "RETURNED";
    private static final String STATUS_PARTIALLY_RETURNED = "PARTIALLY_RETURNED";
    private static final String STATUS_CANCELLED = "CANCELLED";

    private final VehicleIssueRepository vehicleIssueRepository;
    private final VehicleIssueItemRepository vehicleIssueItemRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryLocationRepository inventoryLocationRepository;
    private final StockMovementRepository stockMovementRepository;
    private final InventoryLocationStockService inventoryLocationStockService;

    // ==================== Core Business Methods ====================

    @Transactional
    public VehicleIssueResponseDTO issueItemsToVehicle(VehicleIssueRequestDTO request, Long userId) {
        log.info("🚗 Issuing items to vehicle: {}", request.getVehicleId());
        validateIssueRequest(request);

        VehicleIssue issue = createVehicleIssue(request, userId);
        List<VehicleIssueItem> issueItems = new ArrayList<>();

        for (VehicleIssueItemRequestDTO itemReq : request.getItems()) {
            VehicleIssueItem issueItem = processIssueItem(issue, itemReq, userId);
            issueItems.add(issueItem);
        }

        log.info("✅ Items issued successfully. Issue Number: {}, Items: {}",
            issue.getIssueNumber(), issueItems.size());
        return mapToResponseDTO(issue);
    }

    @Transactional
    public VehicleIssueResponseDTO returnItemsFromVehicle(Long issueId, List<ReturnItemRequestDTO> returns, Long userId) {
        log.info("🔄 Returning items from vehicle issue: {}", issueId);
        log.debug("📦 Return request: {}", returns);

        VehicleIssue issue = getIssueOrThrow(issueId);
        log.debug("📋 Found issue: {} with status: {}", issue.getIssueNumber(), issue.getStatus());

        List<VehicleIssueItem> issueItems = vehicleIssueItemRepository.findByIssueId(issueId);
        log.debug("📦 Issue has {} items: {}", issueItems.size(),
            issueItems.stream().map(i -> "ItemID:" + i.getItemId() + " Qty:" + i.getQuantityIssued())
                .collect(Collectors.joining(", ")));

        if (issueItems.isEmpty()) {
            throw new EntityNotFoundException("No items found for vehicle issue: " + issueId);
        }

        Map<Long, VehicleIssueItem> issueItemMap = issueItems.stream()
                .collect(Collectors.toMap(
                    VehicleIssueItem::getItemId,
                    Function.identity(),
                    (existing, replacement) -> existing
                ));

        log.debug("🗺️ Issue item map keys: {}", issueItemMap.keySet());

        validateReturnItems(returns, issueItemMap, issueId);

        for (ReturnItemRequestDTO returnReq : returns) {
            VehicleIssueItem issueItem = issueItemMap.get(returnReq.getItemId());
            log.debug("🔄 Processing return for item: {}, quantity: {}",
                returnReq.getItemId(), returnReq.getQuantity());
            processReturnItem(issueItem, returnReq, issue, userId);
        }

        updateIssueStatus(issue);

        log.info("✅ Items returned successfully. Issue Number: {}", issue.getIssueNumber());
        return mapToResponseDTO(issue);
    }

    /**
     * Update a vehicle issue — only updates issueDate, status, notes,
     * and per-item condition/notes. Item quantities are NOT touched
     * (would corrupt stock accounting — use Return/Swap for that).
     */
    @Transactional
    public VehicleIssueResponseDTO updateVehicleIssue(
            Long issueId,
            VehicleIssueRequestDTO request,
            Long userId) {

        VehicleIssue issue = getIssueOrThrow(issueId);

        // 1. Metadata
        if (request.getIssueDate() != null) issue.setIssueDate(request.getIssueDate());
        if (request.getNotes() != null) issue.setNotes(request.getNotes());

        // 2. Status — refuse RETURNED if items still outstanding
        if (request.getStatus() != null) {
            String newStatus = request.getStatus().toUpperCase();

            if (STATUS_RETURNED.equals(newStatus)) {
                List<VehicleIssueItem> items = vehicleIssueItemRepository.findByIssueId(issueId);
                boolean stillOutstanding = items.stream().anyMatch(line -> {
                    BigDecimal issued = line.getQuantityIssued();
                    BigDecimal returned = line.getQuantityReturned();
                    if (issued == null) return false;
                    if (returned == null) return true;
                    return returned.compareTo(issued) < 0;
                });
                if (stillOutstanding) {
                    throw new InvalidOperationException(
                        "Cannot set status to RETURNED — items are still outstanding. " +
                        "Return them via POST /{issueId}/return first, then edit again.");
                }
            }

            issue.setStatus(newStatus);
        }

        // 3. Items — update metadata only, matched by itemId
        if (request.getItems() != null && !request.getItems().isEmpty()) {
            List<VehicleIssueItem> issueItems = vehicleIssueItemRepository.findByIssueId(issueId);
            Map<Long, VehicleIssueItem> byItemId = issueItems.stream()
                    .collect(Collectors.toMap(
                            VehicleIssueItem::getItemId,
                            Function.identity(),
                            (existing, replacement) -> existing));

            for (VehicleIssueItemRequestDTO itemReq : request.getItems()) {
                Long incomingId = itemReq.getItemId();
                if (incomingId == null) continue;

                VehicleIssueItem line = byItemId.get(incomingId);
                if (line == null) {
                    log.warn("Issue {}: item {} is not part of this issue — skipping. " +
                             "Create a new issue to add items.", issueId, incomingId);
                    continue;
                }

                if (itemReq.getCondition() != null) line.setConditionIssued(itemReq.getCondition());
                if (itemReq.getNotes() != null) line.setNotes(itemReq.getNotes());
                line.setUpdatedAt(LocalDateTime.now());
                vehicleIssueItemRepository.save(line);

                if (itemReq.getQuantity() != null
                        && line.getQuantityIssued() != null
                        && line.getQuantityIssued().compareTo(itemReq.getQuantity()) != 0) {
                    log.warn("Issue {}: item {} quantity change from {} to {} IGNORED. " +
                             "Use Return/Swap to change quantities.",
                            issueId, incomingId,
                            line.getQuantityIssued(), itemReq.getQuantity());
                }
            }
        }

        issue.setUpdatedBy(userId);
        issue.setUpdatedAt(LocalDateTime.now());
        vehicleIssueRepository.save(issue);
        log.info("✅ Vehicle issue {} updated by user {}", issueId, userId);
        return mapToResponseDTO(issue);
    }

    /**
     * Delete a vehicle issue.
     * Refuses if any items are still outstanding.
     */
    @Transactional
    public void deleteVehicleIssue(Long issueId, Long userId) {
        VehicleIssue issue = getIssueOrThrow(issueId);

        List<VehicleIssueItem> items = vehicleIssueItemRepository.findByIssueId(issueId);

        boolean stillOutstanding = items.stream().anyMatch(line -> {
            BigDecimal issued = line.getQuantityIssued();
            BigDecimal returned = line.getQuantityReturned();
            if (issued == null) return false;
            if (returned == null) return true;
            return returned.compareTo(issued) < 0;
        });

        if (stillOutstanding) {
            throw new InvalidOperationException(
                "Cannot delete this issue — some items are still outstanding. " +
                "Return them via POST /{issueId}/return first, then delete.");
        }

        if (!items.isEmpty()) {
            vehicleIssueItemRepository.deleteAll(items);
        }
        vehicleIssueRepository.delete(issue);
        log.info("🗑️ Vehicle issue {} deleted by user {}", issueId, userId);
    }

    @Transactional
    public VehicleIssueResponseDTO swapItem(Long oldIssueId, SwapItemRequestDTO swapRequest, Long userId) {
        log.info("🔄 Swapping item from issue: {}, Type: {}", oldIssueId, swapRequest.getIssueType());

        validateSwapRequest(swapRequest);

        VehicleIssue oldIssue = getIssueOrThrow(oldIssueId);
        VehicleIssueItem oldItem = getIssueItemOrThrow(oldIssueId, swapRequest.getOldItemId());

        validateSwapConditions(oldItem, swapRequest);

        return executeSwap(oldIssue, oldItem, swapRequest, userId);
    }

    @Transactional
    public VehicleIssueResponseDTO cancelIssue(Long issueId, String reason, Long userId) {
        log.info("❌ Cancelling vehicle issue: {}", issueId);

        VehicleIssue issue = getIssueOrThrow(issueId);

        if (STATUS_RETURNED.equals(issue.getStatus())) {
            throw new InvalidOperationException("Cannot cancel a fully returned issue");
        }

        List<VehicleIssueItem> items = vehicleIssueItemRepository.findByIssueId(issueId);

        for (VehicleIssueItem item : items) {
            BigDecimal outstanding = item.getQuantityIssued().subtract(item.getQuantityReturned());
            if (outstanding.compareTo(BigDecimal.ZERO) > 0) {
                InventoryItem inventoryItem = findInventoryItemOrThrow(item.getItemId());
                Long locationId = item.getLocationId();
                inventoryLocationStockService.adjust(inventoryItem.getId(), locationId,
                        outstanding.intValue());
                inventoryItem.setQuantity((inventoryItem.getQuantity() == null ? 0 : inventoryItem.getQuantity())
                        + outstanding.intValue());
                inventoryItemRepository.save(inventoryItem);

                item.setQuantityReturned(item.getQuantityIssued());
                item.setConditionReturned("CANCELLED");
                item.setUpdatedAt(LocalDateTime.now());
                vehicleIssueItemRepository.save(item);

                stockMovementRepository.save(StockMovement.builder()
                        .itemId(item.getItemId())
                        .quantity(outstanding.intValue())
                        .movementType("IN")
                        .reason("Vehicle Issue Cancelled")
                        .notes(String.format("Returned from cancelled vehicle issue: %s", issue.getIssueNumber()))
                        .referenceNumber(issue.getIssueNumber())
                        .referenceType("VEHICLE_ISSUE_CANCEL")
                        .performedBy(String.valueOf(userId))
                        .locationId(locationId)
                        .requiresApproval(false)
                        .approvalStatus("APPROVED")
                        .build());
            }
        }

        issue.setStatus(STATUS_CANCELLED);
        issue.setNotes(issue.getNotes() + " | Cancelled: " + reason);
        issue.setUpdatedAt(LocalDateTime.now());
        issue.setUpdatedBy(userId);
        vehicleIssueRepository.save(issue);

        log.info("✅ Vehicle issue cancelled: {}", issue.getIssueNumber());
        return mapToResponseDTO(issue);
    }

    // ==================== Query Methods ====================

    @Transactional(readOnly = true)
    public List<VehicleIssueResponseDTO> getAllVehicleIssues() {
        log.info("📋 Fetching all vehicle issues");
        try {
            List<VehicleIssue> issues = vehicleIssueRepository.findAllByOrderByIssueDateDesc();
            log.info("📋 Found {} vehicle issues", issues.size());
            return issues.stream()
                    .map(this::mapToResponseDTO)
                    .collect(Collectors.toList());
        } catch (Exception e) {
            log.error("❌ Error fetching vehicle issues: {}", e.getMessage(), e);
            return Collections.emptyList();
        }
    }

    @Transactional(readOnly = true)
    public List<VehicleIssueResponseDTO> getIssuesByVehicle(Long vehicleId) {
        log.info("🚗 Fetching issues for vehicle: {}", vehicleId);
        return vehicleIssueRepository.findByVehicleIdOrderByIssueDateDesc(vehicleId)
                .stream()
                .map(this::mapToResponseDTO)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<VehicleIssueResponseDTO> getIssuesByDriver(Long driverId) {
        log.info("👤 Fetching issues for driver: {}", driverId);
        return vehicleIssueRepository.findByDriverIdOrderByIssueDateDesc(driverId)
                .stream()
                .map(this::mapToResponseDTO)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<VehicleIssueResponseDTO> getActiveIssues() {
        log.info("📋 Fetching active vehicle issues");
        return vehicleIssueRepository.findByStatusNotIn(List.of(STATUS_RETURNED, STATUS_CANCELLED))
                .stream()
                .map(this::mapToResponseDTO)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public VehicleIssueResponseDTO getIssueById(Long issueId) {
        log.info("📋 Fetching vehicle issue: {}", issueId);
        VehicleIssue issue = getIssueOrThrow(issueId);
        return mapToResponseDTO(issue);
    }

    @Transactional(readOnly = true)
    public List<VehicleIssueItemResponseDTO> getIssueItems(Long issueId) {
        log.info("📦 Fetching items for issue: {}", issueId);
        getIssueOrThrow(issueId);
        return vehicleIssueItemRepository.findByIssueId(issueId)
                .stream()
                .map(this::mapItemToResponseDTO)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getIssueSummary(Long issueId) {
        log.info("📊 Fetching summary for issue: {}", issueId);
        VehicleIssue issue = getIssueOrThrow(issueId);
        List<VehicleIssueItem> items = vehicleIssueItemRepository.findByIssueId(issueId);

        Map<String, Object> summary = new HashMap<>();
        summary.put("issue", mapToResponseDTO(issue));
        summary.put("totalItems", items.size());
        summary.put("totalIssued", items.stream()
            .map(VehicleIssueItem::getQuantityIssued)
            .reduce(BigDecimal.ZERO, BigDecimal::add));
        summary.put("totalReturned", items.stream()
            .map(VehicleIssueItem::getQuantityReturned)
            .reduce(BigDecimal.ZERO, BigDecimal::add));
        summary.put("outstandingItems", items.stream()
            .filter(item -> item.getQuantityIssued().compareTo(item.getQuantityReturned()) > 0)
            .count());
        summary.put("returnPercentage", calculateReturnPercentage(items));

        return summary;
    }

    // ==================== Private Helper Methods ====================

    private void validateIssueRequest(VehicleIssueRequestDTO request) {
        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new InvalidOperationException("At least one item must be issued");
        }

        for (VehicleIssueItemRequestDTO itemReq : request.getItems()) {
            InventoryItem item = findInventoryItemOrThrow(itemReq.getItemId());
            if (itemReq.getQuantity() == null || itemReq.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new InvalidOperationException("Issue quantity must be greater than 0");
            }

            Long locationId = itemReq.getLocationId() != null ? itemReq.getLocationId() : item.getLocationId();
            if (locationId != null) {
                inventoryLocationStockService.validateLocation(locationId);
            }
            int available = locationId == null
                    ? (item.getQuantity() == null ? 0 : item.getQuantity())
                    : Math.min(item.getQuantity() == null ? 0 : item.getQuantity(),
                            inventoryLocationStockService.getBalance(item.getId(), locationId));
            if (available < itemReq.getQuantity().intValue()) {
                throw new InsufficientStockException(
                    String.format("Insufficient stock for item: %s. Available: %d, Requested: %d",
                        item.getName(), available, itemReq.getQuantity().intValue())
                );
            }

            if (!Boolean.TRUE.equals(item.getIsVehicleIssuable())) {
                throw new InvalidOperationException(
                    String.format("Item %s is not issuable to vehicles", item.getName())
                );
            }
        }
    }

    private void validateSwapRequest(SwapItemRequestDTO swapRequest) {
        if (swapRequest.getOldItemId() == null) {
            throw new InvalidOperationException("Old item ID is required");
        }
        if (swapRequest.getNewItemId() == null) {
            throw new InvalidOperationException("New item ID is required");
        }
        if (swapRequest.getNewQuantity() == null || swapRequest.getNewQuantity() <= 0) {
            throw new InvalidOperationException("New quantity must be greater than 0");
        }
        if (swapRequest.getDamagedCondition() == null || swapRequest.getDamagedCondition().trim().isEmpty()) {
            throw new InvalidOperationException("Damaged condition is required");
        }
    }

    private void validateSwapConditions(VehicleIssueItem oldItem, SwapItemRequestDTO swapRequest) {
        if (oldItem.getQuantityReturned().compareTo(oldItem.getQuantityIssued()) >= 0) {
            throw new InvalidOperationException("Item already returned, cannot swap");
        }

        if (Boolean.TRUE.equals(oldItem.getIsSwap())) {
            throw new InvalidOperationException("Item has already been swapped");
        }

        InventoryItem newItem = findInventoryItemOrThrow(swapRequest.getNewItemId());
        Long locationId = swapRequest.getLocationId() != null
                ? swapRequest.getLocationId() : newItem.getLocationId();
        if (locationId != null) {
            inventoryLocationStockService.validateLocation(locationId);
        }
        int available = locationId == null
                ? (newItem.getQuantity() == null ? 0 : newItem.getQuantity())
                : Math.min(newItem.getQuantity() == null ? 0 : newItem.getQuantity(),
                        inventoryLocationStockService.getBalance(newItem.getId(), locationId));
        if (available < swapRequest.getNewQuantity()) {
            throw new InsufficientStockException(
                String.format("Insufficient stock for new item: %s. Available: %d, Requested: %d",
                    newItem.getName(), available, swapRequest.getNewQuantity())
            );
        }

        if (!Boolean.TRUE.equals(newItem.getIsVehicleIssuable())) {
            throw new InvalidOperationException(
                String.format("Item %s is not issuable to vehicles", newItem.getName())
            );
        }
    }

    private VehicleIssue createVehicleIssue(VehicleIssueRequestDTO request, Long userId) {
        VehicleIssue issue = VehicleIssue.builder()
                .issueNumber(generateIssueNumber())
                .vehicleId(request.getVehicleId())
                .driverId(request.getDriverId())
                .tripId(request.getTripId())
                .issueDate(request.getIssueDate() != null ? request.getIssueDate() : LocalDateTime.now())
                .status(STATUS_ISSUED)
                .notes(request.getNotes())
                .createdBy(userId)
                .updatedBy(userId)
                .build();

        return vehicleIssueRepository.save(issue);
    }

    private VehicleIssueItem processIssueItem(VehicleIssue issue, VehicleIssueItemRequestDTO itemReq, Long userId) {
        InventoryItem item = findInventoryItemOrThrow(itemReq.getItemId());
        Long locationId = itemReq.getLocationId() != null ? itemReq.getLocationId() : item.getLocationId();
        VehicleIssueItem issueItem = VehicleIssueItem.builder()
                .issue(issue)
                .itemId(itemReq.getItemId())
                .locationId(locationId)
                .quantityIssued(itemReq.getQuantity())
                .quantityReturned(BigDecimal.ZERO)
                .conditionIssued(itemReq.getCondition())
                .notes(itemReq.getNotes())
                .isSwap(false)
                .build();

        vehicleIssueItemRepository.save(issueItem);

        inventoryLocationStockService.adjust(item.getId(), locationId, -itemReq.getQuantity().intValue());
        item.setQuantity((item.getQuantity() == null ? 0 : item.getQuantity()) - itemReq.getQuantity().intValue());
        inventoryItemRepository.save(item);

        StockMovement movement = StockMovement.builder()
                .itemId(itemReq.getItemId())
                .quantity(itemReq.getQuantity().intValue())
                .movementType("OUT")
                .reason("Vehicle Issue")
                .notes(String.format("Issued to vehicle: %d, Driver: %d, Trip: %d",
                    issue.getVehicleId(), issue.getDriverId(), issue.getTripId()))
                .referenceNumber(issue.getIssueNumber())
                .performedBy(String.valueOf(userId))
                .tripId(issue.getTripId())
                .locationId(locationId)
                .referenceType("VEHICLE_ISSUE")
                .requiresApproval(false)
                .approvalStatus("APPROVED")
                .build();

        stockMovementRepository.save(movement);

        return issueItem;
    }

    private void processReturnItem(VehicleIssueItem issueItem, ReturnItemRequestDTO returnReq,
                                   VehicleIssue issue, Long userId) {
        if (returnReq.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidOperationException("Return quantity must be greater than 0");
        }

        BigDecimal remainingOutstanding = issueItem.getQuantityIssued()
                .subtract(issueItem.getQuantityReturned());

        if (returnReq.getQuantity().compareTo(remainingOutstanding) > 0) {
            throw new InvalidOperationException(
                String.format("Cannot return more than outstanding quantity. Outstanding: %s, Requested: %s",
                    remainingOutstanding, returnReq.getQuantity())
            );
        }

        issueItem.setQuantityReturned(issueItem.getQuantityReturned().add(returnReq.getQuantity()));
        issueItem.setConditionReturned(returnReq.getCondition());
        issueItem.setUpdatedAt(LocalDateTime.now());
        vehicleIssueItemRepository.save(issueItem);

        InventoryItem item = findInventoryItemOrThrow(returnReq.getItemId());
        Long locationId = issueItem.getLocationId();
        inventoryLocationStockService.adjust(item.getId(), locationId, returnReq.getQuantity().intValue());
        item.setQuantity((item.getQuantity() == null ? 0 : item.getQuantity()) + returnReq.getQuantity().intValue());
        inventoryItemRepository.save(item);

        StockMovement movement = StockMovement.builder()
                .itemId(returnReq.getItemId())
                .quantity(returnReq.getQuantity().intValue())
                .movementType("IN")
                .reason("Vehicle Return")
                .notes(String.format("Returned from vehicle: %d, Condition: %s",
                    issue.getVehicleId(), returnReq.getCondition()))
                .referenceNumber(issue.getIssueNumber())
                .performedBy(String.valueOf(userId))
                .referenceType("VEHICLE_RETURN")
                .locationId(locationId)
                .requiresApproval(false)
                .approvalStatus("APPROVED")
                .build();

        stockMovementRepository.save(movement);
    }

    private VehicleIssueResponseDTO executeSwap(VehicleIssue oldIssue, VehicleIssueItem oldItem,
                                                SwapItemRequestDTO swapRequest, Long userId) {
        BigDecimal returnQuantity = swapRequest.getReturnQuantity() != null ?
                swapRequest.getReturnQuantity() : oldItem.getQuantityIssued();

        if (returnQuantity.compareTo(oldItem.getQuantityIssued()) > 0) {
            throw new InvalidOperationException(
                String.format("Return quantity (%s) cannot exceed issued quantity (%s)",
                    returnQuantity, oldItem.getQuantityIssued())
            );
        }

        oldItem.setQuantityReturned(oldItem.getQuantityReturned().add(returnQuantity));
        oldItem.setConditionReturned(swapRequest.getDamagedCondition());
        oldItem.setIsSwap(true);
        oldItem.setSwapReason(swapRequest.getDamagedCondition() +
            (swapRequest.getDamageNotes() != null ? ": " + swapRequest.getDamageNotes() : ""));
        oldItem.setUpdatedAt(LocalDateTime.now());
        vehicleIssueItemRepository.save(oldItem);

        InventoryItem inventoryItem = findInventoryItemOrThrow(swapRequest.getOldItemId());
        Long locationId = oldItem.getLocationId();
        inventoryLocationStockService.adjust(inventoryItem.getId(), locationId,
                returnQuantity.intValue());
        inventoryItem.setHoldCode(swapRequest.getDamagedCondition());
        inventoryItem.setHoldReason(swapRequest.getDamageNotes());
        inventoryItem.setHoldDate(LocalDateTime.now());
        inventoryItem.setHeldBy(String.valueOf(userId));
        inventoryItem.setQuantity((inventoryItem.getQuantity() == null ? 0 : inventoryItem.getQuantity())
                + returnQuantity.intValue());
        inventoryItemRepository.save(inventoryItem);

        StockMovement returnMovement = StockMovement.builder()
                .itemId(swapRequest.getOldItemId())
                .quantity(returnQuantity.intValue())
                .movementType("IN")
                .reason("Vehicle Swap Return - " + swapRequest.getDamagedCondition())
                .notes(String.format("Damaged item returned from vehicle. Hold code: %s, Notes: %s",
                    swapRequest.getDamagedCondition(),
                    swapRequest.getDamageNotes() != null ? swapRequest.getDamageNotes() : "N/A"))
                .referenceNumber(oldIssue.getIssueNumber())
                .performedBy(String.valueOf(userId))
                .referenceType("VEHICLE_SWAP_RETURN")
                .locationId(locationId)
                .requiresApproval(false)
                .approvalStatus("APPROVED")
                .build();
        stockMovementRepository.save(returnMovement);

        VehicleIssueRequestDTO newIssueRequest = buildSwapIssueRequest(oldIssue, swapRequest);
        VehicleIssueResponseDTO newIssue = issueItemsToVehicle(newIssueRequest, userId);

        oldItem.setSwapIssueId(newIssue.getId());
        vehicleIssueItemRepository.save(oldItem);

        log.info("✅ Vehicle swap completed: Old issue {} returned, New issue {} created",
            oldIssue.getId(), newIssue.getId());

        return newIssue;
    }

    private VehicleIssueRequestDTO buildSwapIssueRequest(VehicleIssue oldIssue, SwapItemRequestDTO swapRequest) {
        VehicleIssueRequestDTO request = new VehicleIssueRequestDTO();
        request.setVehicleId(oldIssue.getVehicleId());
        request.setDriverId(oldIssue.getDriverId());
        request.setTripId(oldIssue.getTripId());
        request.setIssueDate(LocalDateTime.now());
        request.setNotes(String.format("SWAP: Replacing damaged item. Original Issue: %s, Damage: %s",
            oldIssue.getIssueNumber(), swapRequest.getDamagedCondition()));

        VehicleIssueItemRequestDTO itemRequest = new VehicleIssueItemRequestDTO();
        itemRequest.setItemId(swapRequest.getNewItemId());
        itemRequest.setLocationId(swapRequest.getLocationId());
        itemRequest.setQuantity(BigDecimal.valueOf(swapRequest.getNewQuantity()));
        itemRequest.setCondition("NEW");
        itemRequest.setNotes(String.format("Swap replacement for %s", swapRequest.getDamagedCondition()));

        request.setItems(List.of(itemRequest));
        return request;
    }

    // ==================== Stock on Hand Methods ====================

    @Transactional(readOnly = true)
    public List<StockOnHandDTO> getStockOnHand(StockOnHandFilterDTO filter) {
        log.info("📊 Fetching stock on hand with filter: {}", filter);

        List<StockOnHandDTO> results = new ArrayList<>();

        List<VehicleIssue> activeIssues = vehicleIssueRepository.findByStatusNotIn(
            List.of(STATUS_RETURNED, STATUS_CANCELLED)
        );

        for (VehicleIssue issue : activeIssues) {
            List<VehicleIssueItem> items = vehicleIssueItemRepository.findByIssueId(issue.getId());

            for (VehicleIssueItem item : items) {
                BigDecimal outstanding = item.getQuantityIssued().subtract(item.getQuantityReturned());

                if (outstanding.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }

                String holderType;
                String holderName;
                String holderIdentifier;
                Long holderId;

                if (issue.getVehicleId() != null) {
                    holderType = "VEHICLE";
                    holderId = issue.getVehicleId();
                    holderIdentifier = getVehicleIdentifier(issue.getVehicleId());
                    holderName = getVehicleName(issue.getVehicleId());
                } else if (issue.getDriverId() != null) {
                    holderType = "DRIVER";
                    holderId = issue.getDriverId();
                    holderIdentifier = getDriverName(issue.getDriverId());
                    holderName = getDriverName(issue.getDriverId());
                } else {
                    continue;
                }

                if (filter.getHolderType() != null && !"ALL".equals(filter.getHolderType())
                    && !filter.getHolderType().equals(holderType)) {
                    continue;
                }

                if (filter.getHolderId() != null && !filter.getHolderId().equals(holderId)) {
                    continue;
                }

                if (filter.getItemId() != null && !filter.getItemId().equals(item.getItemId())) {
                    continue;
                }

                InventoryItem inventoryItem = inventoryItemRepository.findById(item.getItemId()).orElse(null);
                if (inventoryItem == null) continue;

                if (filter.getCategory() != null && !filter.getCategory().equals(inventoryItem.getCategory())) {
                    continue;
                }

                if (filter.getSearch() != null && !filter.getSearch().isEmpty()) {
                    String searchLower = filter.getSearch().toLowerCase();
                    boolean matches = inventoryItem.getName().toLowerCase().contains(searchLower) ||
                                     inventoryItem.getSku().toLowerCase().contains(searchLower) ||
                                     holderName.toLowerCase().contains(searchLower);
                    if (!matches) continue;
                }

                String status = determineStockStatus(inventoryItem);
                if (filter.getStatus() != null && !"ALL".equals(filter.getStatus())
                    && !filter.getStatus().equals(status)) {
                    continue;
                }

                StockOnHandDTO dto = StockOnHandDTO.builder()
                    .id(item.getId())
                    .itemId(item.getItemId())
                    .itemName(inventoryItem.getName())
                    .itemSku(inventoryItem.getSku())
                    .category(inventoryItem.getCategory())
                    .unitOfMeasure(inventoryItem.getUnitOfMeasure())
                    .holderType(holderType)
                    .holderId(holderId)
                    .holderName(holderName)
                    .holderIdentifier(holderIdentifier)
                    .quantityOnHand(inventoryItem.getQuantity())
                    .quantityIssued(item.getQuantityIssued().intValue())
                    .quantityReturned(item.getQuantityReturned().intValue())
                    .quantityOutstanding(outstanding.intValue())
                    .unitCost(inventoryItem.getUnitCost())
                    .totalValue(inventoryItem.getUnitCost() != null ?
                        inventoryItem.getUnitCost().multiply(BigDecimal.valueOf(outstanding.intValue())) :
                        BigDecimal.ZERO)
                    .status(status)
                    .isHeld(inventoryItem.getIsHeld())
                    .holdReason(inventoryItem.getHoldReason())
                    .condition(item.getConditionIssued())
                    .issueDate(issue.getIssueDate())
                    .expectedReturnDate(null)
                    .lastUpdated(issue.getUpdatedAt())
                    .notes(item.getNotes())
                    .build();

                results.add(dto);
            }
        }

        if (filter.getHolderType() == null || "ALL".equals(filter.getHolderType())
            || "LOCATION".equals(filter.getHolderType()) || "WAREHOUSE".equals(filter.getHolderType())) {

            List<InventoryItem> allItems = inventoryItemRepository.findAll();
            for (InventoryItem inventoryItem : allItems) {
                if (filter.getSearch() != null && !filter.getSearch().isEmpty()) {
                    String searchLower = filter.getSearch().toLowerCase();
                    boolean matches = inventoryItem.getName().toLowerCase().contains(searchLower) ||
                                     inventoryItem.getSku().toLowerCase().contains(searchLower);
                    if (!matches) continue;
                }

                if (filter.getCategory() != null && !filter.getCategory().equals(inventoryItem.getCategory())) {
                    continue;
                }

                String locationName = "Warehouse";
                if (inventoryItem.getLocationId() != null) {
                    Optional<InventoryLocation> location = inventoryLocationRepository.findById(
                        inventoryItem.getLocationId()
                    );
                    if (location.isPresent()) {
                        locationName = location.get().getName();
                    }
                }

                String status = determineStockStatus(inventoryItem);
                if (filter.getStatus() != null && !"ALL".equals(filter.getStatus())
                    && !filter.getStatus().equals(status)) {
                    continue;
                }

                if (inventoryItem.getQuantity() != null && inventoryItem.getQuantity() > 0) {
                    StockOnHandDTO dto = StockOnHandDTO.builder()
                        .id(inventoryItem.getId())
                        .itemId(inventoryItem.getId())
                        .itemName(inventoryItem.getName())
                        .itemSku(inventoryItem.getSku())
                        .category(inventoryItem.getCategory())
                        .unitOfMeasure(inventoryItem.getUnitOfMeasure())
                        .holderType("LOCATION")
                        .holderId(inventoryItem.getLocationId())
                        .holderName(locationName)
                        .holderIdentifier(locationName)
                        .quantityOnHand(inventoryItem.getQuantity())
                        .quantityIssued(0)
                        .quantityReturned(0)
                        .quantityOutstanding(0)
                        .unitCost(inventoryItem.getUnitCost())
                        .totalValue(inventoryItem.getUnitCost() != null ?
                            inventoryItem.getUnitCost().multiply(BigDecimal.valueOf(inventoryItem.getQuantity())) :
                            BigDecimal.ZERO)
                        .status(status)
                        .isHeld(inventoryItem.getIsHeld())
                        .holdReason(inventoryItem.getHoldReason())
                        .condition("AVAILABLE")
                        .issueDate(null)
                        .expectedReturnDate(null)
                        .lastUpdated(inventoryItem.getUpdatedAt())
                        .notes(inventoryItem.getNotes())
                        .build();

                    results.add(dto);
                }
            }
        }

        log.info("📊 Found {} stock on hand records", results.size());
        return results;
    }

    private String determineStockStatus(InventoryItem item) {
        if (item.getIsHeld() != null && item.getIsHeld()) {
            return "ON_HOLD";
        }
        if (item.getQuantity() == null || item.getQuantity() <= 0) {
            return "OUT_OF_STOCK";
        }
        if (item.getMinLevel() != null && item.getQuantity() <= item.getMinLevel()) {
            return "LOW_STOCK";
        }
        return "IN_STOCK";
    }

    private String getVehicleIdentifier(Long vehicleId) {
        return "Vehicle #" + vehicleId;
    }

    private String getVehicleName(Long vehicleId) {
        return "Vehicle #" + vehicleId;
    }

    private String getDriverName(Long driverId) {
        return "Driver #" + driverId;
    }

    private void validateReturnItems(List<ReturnItemRequestDTO> returns,
                                     Map<Long, VehicleIssueItem> issueItemMap,
                                     Long issueId) {
        if (returns == null || returns.isEmpty()) {
            throw new InvalidOperationException("At least one item must be returned");
        }

        Set<Long> validItemIds = issueItemMap.keySet();
        log.debug("🔍 Valid item IDs for issue {}: {}", issueId, validItemIds);

        List<Long> invalidItems = new ArrayList<>();
        List<String> invalidItemDetails = new ArrayList<>();

        for (ReturnItemRequestDTO returnReq : returns) {
            if (returnReq.getItemId() == null) {
                throw new InvalidOperationException("Item ID cannot be null");
            }
            if (!validItemIds.contains(returnReq.getItemId())) {
                invalidItems.add(returnReq.getItemId());
                String itemName = "Unknown";
                try {
                    InventoryItem item = inventoryItemRepository.findById(returnReq.getItemId()).orElse(null);
                    if (item != null) {
                        itemName = item.getName();
                    }
                } catch (Exception e) {
                    // Ignore
                }
                invalidItemDetails.add(String.format("Item %d (%s)", returnReq.getItemId(), itemName));
            }
        }

        if (!invalidItems.isEmpty()) {
            String errorMessage = String.format(
                "The following items are not associated with vehicle issue %d: %s. Valid items: %s",
                issueId,
                String.join(", ", invalidItemDetails),
                validItemIds.stream()
                    .map(id -> {
                        try {
                            InventoryItem item = inventoryItemRepository.findById(id).orElse(null);
                            return item != null ? id + " (" + item.getName() + ")" : String.valueOf(id);
                        } catch (Exception e) {
                            return String.valueOf(id);
                        }
                    })
                    .collect(Collectors.joining(", "))
            );
            log.error("❌ Validation failed: {}", errorMessage);
            throw new EntityNotFoundException(errorMessage);
        }
    }

    private void updateIssueStatus(VehicleIssue issue) {
        List<VehicleIssueItem> items = vehicleIssueItemRepository.findByIssueId(issue.getId());

        if (items.isEmpty()) {
            issue.setStatus(STATUS_CANCELLED);
        } else {
            boolean allReturned = items.stream()
                    .allMatch(item -> item.getQuantityReturned().compareTo(item.getQuantityIssued()) >= 0);
            boolean anyReturned = items.stream()
                    .anyMatch(item -> item.getQuantityReturned().compareTo(BigDecimal.ZERO) > 0);

            if (allReturned) {
                issue.setStatus(STATUS_RETURNED);
            } else if (anyReturned) {
                issue.setStatus(STATUS_PARTIALLY_RETURNED);
            } else {
                issue.setStatus(STATUS_ISSUED);
            }
        }

        issue.setUpdatedAt(LocalDateTime.now());
        vehicleIssueRepository.save(issue);
    }

    private BigDecimal calculateReturnPercentage(List<VehicleIssueItem> items) {
        if (items.isEmpty()) {
            return BigDecimal.ZERO;
        }

        BigDecimal totalIssued = items.stream()
                .map(VehicleIssueItem::getQuantityIssued)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal totalReturned = items.stream()
                .map(VehicleIssueItem::getQuantityReturned)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (totalIssued.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO;
        }

        return totalReturned.divide(totalIssued, 2, BigDecimal.ROUND_HALF_UP)
                .multiply(BigDecimal.valueOf(100));
    }

    private String generateIssueNumber() {
        String timestamp = String.valueOf(System.currentTimeMillis()).substring(5);
        return ISSUE_NUMBER_PREFIX + timestamp;
    }

    private VehicleIssue getIssueOrThrow(Long issueId) {
        return vehicleIssueRepository.findById(issueId)
                .orElseThrow(() -> new EntityNotFoundException("Vehicle issue not found: " + issueId));
    }

    private VehicleIssueItem getIssueItemOrThrow(Long issueId, Long itemId) {
        return vehicleIssueItemRepository
                .findByIssueIdAndItemId(issueId, itemId)
                .orElseThrow(() -> new EntityNotFoundException(
                    String.format("Item %d not found in vehicle issue %d", itemId, issueId)
                ));
    }

    private InventoryItem findInventoryItemOrThrow(Long itemId) {
        return inventoryItemRepository.findByIdForUpdate(itemId)
                .orElseThrow(() -> new EntityNotFoundException("Inventory item not found: " + itemId));
    }

    private VehicleIssueResponseDTO mapToResponseDTO(VehicleIssue issue) {
        if (issue == null) {
            return null;
        }

        List<VehicleIssueItem> items = vehicleIssueItemRepository.findByIssueId(issue.getId());

        List<VehicleIssueItemResponseDTO> itemDTOs = items.stream()
                .map(this::mapItemToResponseDTO)
                .collect(Collectors.toList());

        return VehicleIssueResponseDTO.builder()
                .id(issue.getId())
                .issueNumber(issue.getIssueNumber())
                .vehicleId(issue.getVehicleId())
                .driverId(issue.getDriverId())
                .tripId(issue.getTripId())
                .issueDate(issue.getIssueDate())
                .status(issue.getStatus())
                .notes(issue.getNotes())
                .items(itemDTOs)
                .createdAt(issue.getCreatedAt())
                .updatedAt(issue.getUpdatedAt())
                .build();
    }

    private VehicleIssueItemResponseDTO mapItemToResponseDTO(VehicleIssueItem item) {
        InventoryItem inventoryItem = inventoryItemRepository.findById(item.getItemId()).orElse(null);

        return VehicleIssueItemResponseDTO.builder()
                .id(item.getId())
                .itemId(item.getItemId())
                .locationId(item.getLocationId())
                .itemName(inventoryItem != null ? inventoryItem.getName() : "Unknown")
                .itemCategory(inventoryItem != null ? inventoryItem.getCategory() : null)
                .quantityIssued(item.getQuantityIssued())
                .quantityReturned(item.getQuantityReturned())
                .quantityOutstanding(item.getQuantityIssued().subtract(item.getQuantityReturned()))
                .conditionIssued(item.getConditionIssued())
                .conditionReturned(item.getConditionReturned())
                .isSwap(item.getIsSwap())
                .swapReason(item.getSwapReason())
                .swapIssueId(item.getSwapIssueId())
                .notes(item.getNotes())
                .build();
    }
}
