package com.rupesh.rag.platform.config;

import com.rupesh.rag.platform.logging.RequestCorrelationFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

@Configuration
public class ObservabilityConfiguration {

    @Bean
    FilterRegistrationBean<RequestCorrelationFilter> requestCorrelationFilter(EnterpriseRagProperties properties) {
        FilterRegistrationBean<RequestCorrelationFilter> bean = new FilterRegistrationBean<>();
        bean.setFilter(new RequestCorrelationFilter(properties));
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        bean.addUrlPatterns("/*");
        return bean;
    }
}
