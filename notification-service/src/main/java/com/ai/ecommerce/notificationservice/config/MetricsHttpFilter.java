package com.ai.ecommerce.notificationservice.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;

/**
 * Mesure RED (Rate, Errors, Duration) pour chaque requête HTTP /api/*.
 * L'opération est le MODÈLE de route ("GET /api/orders/{id}") et non l'URL réelle
 * ("GET /api/orders/26") : sinon chaque commande créerait une nouvelle métrique.
 */
public class MetricsHttpFilter extends OncePerRequestFilter {

    private final EmfMetrics metrics;

    public MetricsHttpFilter(EmfMetrics metrics) {
        this.metrics = metrics;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {

        long start = System.nanoTime();
        int status = 500;                                   // si une exception remonte : erreur serveur
        try {
            chain.doFilter(request, response);
            status = response.getStatus();
        } finally {
            long latencyMs = (System.nanoTime() - start) / 1_000_000;

            // Modèle de route résolu par Spring MVC, ex "/api/orders/{id}"
            Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            String operation = request.getMethod() + " " + (pattern != null ? pattern : "UNMAPPED");

            metrics.httpRequest(operation, status, latencyMs);
        }
    }
}