package ai.ecommerce.orderservice.sqs;

import ai.ecommerce.orderservice.config.EmfMetrics;
import ai.ecommerce.orderservice.entity.Order;
import ai.ecommerce.orderservice.repository.OrderRepository;
import com.amazonaws.xray.AWSXRay;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.awspring.cloud.sqs.annotation.SqsListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import static net.logstash.logback.argument.StructuredArguments.kv;

/**
 * Lit order-queue (règle payment-result-rule) et met à jour le statut de la commande :
 *  - PaymentCompleted -> PAID
 *  - PaymentFailed    -> PAYMENT_FAILED (+ raison)
 * Chaque message est traité dans un segment X-Ray rattaché à la trace d'origine,
 * et produit des métriques EMF (traitement SQS + métier).
 */
@Component
public class PaymentResultSqsListener {

    private static final Logger logger = LoggerFactory.getLogger(PaymentResultSqsListener.class);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final OrderRepository orderRepository;
    private final SqsTracing sqsTracing;
    private final EmfMetrics metrics;

    // Les TROIS dépendances sont reçues ET affectées : sinon "variable might not have been initialized"
    public PaymentResultSqsListener(OrderRepository orderRepository,
                                    SqsTracing sqsTracing,
                                    EmfMetrics metrics) {
        this.orderRepository = orderRepository;
        this.sqsTracing = sqsTracing;
        this.metrics = metrics;
    }

    @SqsListener("${app.sqs.queue-name:order-queue}")
    @Transactional
    public void onMessage(String message,
                          // attribut système SQS transmis par EventBridge (absent s'il n'est pas propagé)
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

        String newStatus;
        switch (detailType) {
            case "PaymentCompleted" -> newStatus = Order.STATUS_PAID;
            case "PaymentFailed" -> newStatus = Order.STATUS_PAYMENT_FAILED;
            default -> {
                logger.warn("Ignored event on order-queue {} {}",
                        kv("eventType", detailType),
                        kv("eventId", eventId));
                return;
            }
        }

        long orderId = detail.path("orderId").asLong();
        AWSXRay.getCurrentSegmentOptional()
                .ifPresent(segment -> segment.putAnnotation("orderId", orderId));

        // Commande inconnue : exception -> 3 essais puis order-dlq (incident visible)
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalStateException(
                        "Order " + orderId + " not found for " + detailType + " (eventId=" + eventId + ")"));

        String oldStatus = order.getStatus();
        order.setStatus(newStatus);
        if (Order.STATUS_PAYMENT_FAILED.equals(newStatus)) {
            order.setPaymentFailureReason(detail.path("reason").asText(null));
        }
        orderRepository.save(order);

        // Métrique métier
        metrics.count(Order.STATUS_PAID.equals(newStatus) ? "OrdersPaid" : "OrdersPaymentFailed");

        logger.info("Order status updated {} {} {} {} {} {}",
                kv("orderId", orderId),
                kv("oldStatus", oldStatus),
                kv("newStatus", newStatus),
                kv("eventType", detailType),
                kv("paymentId", detail.path("paymentId").asText()),
                kv("eventId", eventId));
    }
}