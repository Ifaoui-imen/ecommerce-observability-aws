package com.ai.ecommerce.paymentservice.config;

import com.amazonaws.xray.AWSXRay;
import com.amazonaws.xray.entities.Entity;
import com.amazonaws.xray.entities.Segment;
import com.amazonaws.xray.entities.TraceHeader;

import java.util.Optional;

/**
 * Construit le trace header X-Ray du contexte courant, à joindre aux événements publiés :
 *   "Root=1-6b0ed98a-...;Parent=3bb893c73e0ab333;Sampled=1"
 * Renvoie Optional.empty() si aucun segment n'est actif.
 */
public final class XRayTraceHeaders {

    private XRayTraceHeaders() {}

    public static Optional<String> current() {
        Entity entity = AWSXRay.getTraceEntity();
        if (entity == null) {
            return Optional.empty();
        }
        Segment segment = entity.getParentSegment();
        TraceHeader header = new TraceHeader(
                segment.getTraceId(),
                entity.getId(),                                   // Parent = segment/sous-segment en cours
                segment.isSampled() ? TraceHeader.SampleDecision.SAMPLED
                                    : TraceHeader.SampleDecision.NOT_SAMPLED);
        return Optional.of(header.toString());
    }
}