package com.ai.ecommerce.paymentservice.sqs;

import com.ai.ecommerce.paymentservice.Model.OrderEvent;
import com.ai.ecommerce.paymentservice.Model.PaymentEvent;
import com.ai.ecommerce.paymentservice.events.PaymentEventPublisher;
import com.amazonaws.xray.AWSXRay;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.awspring.cloud.sqs.annotation.SqsListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static net.logstash.logback.argument.StructuredArguments.kv;

/**
 * Lit payment-queue (OrderCreated), simule le paiement, puis publie
 * PaymentCompleted ou PaymentFailed sur EventBridge.
 * Chaque message est traité dans un segment X-Ray rattaché à la trace de la commande.
 */
@Component
public class OrderCreatedSqsListener {

    private static final Logger logger = LoggerFactory.getLogger(OrderCreatedSqsListener.class);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final PaymentEventPublisher publisher;
    private final SqsTracing sqsTracing;
    private final double maxAmount;     // au-delà : refus systématique (échec prévisible)
    private final double failureRate;   // 0.0 à 1.0 : refus aléatoire (injection de pannes)

    public OrderCreatedSqsListener(PaymentEventPublisher publisher,
                                   SqsTracing sqsTracing,
                                   @Value("${app.payment.max-amount:10000}") double maxAmount,
                                   @Value("${app.payment.failure-rate:0.0}") double failureRate) {
        this.publisher = publisher;
        this.sqsTracing = sqsTracing;
        this.maxAmount = maxAmount;
        this.failureRate = failureRate;
    }

    @SqsListener("${app.sqs.queue-name:payment-queue}")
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

    private void handle(String detailType, String eventId, JsonNode detail) throws Exception {

        if (!"OrderCreated".equals(detailType)) {
            logger.warn("Ignored event on payment-queue {} {}",
                    kv("eventType", detailType), kv("eventId", eventId));
            return;
        }

        OrderEvent order = objectMapper.treeToValue(detail, OrderEvent.class);
        double amount = order.getTotalAmount() != null ? order.getTotalAmount() : 0.0;

        AWSXRay.getCurrentSegmentOptional()
                .ifPresent(segment -> segment.putAnnotation("orderId", order.getOrderId()));

        logger.info("OrderCreated received from SQS {} {} {} {}",
                kv("orderId", order.getOrderId()),
                kv("userId", order.getUserId()),
                kv("totalAmount", amount),
                kv("eventId", eventId));

        PaymentEvent payment = new PaymentEvent();
        payment.setPaymentId(UUID.randomUUID().toString());
        payment.setOrderId(order.getOrderId());
        payment.setUserId(order.getUserId());
        payment.setAmount(amount);

        // Simulation du prestataire de paiement
        if (amount > maxAmount) {
            payment.setStatus("FAILED");
            payment.setReason("amount exceeds limit (" + maxAmount + ")");
        } else if (ThreadLocalRandom.current().nextDouble() < failureRate) {
            payment.setStatus("FAILED");
            payment.setReason("payment provider declined (simulated, failure-rate=" + failureRate + ")");
        } else {
            payment.setStatus("SUCCESS");
        }

        AWSXRay.getCurrentSegmentOptional()
                .ifPresent(segment -> segment.putAnnotation("paymentStatus", payment.getStatus()));

        // Publié À L'INTÉRIEUR du segment -> le trace header de la commande est propagé
        publisher.publish(payment);
    }
}