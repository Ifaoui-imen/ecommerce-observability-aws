package com.ai.ecommerce.notificationservice.sqs;

import com.ai.ecommerce.notificationservice.config.EmfMetrics;
import com.amazonaws.xray.AWSXRay;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.awspring.cloud.sqs.annotation.SqsListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import static net.logstash.logback.argument.StructuredArguments.kv;

/**
 * Lit notification-queue, alimentée par deux règles EventBridge :
 *  - order-created-rule  -> OrderCreated
 *  - payment-result-rule -> PaymentCompleted / PaymentFailed
 * Chaque message est traité dans un segment X-Ray rattaché à la trace de la commande,
 * et produit des métriques EMF (traitement SQS + NotificationsSent par Type).
 */
@Component
public class NotificationSqsListener {

    private static final Logger logger = LoggerFactory.getLogger(NotificationSqsListener.class);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SqsTracing sqsTracing;
    private final EmfMetrics metrics;

    public NotificationSqsListener(SqsTracing sqsTracing, EmfMetrics metrics) {
        this.sqsTracing = sqsTracing;
        this.metrics = metrics;
    }

    @SqsListener("${app.sqs.queue-name:notification-queue}")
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

        String orderId = detail.path("orderId").asText();
        AWSXRay.getCurrentSegmentOptional()
                .ifPresent(segment -> segment.putAnnotation("orderId", orderId));

        // Type de notification : valeur COURTE et STABLE -> utilisable comme dimension
        String type;
        switch (detailType) {
            case "OrderCreated" -> {
                type = "ORDER_RECEIVED";
                logger.info("Sending notification {} {} {} {} {}",
                        kv("type", type),
                        kv("userId", detail.path("userId").asText()),
                        kv("orderId", orderId),
                        kv("amount", detail.path("totalAmount").asDouble()),
                        kv("eventId", eventId));
            }
            case "PaymentCompleted" -> {
                type = "PAYMENT_SUCCESS";
                logger.info("Sending notification {} {} {} {} {}",
                        kv("type", type),
                        kv("userId", detail.path("userId").asText()),
                        kv("orderId", orderId),
                        kv("amount", detail.path("amount").asDouble()),
                        kv("eventId", eventId));
            }
            case "PaymentFailed" -> {
                type = "PAYMENT_FAILED";
                logger.warn("Sending notification {} {} {} {} {} {}",
                        kv("type", type),
                        kv("userId", detail.path("userId").asText()),
                        kv("orderId", orderId),
                        kv("amount", detail.path("amount").asDouble()),
                        kv("reason", detail.path("reason").asText("unknown")),
                        kv("eventId", eventId));
            }
            default -> {
                logger.warn("Ignored event on notification-queue {} {}",
                        kv("eventType", detailType), kv("eventId", eventId));
                return;
            }
        }

        // Métrique métier : NotificationsSent, dimension Type (3 valeurs possibles)
        metrics.count("NotificationsSent", "Type", type);
    }
}