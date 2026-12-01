package ai.ecommerce.orderservice.config;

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
 *  - un recorder global qui copie le Trace ID dans le MDC (champ "traceId" des logs JSON)
 *  - un filtre servlet qui ouvre un segment X-Ray pour chaque requête HTTP entrante
 *
 * L'adresse du daemon est lue dans la variable d'environnement AWS_XRAY_DAEMON_ADDRESS
 * (ex : xray-daemon:2000 en local, 127.0.0.1:2000 sur ECS avec le daemon en sidecar).
 */
@Configuration
public class XRayConfig {

    static {
        AWSXRayRecorderBuilder builder = AWSXRayRecorderBuilder.standard()
                // préfixe vide : le MDC contient juste l'identifiant, ex "1-6745a1b2-3f2e..."
                              .withSegmentListener(new TraceIdMdcListener());
        AWSXRay.setGlobalRecorder(builder.build());
    }

    @Bean
    public FilterRegistrationBean<Filter> xrayFilter(
            @Value("${spring.application.name:order-service}") String serviceName) {

        FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new AWSXRayServletFilter(SegmentNamingStrategy.fixed(serviceName)));
        registration.addUrlPatterns("/api/*");                   // pas de trace pour /actuator/health
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);       // le segment englobe toute la requête
        return registration;
    }
}