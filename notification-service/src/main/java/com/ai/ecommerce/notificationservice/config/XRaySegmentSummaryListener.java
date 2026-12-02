package com.ai.ecommerce.notificationservice.config;

import com.amazonaws.xray.entities.Segment;
import com.amazonaws.xray.entities.Subsegment;
import com.amazonaws.xray.listeners.SegmentListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

import static net.logstash.logback.argument.StructuredArguments.kv;

/**
 * À la fin de chaque segment X-Ray, écrit une ligne de log (niveau DEBUG) résumant
 * les sous-segments : nom + durée en ms. Sert à vérifier l'instrumentation en local,
 * où le daemon ne peut pas envoyer les traces à AWS.
 * Activé en mettant le logger de cette classe en DEBUG dans logback-spring.xml.
 */
public class XRaySegmentSummaryListener implements SegmentListener {

    private static final Logger logger = LoggerFactory.getLogger(XRaySegmentSummaryListener.class);

    @Override
    public void beforeEndSegment(Segment segment) {
        if (!logger.isDebugEnabled()) {
            return;
        }
        List<String> parts = new ArrayList<>();
        for (Subsegment sub : segment.getSubsegments()) {
            long durationMs = Math.round((sub.getEndTime() - sub.getStartTime()) * 1000);
            String status = sub.isFault() ? " FAULT" : (sub.isError() ? " ERROR" : "");
            parts.add(sub.getName() + "=" + durationMs + "ms" + status);
        }
        logger.debug("X-Ray segment summary {} {} {}",
                kv("segmentName", segment.getName()),
                kv("subsegments", parts),
                kv("annotations", segment.getAnnotations()));
    }
}