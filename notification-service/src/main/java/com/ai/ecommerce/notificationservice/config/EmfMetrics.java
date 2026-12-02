package com.ai.ecommerce.notificationservice.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.cloudwatchlogs.emf.logger.MetricsLogger;
import software.amazon.cloudwatchlogs.emf.model.DimensionSet;
import software.amazon.cloudwatchlogs.emf.model.Unit;

import static net.logstash.logback.argument.StructuredArguments.kv;

/**
 * Émet des métriques CloudWatch au format EMF (une ligne JSON par émission, sur stdout).
 *
 * Règles :
 *  - dimensions = valeurs PEU NOMBREUSES et STABLES (Service, Operation, EventType, Reason)
 *  - les identifiants (traceId, orderId...) sont des PROPRIÉTÉS, jamais des dimensions
 *  - une métrique ne doit JAMAIS faire échouer le métier : toutes les erreurs sont avalées et loggées
 *
 * Namespace et environnement : variables AWS_EMF_NAMESPACE et AWS_EMF_ENVIRONMENT.
 */
@Component
public class EmfMetrics {

    private static final Logger logger = LoggerFactory.getLogger(EmfMetrics.class);

    private final String service;

    public EmfMetrics(@org.springframework.beans.factory.annotation.Value("${spring.application.name}") String service) {
        this.service = service;
    }

    /** RED pour une requête HTTP : dimensions Service + Operation (ex : "POST /api/orders") */
    public void httpRequest(String operation, int status, long latencyMs) {
        emit(new String[]{"Operation", operation}, m -> {
            m.putMetric("RequestCount", 1, Unit.COUNT);
            m.putMetric("Latency", latencyMs, Unit.MILLISECONDS);
            m.putMetric("Errors4xx", (status >= 400 && status < 500) ? 1 : 0, Unit.COUNT);
            m.putMetric("Errors5xx", status >= 500 ? 1 : 0, Unit.COUNT);
            m.putProperty("httpStatus", status);
        });
    }

    /** Traitement d'un message SQS : dimensions Service + EventType */
    public void sqsMessage(String eventType, boolean success, long durationMs) {
        emit(new String[]{"EventType", eventType}, m -> {
            m.putMetric("MessagesProcessed", success ? 1 : 0, Unit.COUNT);
            m.putMetric("MessagesFailed", success ? 0 : 1, Unit.COUNT);
            m.putMetric("ProcessingTime", durationMs, Unit.MILLISECONDS);
        });
    }

    /** Compteur métier (+1) : dimension Service, plus d'éventuelles dimensions ("Reason", "AMOUNT_LIMIT") */
    public void count(String metricName, String... extraDimensions) {
        emit(extraDimensions, m -> m.putMetric(metricName, 1, Unit.COUNT));
    }

    @FunctionalInterface
    private interface MetricsWriter {
        void write(MetricsLogger metrics) throws Exception;
    }

       private void emit(String[] extraDimensions, MetricsWriter writer) {
        try {
            // Dimensions : toujours "Service", puis les dimensions supplémentaires (clé, valeur, clé, valeur...)
            DimensionSet dimensions = DimensionSet.of("Service", service);
            for (int i = 0; i + 1 < extraDimensions.length; i += 2) {
                dimensions.addDimension(extraDimensions[i], extraDimensions[i + 1]);
            }

            MetricsLogger metrics = new MetricsLogger();
             metrics.setNamespace("Ecommerce");
            metrics.setDimensions(dimensions);                  // remplace les dimensions par défaut de la bibliothèque
            writer.write(metrics);

            // Propriété (pas une dimension) : relie le point de métrique à sa trace X-Ray
            String traceId = MDC.get("traceId");
            if (traceId != null) {
                metrics.putProperty("traceId", traceId);
            }
            metrics.flush();                                    // écrit la ligne JSON EMF sur stdout
        } catch (Exception e) {
            logger.warn("EMF metric emission failed {}", kv("error", e.getMessage()));
        }
    
    }
}