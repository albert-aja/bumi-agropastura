package com.bumi.agropastura.iot.ingest;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Wires the ingest body cap (servlet filter, ingest path only) and device authentication (MVC interceptor). */
@Configuration
@RequiredArgsConstructor
public class IngestWebConfig implements WebMvcConfigurer {

    public static final String PATH = "/api/v1/ingest";
    public static final String POSITIONS_PATH = PATH + "/positions";

    private final IngestAuthInterceptor authInterceptor;

    @Bean
    FilterRegistrationBean<IngestBodyLimitFilter> ingestBodyLimitFilter() {
        FilterRegistrationBean<IngestBodyLimitFilter> r = new FilterRegistrationBean<>(new IngestBodyLimitFilter());
        r.addUrlPatterns(PATH, POSITIONS_PATH);
        r.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return r;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor).addPathPatterns(PATH, POSITIONS_PATH);
    }
}
