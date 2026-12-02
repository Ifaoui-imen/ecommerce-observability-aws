package com.ai.ecommerce.inventoryservice.config;

import com.amazonaws.xray.sql.TracingDataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * Enveloppe la DataSource de Spring (Hikari) dans une DataSource "traçante" :
 * chaque requête SQL devient un sous-segment X-Ray (durée, base, URL, erreur éventuelle).
 * Le texte des requêtes n'est PAS enregistré par défaut (données potentiellement sensibles).
 */
@Configuration
public class XRayDataSourceConfig {

    // "static" : un BeanPostProcessor doit être créé très tôt, avant les autres beans
    @Bean
    public static BeanPostProcessor xrayDataSourcePostProcessor() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof DataSource dataSource && !(bean instanceof TracingDataSource)) {
                    return TracingDataSource.decorate(dataSource);
                }
                return bean;
            }
        };
    }
}