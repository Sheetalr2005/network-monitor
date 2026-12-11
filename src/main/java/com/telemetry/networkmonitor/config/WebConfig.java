package com.telemetry.networkmonitor.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Objects;

/**
 * Web MVC configuration registering agent token authentication on ingestion routes
 * and enabling local-network CORS for companion clients.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AgentAuthInterceptor agentAuthInterceptor;

    public WebConfig(AgentAuthInterceptor agentAuthInterceptor) {
        this.agentAuthInterceptor = Objects.requireNonNull(
                agentAuthInterceptor, "AgentAuthInterceptor must not be null");
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(agentAuthInterceptor)
                .addPathPatterns(
                        "/api/telemetry",
                        "/api/devices/register",
                        "/api/devices/*/disconnect",
                        "/api/devices/*/supersede",
                        "/api/devices/disconnect",
                        "/api/network-test/download",
                        "/api/network-test/upload");
    }

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/mobile").setViewName("forward:/mobile.html");
        registry.addViewController("/connect").setViewName("forward:/mobile.html");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("*");
    }
}
