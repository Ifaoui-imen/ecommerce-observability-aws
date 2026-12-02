package com.ai.ecommerce.notificationservice.config;

import com.amazonaws.xray.AWSXRay;
import com.amazonaws.xray.AWSXRayRecorderBuilder;
import com.amazonaws.xray.jakarta.servlet.AWSXRayServletFilter;
import com.amazonaws.xray.strategy.jakarta.SegmentNamingStrategy;
import jakarta.servlet.Filter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Configuration AWS X-Ray :
 *  - un recorder global avec deux listeners :
 *      TraceIdMdcListener          -> traceId / segmentId dans chaque ligne de log JSON
 *      XRaySegmentSummaryListener  -> résumé des sous-segments en DEBUG (vérification locale)
 *  - un filtre servlet qui ouvre un segment X-Ray pour chaque requête HTTP /api/*
 *
 * L'adresse du daemon est lue dans la variable d'environnement AWS_XRAY_DAEMON_ADDRESS.
 */
@Configuration
public class XRayConfig {

    static {
        AWSXRayRecorderBuilder builder = AWSXRayRecorderBuilder.standard()
                .withSegmentListener(new TraceIdMdcListener())
                .withSegmentListener(new XRaySegmentSummaryListener());
        AWSXRay.setGlobalRecorder(builder.build());
    }

    @Bean
    public FilterRegistrationBean<Filter> xrayFilter(
            @Value("${spring.application.name:notification-service}") String serviceName) {

        FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new AWSXRayServletFilter(SegmentNamingStrategy.fixed(serviceName)));
        registration.addUrlPatterns("/api/*");                   // pas de trace pour /actuator/health
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);       // le segment englobe toute la requête
        return registration;
    }

    @Bean
    public FilterRegistrationBean<MetricsHttpFilter> metricsFilter(EmfMetrics emfMetrics) {
        FilterRegistrationBean<MetricsHttpFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new MetricsHttpFilter(emfMetrics));
        registration.addUrlPatterns("/api/*");
        // JUSTE APRÈS le filtre X-Ray : le traceId est déjà dans le MDC quand la métrique est émise
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        return registration;
    }
}