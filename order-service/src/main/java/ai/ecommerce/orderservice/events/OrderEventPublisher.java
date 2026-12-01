package ai.ecommerce.orderservice.events;

import ai.ecommerce.orderservice.config.XRayTraceHeaders;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequest;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequestEntry;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResponse;

import static net.logstash.logback.argument.StructuredArguments.kv;

/** Publie les événements d'order-service sur le bus EventBridge ecommerce-bus */
@Component
public class OrderEventPublisher {

    private static final Logger logger = LoggerFactory.getLogger(OrderEventPublisher.class);

    private static final String SOURCE = "ecommerce.order";
    private static final String DETAIL_TYPE_ORDER_CREATED = "OrderCreated";

    private final EventBridgeClient eventBridge;
    private final ObjectMapper objectMapper;
    private final String busName;

    public OrderEventPublisher(EventBridgeClient eventBridge,
                               ObjectMapper objectMapper,
                               @Value("${app.aws.eventbridge.bus-name:ecommerce-bus}") String busName) {
        this.eventBridge = eventBridge;
        this.objectMapper = objectMapper;
        this.busName = busName;
    }

    public void publishOrderCreated(OrderCreatedEvent event) {
        try {
            // 1. Contexte de trace courant (null si aucun segment actif)
            String traceHeader = XRayTraceHeaders.current().orElse(null);
            event.setTraceHeader(traceHeader);                     // copie dans "detail" (repli)

            String detail = objectMapper.writeValueAsString(event);

            PutEventsRequestEntry.Builder entry = PutEventsRequestEntry.builder()
                    .eventBusName(busName)
                    .source(SOURCE)
                    .detailType(DETAIL_TYPE_ORDER_CREATED)
                    .detail(detail);
            if (traceHeader != null) {
                entry.traceHeader(traceHeader);                    // voie officielle -> AWSTraceHeader côté SQS
            }

            PutEventsResponse response = eventBridge.putEvents(
                    PutEventsRequest.builder().entries(entry.build()).build());

            if (response.failedEntryCount() != null && response.failedEntryCount() > 0) {
                logger.error("OrderCreated rejected by EventBridge {} {} {}",
                        kv("orderId", event.getOrderId()),
                        kv("errorCode", response.entries().get(0).errorCode()),
                        kv("errorMessage", response.entries().get(0).errorMessage()));
            } else {
                logger.info("OrderCreated published to EventBridge {} {} {} {}",
                        kv("orderId", event.getOrderId()),
                        kv("eventId", response.entries().get(0).eventId()),
                        kv("eventType", DETAIL_TYPE_ORDER_CREATED),
                        kv("traceHeader", traceHeader));
            }
        } catch (Exception e) {
            logger.error("Error publishing OrderCreated to EventBridge {}",
                    kv("orderId", event.getOrderId()), e);
        }
    }
}