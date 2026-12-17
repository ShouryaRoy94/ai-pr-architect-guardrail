package com.architect.guardrail.orchestrator.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Arrays;

@Configuration
public class ReviewCorsConfiguration implements WebMvcConfigurer {

    private final String allowedOrigins;

    public ReviewCorsConfiguration(
            @Value("${guardrail.cors.allowed-origins}") String allowedOrigins
    ) {
        this.allowedOrigins = allowedOrigins;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/reviews/**")
                .allowedOrigins(parseAllowedOrigins(allowedOrigins))
                .allowedMethods("GET", "POST")
                .allowedHeaders("*");
    }

    static String[] parseAllowedOrigins(String origins) {
        return Arrays.stream(origins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toArray(String[]::new);
    }
}
