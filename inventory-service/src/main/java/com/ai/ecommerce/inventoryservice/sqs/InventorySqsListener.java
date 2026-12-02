package com.ai.ecommerce.inventoryservice.sqs;

import com.ai.ecommerce.inventoryservice.config.EmfMetrics;
import com.ai.ecommerce.inventoryservice.entity.InventoryItem;
import com.ai.ecommerce.inventoryservice.entity.StockReservation;
import com.ai.ecommerce.inventoryservice.repository.InventoryRepository;
import com.ai.ecommerce.inventoryservice.repository.StockReservationRepository;
import com.amazonaws.xray.AWSXRay;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.awspring.cloud.sqs.annotation.SqsListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static net.logstash.logback.argument.StructuredArguments.kv;

/**
 * Lit inventory-queue (deux règles EventBridge) :
 *  - OrderCreated     -> réserve le stock
 *  - PaymentCompleted -> confirme la réservation
 *  - PaymentFailed    -> libère la réservation et remet le stock (compensation, pattern Saga)
 * Chaque message est traité dans un segment X-Ray rattaché à la trace de la commande,
 * et produit des métriques EMF (traitement SQS + métier).
 */
@Component
public class InventorySqsListener {

    private static final Logger logger = LoggerFactory.getLogger(InventorySqsListener.class);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final InventoryRepository inventoryRepository;
    private final StockReservationRepository reservationRepository;
    private final SqsTracing sqsTracing;
    private final EmfMetrics metrics;

    // Les QUATRE dépendances sont reçues ET affectées
    public InventorySqsListener(InventoryRepository inventoryRepository,
                                StockReservationRepository reservationRepository,
                                SqsTracing sqsTracing,
                                EmfMetrics metrics) {
        this.inventoryRepository = inventoryRepository;
        this.reservationRepository = reservationRepository;
        this.sqsTracing = sqsTracing;
        this.metrics = metrics;
    }

    @SqsListener("${app.sqs.queue-name:inventory-queue}")
    @Transactional
    public void onMessage(String message,
                          @Header(name = "Sqs_Msa_AWSTraceHeader", required = false) String awsTraceHeader)
            throws Exception {

        JsonNode envelope = objectMapper.readTree(message);
        String detailType = envelope.path("detail-type").asText();
        String eventId = envelope.path("id").asText();
        JsonNode detail = envelope.path("detail");

        sqsTracing.inSegment(awsTraceHeader, detail, detailType,
                () -> handle(detailType, eventId, detail));
    }

    private void handle(String detailType, String eventId, JsonNode detail) {
        long orderId = detail.path("orderId").asLong();
        AWSXRay.getCurrentSegmentOptional()
                .ifPresent(segment -> segment.putAnnotation("orderId", orderId));

        switch (detailType) {
            case "OrderCreated"     -> reserveStock(orderId, detail.path("items"), eventId);
            case "PaymentCompleted" -> confirmReservation(orderId, eventId);
            case "PaymentFailed"    -> releaseReservation(orderId, eventId);
            default -> logger.warn("Ignored event on inventory-queue {} {}",
                    kv("eventType", detailType), kv("eventId", eventId));
        }
    }

    /** OrderCreated : décrémente le stock et mémorise la réservation */
    private void reserveStock(long orderId, JsonNode items, String eventId) {

        // Idempotence : SQS peut livrer le même message deux fois
        if (reservationRepository.existsByOrderId(orderId)) {
            logger.warn("Duplicate OrderCreated ignored {} {}", kv("orderId", orderId), kv("eventId", eventId));
            metrics.count("DuplicateEventsIgnored");
            return;
        }

        for (JsonNode item : items) {
            long productId = item.path("productId").asLong();
            int requested = item.path("quantity").asInt();

            Optional<InventoryItem> stockOpt = inventoryRepository.findByProductId(productId);
            if (stockOpt.isEmpty()) {
                logger.warn("STOCK_UNKNOWN_PRODUCT {} {} {}",
                        kv("orderId", orderId), kv("productId", productId), kv("eventId", eventId));
                metrics.count("StockUnknownProduct");
                continue;
            }

            InventoryItem stock = stockOpt.get();
            int available = stock.getQuantity() != null ? stock.getQuantity() : 0;
            if (available < requested) {
                logger.warn("INSUFFICIENT_STOCK {} {} {} {} {}",
                        kv("orderId", orderId), kv("productId", productId),
                        kv("available", available), kv("requested", requested), kv("eventId", eventId));
                metrics.count("InsufficientStock");
                continue;
            }

            stock.setQuantity(available - requested);
            stock.setLastUpdated(LocalDateTime.now());
            inventoryRepository.save(stock);
            reservationRepository.save(new StockReservation(orderId, productId, requested));
            metrics.count("StockReserved");

            logger.info("Stock reserved {} {} {} {} {}",
                    kv("orderId", orderId), kv("productId", productId),
                    kv("quantity", requested), kv("remaining", stock.getQuantity()), kv("eventId", eventId));
        }
    }

    /** PaymentCompleted : la réservation devient définitive */
    private void confirmReservation(long orderId, String eventId) {
        List<StockReservation> reservations =
                reservationRepository.findByOrderIdAndStatus(orderId, StockReservation.RESERVED);

        for (StockReservation r : reservations) {
            r.setStatus(StockReservation.CONFIRMED);
            reservationRepository.save(r);
            metrics.count("StockConfirmed");
        }
        logger.info("Stock reservation confirmed {} {} {}",
                kv("orderId", orderId), kv("lines", reservations.size()), kv("eventId", eventId));
    }

    /** PaymentFailed : compensation -> on remet le stock */
    private void releaseReservation(long orderId, String eventId) {
        List<StockReservation> reservations =
                reservationRepository.findByOrderIdAndStatus(orderId, StockReservation.RESERVED);

        for (StockReservation r : reservations) {
            inventoryRepository.findByProductId(r.getProductId()).ifPresent(stock -> {
                stock.setQuantity(stock.getQuantity() + r.getQuantity());
                stock.setLastUpdated(LocalDateTime.now());
                inventoryRepository.save(stock);
                logger.info("Stock released {} {} {} {} {}",
                        kv("orderId", orderId), kv("productId", r.getProductId()),
                        kv("quantity", r.getQuantity()), kv("newStock", stock.getQuantity()), kv("eventId", eventId));
            });
            r.setStatus(StockReservation.RELEASED);
            reservationRepository.save(r);
            metrics.count("StockReleased");
        }

        if (reservations.isEmpty()) {
            logger.info("Nothing to release {} {}", kv("orderId", orderId), kv("eventId", eventId));
        }
    }
}