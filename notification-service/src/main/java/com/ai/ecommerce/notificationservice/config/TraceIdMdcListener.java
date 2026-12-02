package com.ai.ecommerce.notificationservice.config;

import com.amazonaws.xray.entities.Entity;
import com.amazonaws.xray.listeners.SegmentListener;
import org.slf4j.MDC;

/**
 * Place dans le MDC (donc dans chaque ligne de log JSON) :
 *  - traceId   : l'identifiant de trace X-Ray seul, ex "1-6b0ec462-72700f53e038f65f66e6d7f0"
 *  - segmentId : l'identifiant du segment/sous-segment en cours
 * Remplace SLF4JSegmentListener, qui concatène les deux ("traceId@segmentId").
 */
public class TraceIdMdcListener implements SegmentListener {

    private static final String TRACE_ID = "traceId";
    private static final String SEGMENT_ID = "segmentId";

    @Override
    public void onSetEntity(Entity previous, Entity current) {
        if (current == null) {
            clear();
            return;
        }
        MDC.put(TRACE_ID, current.getParentSegment().getTraceId().toString());
        MDC.put(SEGMENT_ID, current.getId());
    }

    @Override
    public void onClearEntity(Entity previous) {
        clear();
    }

    private void clear() {
        MDC.remove(TRACE_ID);
        MDC.remove(SEGMENT_ID);
    }
}