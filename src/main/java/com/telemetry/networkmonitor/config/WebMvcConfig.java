package com.telemetry.networkmonitor.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Objects;

/**
 * Registers request interceptors for telemetry API endpoints.
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final IngestApiKeyInterceptor ingestApiKeyInterceptor;

    public WebMvcConfig(IngestApiKeyInterceptor ingestApiKeyInterceptor) {
        this.ingestApiKeyInterceptor = Objects.requireNonNull(
                ingestApiKeyInterceptor, "IngestApiKeyInterceptor must not be null");
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(ingestApiKeyInterceptor)
                .addPathPatterns("/api/telemetry", "/api/telemetry/**");
    }
}
