package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.StockMovementRequestDTO;
import com.pgsa.trailers.dto.StockMovementResponseDTO;
import com.pgsa.trailers.entity.inventory.InventoryItem;
import com.pgsa.trailers.entity.inventory.StockMovement;
import com.pgsa.trailers.entity.InsufficientStockException;
import com.pgsa.trailers.repository.InventoryItemRepository;
import com.pgsa.trailers.repository.InventoryLocationRepository;
import com.pgsa.trailers.repository.StockMovementRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class StockMovementService {

    // ====== EXPLICIT LOGGER (since @Slf4j may not work) ======
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(StockMovementService.class);

    private final StockMovementRepository stockMovementRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryLocationRepository inventoryLocationRepository;
    private final InventoryLocationStockService inventoryLocationStockService;

    /**
     * Record a new stock movement with validation
     */
    public StockMovementResponseDTO recordMovement(StockMovementRequestDTO request) {
        log.info("Recording stock movement for item: {}, type: {}, quantity: {}", 
                request.getItemId(), request.getMovementType(), request.getQuantity());

        // Validate item exists
        InventoryItem item = inventoryItemRepository.findById(request.getItemId())
                .orElseThrow(() -> new RuntimeException("Inventory item not found with ID: " + request.getItemId()));

        log.info("Current stock for item {}: {} {}", item.getName(), item.getQuantity(), item.getUnitOfMeasure());

        // Validate movement type
        if (request.getMovementType() == null || !request.getMovementType().matches("IN|OUT|ADJUSTMENT")) {
            throw new RuntimeException("Invalid movement type. Use IN, OUT, or ADJUSTMENT");
        }
        if (request.getQuantity() == null || request.getQuantity() <= 0) {
            throw new IllegalArgumentException("Movement quantity must be greater than zero");
        }
        Long locationId = request.getLocationId() != null ? request.getLocationId() : item.getLocationId();
        if (locationId != null) {
            inventoryLocationStockService.validateLocation(locationId);
        }

        // =============================================
        // STOCK VALIDATION FOR OUT MOVEMENTS
        // =============================================
        if ("OUT".equals(request.getMovementType())) {
            int currentQuantity = locationId == null
                    ? (item.getQuantity() != null ? item.getQuantity() : 0)
                    : inventoryLocationStockService.getBalance(item.getId(), locationId);
            int requestedQuantity = request.getQuantity();
            
            // Check if there's enough stock
            if (currentQuantity < requestedQuantity) {
                throw new InsufficientStockException(
                    "Insufficient stock for item: " + item.getName() + 
                    ". Available: " + currentQuantity + 
                    ", Requested: " + requestedQuantity + 
                    ". Please reduce the quantity or add stock first.",
                    item.getId(),
                    item.getName(),
                    currentQuantity,
                    requestedQuantity
                );
            }
            
            // Check if stock will be critically low (warning)
            if (item.getMinLevel() != null) {
                int remainingAfter = currentQuantity - requestedQuantity;
                if (remainingAfter <= item.getMinLevel()) {
                    log.warn("⚠️ Stock will fall below minimum level for item: {} after this movement. " +
                             "Current: {}, Requested: {}, Remaining: {}, Min Level: {}", 
                             item.getName(), currentQuantity, requestedQuantity, remainingAfter, item.getMinLevel());
                }
                if (remainingAfter <= 0) {
                    log.warn("🔥 Item {} will be OUT OF STOCK after this movement!", item.getName());
                }
            }
        }

        // =============================================
        // Determine if approval is required
        // =============================================
        // Check if the movement is already approved (from the popup)
        boolean isApproved = request.getApprovalStatus() != null && 
                             "APPROVED".equalsIgnoreCase(request.getApprovalStatus());
        
        boolean requiresApproval = request.getRequiresApproval() != null ? request.getRequiresApproval() : false;
        
        // Stock OUT and ADJUSTMENT always require approval (unless already approved)
        if (!isApproved && ("OUT".equals(request.getMovementType()) || "ADJUSTMENT".equals(request.getMovementType()))) {
            requiresApproval = true;
        }
        
        // Stock IN requires approval if no reference number provided (unless already approved)
        if (!isApproved && "IN".equals(request.getMovementType()) && 
            (request.getReferenceNumber() == null || request.getReferenceNumber().isEmpty())) {
            requiresApproval = true;
        }

        // Generate internal reference number if not provided
        String referenceNumber = request.getReferenceNumber();
        if (referenceNumber == null || referenceNumber.isEmpty()) {
            referenceNumber = generateReferenceNumber(request.getMovementType());
        }

        // Create movement record
        StockMovement movement = StockMovement.builder()
                .itemId(request.getItemId())
                .quantity(request.getQuantity())
                .movementType(request.getMovementType())
                .reason(request.getReason())
                .notes(request.getNotes())
                .referenceNumber(referenceNumber)
                .referenceType(request.getReferenceType())
                .performedBy(request.getPerformedBy())
                .tripId(request.getTripId())
                .fuelSlipId(request.getFuelSlipId())
                .locationId(locationId)
                .requiresApproval(requiresApproval)
                .approvalStatus(isApproved ? "APPROVED" : "PENDING")
                .build();

        // If already approved, set approval details
        if (isApproved) {
            movement.setApprovedBy(request.getApprovedBy() != null ? request.getApprovedBy() : "System");
            movement.setApprovedAt(LocalDateTime.now());
            movement.setApprovalNotes(request.getApprovalNotes());
        }

        StockMovement saved = stockMovementRepository.save(movement);
        log.info("✅ Recorded stock movement for item {}: {} {} units, Reference: {}, Approval: {}", 
                request.getItemId(), request.getMovementType(), request.getQuantity(), 
                referenceNumber, movement.getApprovalStatus());

        // =============================================
        // CRITICAL FIX: Update inventory if approved immediately
        // =============================================
        if (isApproved) {
            log.info("Movement approved immediately, updating inventory...");
            try {
                updateInventoryQuantity(movement);
                log.info("✅ Inventory updated successfully for item: {}", item.getName());
            } catch (Exception e) {
                log.error("❌ Failed to update inventory: {}", e.getMessage());
                throw e;
            }
        }

        return mapToResponseDTO(saved);
    }

    /**
     * Get all movements with pagination
     */
    @Transactional(readOnly = true)
    public Page<StockMovementResponseDTO> getAllMovements(Pageable pageable) {
        log.info("Fetching all stock movements with pagination");
        return stockMovementRepository.findAll(pageable)
                .map(this::mapToResponseDTO);
    }

    /**
     * Get movement by ID
     */
    @Transactional(readOnly = true)
    public StockMovementResponseDTO getMovementById(Long id) {
        log.info("Fetching stock movement with ID: {}", id);
        StockMovement movement = stockMovementRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Stock movement not found with ID: " + id));
        return mapToResponseDTO(movement);
    }

    /**
     * Get movements by item with pagination
     */
    @Transactional(readOnly = true)
    public Page<StockMovementResponseDTO> getMovementsByItem(Long itemId, Pageable pageable) {
        log.info("Fetching movements for item ID: {}", itemId);
        return stockMovementRepository.findByItemId(itemId, pageable)
                .map(this::mapToResponseDTO);
    }

    /**
     * Get movements by trip
     */
    @Transactional(readOnly = true)
    public List<StockMovementResponseDTO> getMovementsByTrip(Long tripId) {
        log.info("Fetching movements for trip ID: {}", tripId);
        return stockMovementRepository.findByTripId(tripId)
                .stream()
                .map(this::mapToResponseDTO)
                .collect(Collectors.toList());
    }

    /**
     * Get movements by fuel slip
     */
    @Transactional(readOnly = true)
    public List<StockMovementResponseDTO> getMovementsByFuelSlip(Long fuelSlipId) {
        log.info("Fetching movements for fuel slip ID: {}", fuelSlipId);
        return stockMovementRepository.findByFuelSlipId(fuelSlipId)
                .stream()
                .map(this::mapToResponseDTO)
                .collect(Collectors.toList());
    }

    /**
     * Get movements by date range
     */
    @Transactional(readOnly = true)
    public List<StockMovementResponseDTO> getMovementsByDateRange(LocalDateTime startDate, LocalDateTime endDate) {
        log.info("Fetching movements from {} to {}", startDate, endDate);
        return stockMovementRepository.findByDateRange(startDate, endDate)
                .stream()
                .map(this::mapToResponseDTO)
                .collect(Collectors.toList());
    }

    /**
     * Get pending approvals
     */
    @Transactional(readOnly = true)
    public List<StockMovementResponseDTO> getPendingApprovals() {
        log.info("Fetching pending approvals");
        return stockMovementRepository.findByApprovalStatus("PENDING")
                .stream()
                .map(this::mapToResponseDTO)
                .collect(Collectors.toList());
    }

    /**
     * Approve a movement - updates inventory
     */
    @Transactional
    public StockMovementResponseDTO approveMovement(Long id, String approvedBy, String notes) {
        log.info("Approving movement with ID: {} by {}", id, approvedBy);
        
        StockMovement movement = stockMovementRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Stock movement not found with ID: " + id));
        
        if (!"PENDING".equals(movement.getApprovalStatus())) {
            throw new RuntimeException("Movement is not in pending status. Current status: " + movement.getApprovalStatus());
        }
        
        // For OUT movements, check stock again before approving
        if ("OUT".equals(movement.getMovementType())) {
            InventoryItem item = inventoryItemRepository.findById(movement.getItemId())
                    .orElseThrow(() -> new RuntimeException("Item not found"));
            
            int currentQuantity = movement.getLocationId() == null
                    ? (item.getQuantity() != null ? item.getQuantity() : 0)
                    : inventoryLocationStockService.getBalance(item.getId(), movement.getLocationId());
            if (currentQuantity < movement.getQuantity()) {
                throw new InsufficientStockException(
                    "Cannot approve: Insufficient stock for " + item.getName() + 
                    ". Available: " + currentQuantity + 
                    ", Requested: " + movement.getQuantity() +
                    ". Stock may have been consumed while waiting for approval."
                );
            }
        }
        
        movement.setApprovalStatus("APPROVED");
        movement.setApprovedBy(approvedBy);
        movement.setApprovedAt(LocalDateTime.now());
        movement.setApprovalNotes(notes);
        
        // Update inventory quantity when approved
        updateInventoryQuantity(movement);
        
        StockMovement updated = stockMovementRepository.save(movement);
        log.info("✅ Movement {} approved by: {} - Inventory updated", id, approvedBy);
        return mapToResponseDTO(updated);
    }

    /**
     * Reject a movement
     */
    @Transactional
    public StockMovementResponseDTO rejectMovement(Long id, String rejectedBy, String reason) {
        log.info("Rejecting movement with ID: {} by {}", id, rejectedBy);
        
        StockMovement movement = stockMovementRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Stock movement not found with ID: " + id));
        
        if (!"PENDING".equals(movement.getApprovalStatus())) {
            throw new RuntimeException("Movement is not in pending status. Current status: " + movement.getApprovalStatus());
        }
        
        movement.setApprovalStatus("REJECTED");
        movement.setRejectedBy(rejectedBy);
        movement.setRejectedAt(LocalDateTime.now());
        movement.setRejectionReason(reason);
        
        StockMovement updated = stockMovementRepository.save(movement);
        log.info("❌ Movement {} rejected by: {}, reason: {}", id, rejectedBy, reason);
        return mapToResponseDTO(updated);
    }

    /**
     * Get movement statistics
     */
    @Transactional(readOnly = true)
    public Map<String, Object> getMovementStats(String startDate, String endDate) {
        log.info("Fetching movement statistics");
        
        Map<String, Object> stats = new HashMap<>();
        stats.put("totalMovements", stockMovementRepository.count());
        stats.put("pendingApprovals", stockMovementRepository.countByApprovalStatus("PENDING"));
        stats.put("approvedMovements", stockMovementRepository.countByApprovalStatus("APPROVED"));
        stats.put("rejectedMovements", stockMovementRepository.countByApprovalStatus("REJECTED"));
        
        // Get counts by movement type
        stats.put("stockIn", stockMovementRepository.countByMovementType("IN"));
        stats.put("stockOut", stockMovementRepository.countByMovementType("OUT"));
        stats.put("adjustments", stockMovementRepository.countByMovementType("ADJUSTMENT"));
        
        // Get total quantities by type
        stats.put("totalInQuantity", getTotalQuantityByType("IN"));
        stats.put("totalOutQuantity", getTotalQuantityByType("OUT"));
        
        return stats;
    }

    /**
     * Check if item has sufficient stock
     */
    @Transactional(readOnly = true)
    public boolean hasSufficientStock(Long itemId, int requestedQuantity) {
        InventoryItem item = inventoryItemRepository.findById(itemId)
                .orElseThrow(() -> new RuntimeException("Item not found"));
        int available = item.getQuantity() != null ? item.getQuantity() : 0;
        return available >= requestedQuantity;
    }

    /**
     * Get current stock level for an item
     */
    @Transactional(readOnly = true)
    public int getCurrentStock(Long itemId) {
        InventoryItem item = inventoryItemRepository.findById(itemId)
                .orElseThrow(() -> new RuntimeException("Item not found"));
        return item.getQuantity() != null ? item.getQuantity() : 0;
    }

    @Transactional
    public StockMovementResponseDTO transferStock(StockMovementRequestDTO request) {
        if (request.getItemId() == null || request.getQuantity() == null) {
            throw new IllegalArgumentException("Item and quantity are required for a stock transfer");
        }
        InventoryItem item = inventoryItemRepository.findByIdForUpdate(request.getItemId())
                .orElseThrow(() -> new RuntimeException("Inventory item not found with ID: " + request.getItemId()));
        inventoryLocationStockService.transfer(item.getId(), request.getSourceLocationId(),
                request.getDestinationLocationId(), request.getQuantity());

        String referenceNumber = request.getReferenceNumber();
        if (referenceNumber == null || referenceNumber.isBlank()) {
            referenceNumber = "TRF-" + System.currentTimeMillis();
        }
        StockMovement movement = StockMovement.builder()
                .itemId(item.getId())
                .quantity(request.getQuantity())
                .movementType("TRANSFER")
                .reason(request.getReason())
                .notes(request.getNotes())
                .referenceNumber(referenceNumber)
                .referenceType("TRANSFER")
                .performedBy(request.getPerformedBy())
                .sourceLocationId(request.getSourceLocationId())
                .destinationLocationId(request.getDestinationLocationId())
                .requiresApproval(false)
                .approvalStatus("APPROVED")
                .approvedBy(request.getPerformedBy())
                .approvedAt(LocalDateTime.now())
                .build();
        return mapToResponseDTO(stockMovementRepository.save(movement));
    }

    /**
     * Update inventory quantity based on movement
     */
    private void updateInventoryQuantity(StockMovement movement) {
        InventoryItem item = inventoryItemRepository.findByIdForUpdate(movement.getItemId())
                .orElseThrow(() -> new RuntimeException("Item not found with ID: " + movement.getItemId()));
        
        int currentQuantity = item.getQuantity() != null ? item.getQuantity() : 0;
        int newQuantity;
        
        switch (movement.getMovementType()) {
            case "IN":
                newQuantity = currentQuantity + movement.getQuantity();
                inventoryLocationStockService.adjust(item.getId(), movement.getLocationId(), movement.getQuantity());
                log.info("Adding {} units to item {}. Current: {}, New: {}", 
                        movement.getQuantity(), item.getName(), currentQuantity, newQuantity);
                break;
            case "OUT":
                if (currentQuantity < movement.getQuantity()) {
                    throw new InsufficientStockException(
                        "Insufficient stock for " + item.getName() + 
                        ". Available: " + currentQuantity + 
                        ", Requested: " + movement.getQuantity()
                    );
                }
                newQuantity = currentQuantity - movement.getQuantity();
                inventoryLocationStockService.adjust(item.getId(), movement.getLocationId(), -movement.getQuantity());
                log.info("Removing {} units from item {}. Current: {}, New: {}", 
                        movement.getQuantity(), item.getName(), currentQuantity, newQuantity);
                
                // Check if stock is now below minimum
                if (item.getMinLevel() != null && newQuantity <= item.getMinLevel()) {
                    log.warn("⚠️ Stock for item {} is now at {} (Min: {})", 
                            item.getName(), newQuantity, item.getMinLevel());
                }
                if (newQuantity <= 0) {
                    log.warn("🔥 Item {} is now OUT OF STOCK!", item.getName());
                }
                break;
            case "ADJUSTMENT":
                if (movement.getLocationId() == null) {
                    newQuantity = movement.getQuantity();
                } else {
                    int currentLocationQuantity = inventoryLocationStockService.getBalance(
                            item.getId(), movement.getLocationId());
                    int quantityDelta = movement.getQuantity() - currentLocationQuantity;
                    inventoryLocationStockService.adjust(item.getId(), movement.getLocationId(), quantityDelta);
                    newQuantity = currentQuantity + quantityDelta;
                }
                log.info("Adjusting item {} quantity to: {}", item.getName(), newQuantity);
                break;
            default:
                throw new RuntimeException("Invalid movement type: " + movement.getMovementType());
        }
        
        item.setQuantity(newQuantity);
        inventoryItemRepository.save(item);
        log.info("✅ Updated quantity for item {} to: {}", item.getId(), newQuantity);
    }

    /**
     * Generate a reference number
     */
    private String generateReferenceNumber(String type) {
        String prefix = "IN".equals(type) ? "IN" : 
                        "OUT".equals(type) ? "OUT" : "ADJ";
        return prefix + "-" + System.currentTimeMillis();
    }

    /**
     * Get total quantity by movement type
     */
    private int getTotalQuantityByType(String type) {
        Integer total = stockMovementRepository.sumQuantityByMovementType(type);
        return total != null ? total : 0;
    }

    /**
     * Map entity to response DTO
     */
    private StockMovementResponseDTO mapToResponseDTO(StockMovement movement) {
        // Get item name
        String itemName = null;
        Optional<InventoryItem> optionalItem = inventoryItemRepository.findById(movement.getItemId());
        if (optionalItem.isPresent()) {
            itemName = optionalItem.get().getName();
        }

        return StockMovementResponseDTO.builder()
                .id(movement.getId())
                .itemId(movement.getItemId())
                .itemName(itemName)
                .quantity(movement.getQuantity())
                .movementType(movement.getMovementType())
                .reason(movement.getReason())
                .notes(movement.getNotes())
                .referenceNumber(movement.getReferenceNumber())
                .referenceType(movement.getReferenceType())
                .performedBy(movement.getPerformedBy())
                .createdAt(movement.getCreatedAt())
                .tripId(movement.getTripId())
                .fuelSlipId(movement.getFuelSlipId())
                .locationId(movement.getLocationId())
                .locationName(locationName(movement.getLocationId()))
                .sourceLocationId(movement.getSourceLocationId())
                .sourceLocationName(locationName(movement.getSourceLocationId()))
                .destinationLocationId(movement.getDestinationLocationId())
                .destinationLocationName(locationName(movement.getDestinationLocationId()))
                .requiresApproval(movement.getRequiresApproval())
                .approvalStatus(movement.getApprovalStatus())
                .approvedBy(movement.getApprovedBy())
                .approvedAt(movement.getApprovedAt())
                .approvalNotes(movement.getApprovalNotes())
                .rejectedBy(movement.getRejectedBy())
                .rejectedAt(movement.getRejectedAt())
                .rejectionReason(movement.getRejectionReason())
                .build();
    }

    private String locationName(Long locationId) {
        return locationId == null ? null : inventoryLocationRepository.findById(locationId)
                .map(location -> location.getName())
                .orElse(null);
    }
}
