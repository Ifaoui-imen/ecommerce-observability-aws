package com.ai.ecommerce.cartservice.sqs;

import com.ai.ecommerce.cartservice.config.EmfMetrics;
import com.ai.ecommerce.cartservice.repository.CartRepository;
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
 * Lit la file cart-queue, alimentée par la règle EventBridge order-created-rule.
 * À chaque commande créée, on vide le panier de l'utilisateur.
 * Le traitement s'exécute dans un segment X-Ray rattaché à la trace de la commande
 * et produit des métriques EMF (traitement SQS + CartCleared).
 */
@Component
public class OrderCreatedSqsListener {

    private static final Logger logger = LoggerFactory.getLogger(OrderCreatedSqsListener.class);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final CartRepository cartRepository;
    private final SqsTracing sqsTracing;
    private final EmfMetrics metrics;

    public OrderCreatedSqsListener(CartRepository cartRepository, SqsTracing sqsTracing, EmfMetrics metrics) {
        this.cartRepository = cartRepository;
        this.sqsTracing = sqsTracing;
        this.metrics = metrics;
    }

    @SqsListener("${app.sqs.queue-name:cart-queue}")
    public void onMessage(String message,
                          @Header(name = "Sqs_Msa_AWSTraceHeader", required = false) String awsTraceHeader)
            throws Exception {

        // 1. Enveloppe EventBridge
        JsonNode envelope = objectMapper.readTree(message);
        String detailType = envelope.path("detail-type").asText();
        String eventId = envelope.path("id").asText();
        JsonNode detail = envelope.path("detail");

        sqsTracing.inSegment(awsTraceHeader, detail, detailType,
                () -> handle(detailType, eventId, detail));
    }

    private void handle(String detailType, String eventId, JsonNode detail) {

        if (!"OrderCreated".equals(detailType)) {
            logger.warn("Ignored event on cart-queue {} {}",
                    kv("eventType", detailType), kv("eventId", eventId));
            return;
        }

        // 2. Lire userId et orderId dans "detail"
        String orderId = detail.path("orderId").asText();
        AWSXRay.getCurrentSegmentOptional()
                .ifPresent(segment -> segment.putAnnotation("orderId", orderId));

        JsonNode userIdNode = detail.path("userId");
        if (userIdNode.isMissingNode() || userIdNode.isNull()) {
            // Événement invalide : exception -> segment en erreur, MessagesFailed,
            // 3 essais puis cart-dlq
            throw new IllegalArgumentException("OrderCreated without userId, eventId=" + eventId);
        }
        String userId = userIdNode.asText();

        // 3. Vider le panier (même clé Redis que l'enregistrement : "CART_" + userId)
        cartRepository.deleteCart(userId);
        logger.info("Cart cleared {} {} {}",
                kv("userId", userId), kv("orderId", orderId), kv("eventId", eventId));

        // Métrique métier : pas de dimension en plus de Service
        metrics.count("CartCleared");
    }
}