package com.ai.ecommerce.notificationservice.sqs;

import com.ai.ecommerce.notificationservice.config.EmfMetrics;
import com.amazonaws.xray.AWSXRay;
import com.amazonaws.xray.entities.Segment;
import com.amazonaws.xray.entities.TraceHeader;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Ouvre un segment X-Ray autour du traitement d'un message SQS, rattaché à la trace d'origine,
 * et émet les métriques EMF du traitement (MessagesProcessed / MessagesFailed / ProcessingTime).
 * Source du contexte de trace, par ordre de priorité :
 *   1. attribut système SQS "AWSTraceHeader" (voie officielle EventBridge -> SQS)
 *   2. champ "traceHeader" dans le detail de l'événement (repli applicatif)
 *   3. aucune -> nouvelle trace
 */
@Component
public class SqsTracing {

    @FunctionalInterface
    public interface Work {
        void run() throws Exception;
    }

    private final String serviceName;
    private final EmfMetrics metrics;

    public SqsTracing(@Value("${spring.application.name}") String serviceName, EmfMetrics metrics) {
        this.serviceName = serviceName;
        this.metrics = metrics;
    }

    public void inSegment(String awsTraceHeader, JsonNode detail, String eventType, Work work) throws Exception {

        // 1. Choisir la source du contexte de trace
        String headerValue = null;
        String source = "none";
        if (awsTraceHeader != null && !awsTraceHeader.isBlank()) {
            headerValue = awsTraceHeader;
            source = "AWSTraceHeader";
        } else if (detail != null && detail.hasNonNull("traceHeader")) {
            headerValue = detail.get("traceHeader").asText();
            source = "detail";
        }

        // 2. Ouvrir un segment : même trace que l'émetteur si possible, sinon nouvelle trace
        TraceHeader header = headerValue != null ? TraceHeader.fromString(headerValue) : null;
        Segment segment;
        if (header != null && header.getRootTraceId() != null) {
            segment = AWSXRay.beginSegment(serviceName, header.getRootTraceId(), header.getParentId());
            if (header.getSampled() == TraceHeader.SampleDecision.NOT_SAMPLED) {
                segment.setSampled(false);
            }
        } else {
            segment = AWSXRay.beginSegment(serviceName);
        }
        segment.putAnnotation("eventType", eventType);
        segment.putAnnotation("trigger", "sqs");
        MDC.put("traceSource", source);

        // 3. Exécuter le traitement dans ce segment, en mesurant sa durée
        long start = System.nanoTime();
        boolean success = false;
        try {
            work.run();
            success = true;
        } catch (Exception e) {
            segment.addException(e);
            throw e;                                      // l'exception remonte -> retry SQS -> DLQ
        } finally {
            long durationMs = (System.nanoTime() - start) / 1_000_000;
            metrics.sqsMessage(eventType, success, durationMs);   // émis AVANT la fermeture : traceId encore dans le MDC
            MDC.remove("traceSource");
            AWSXRay.endSegment();
        }
    }
}