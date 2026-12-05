package com.budgetowl.idempotency.web;

import com.budgetowl.idempotency.service.IdempotencyService;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Wires {@link IdempotencyFilter} and {@link IdempotencyInterceptor} (ADR-0063).
 *
 * <p>The filter sits after Spring Security's chain, whose order is {@code -100}, so authentication,
 * the bearer filter, session timeouts and CSRF have all run before anything here reads a byte. The
 * interceptor is on every route and acts only on a handler marked {@link Idempotent}.
 */
@Configuration
class IdempotencyWebConfig implements WebMvcConfigurer {

    private static final int AFTER_SECURITY = 0;

    private final IdempotencyService idempotency;

    IdempotencyWebConfig(IdempotencyService idempotency) {
        this.idempotency = idempotency;
    }

    @Bean
    FilterRegistrationBean<IdempotencyFilter> idempotencyFilter() {
        FilterRegistrationBean<IdempotencyFilter> registration =
                new FilterRegistrationBean<>(new IdempotencyFilter());
        registration.addUrlPatterns("/api/*");
        registration.setOrder(AFTER_SECURITY);
        return registration;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new IdempotencyInterceptor(idempotency)).addPathPatterns("/api/**");
    }
}
