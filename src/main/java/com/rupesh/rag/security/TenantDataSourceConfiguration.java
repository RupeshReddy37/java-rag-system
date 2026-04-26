package com.rupesh.rag.security;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration(proxyBeanMethods = false)
public class TenantDataSourceConfiguration {

    @Bean(name = "physicalDataSource")
    @ConfigurationProperties("spring.datasource.hikari")
    HikariDataSource physicalDataSource(DataSourceProperties properties) {
        return properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
    }

    @Bean
    @Primary
    DataSource dataSource(
            @Qualifier("physicalDataSource") HikariDataSource physicalDataSource,
            EnterpriseRagProperties properties) {
        return new TenantAwareDataSource(
                physicalDataSource,
                properties.getSecurity().getTenantClaim());
    }
}
