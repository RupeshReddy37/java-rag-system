package com.rupesh.rag.platform.config;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.concurrent.DelegatingSecurityContextRunnable;

@Configuration
@EnableConfigurationProperties(EnterpriseRagProperties.class)
public class EnterprisePlatformConfig {

    @Bean
    RestClientCustomizer enterpriseRestClientCustomizer(EnterpriseRagProperties properties) {
        return builder -> {
            Duration connectTimeout = Duration.ofSeconds(Math.max(1, properties.getHttp().getConnectTimeoutSeconds()));
            Duration readTimeout = Duration.ofSeconds(Math.max(1, properties.getHttp().getReadTimeoutSeconds()));
            HttpClient httpClient = HttpClient.newBuilder()
                    .connectTimeout(connectTimeout)
                    .build();
            JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
            requestFactory.setReadTimeout(readTimeout);
            builder.requestFactory(requestFactory);
        };
    }

    @Bean(name = "retrievalExecutor")
    ThreadPoolTaskExecutor retrievalExecutor(EnterpriseRagProperties properties) {
        return boundedSecurityContextExecutor(
                "rag-retrieval-",
                properties.getRetrieval().getExecutorThreads(),
                properties.getRetrieval().getExecutorQueueCapacity());
    }

    @Bean(name = "ingestionExecutor")
    @Primary
    ThreadPoolTaskExecutor ingestionExecutor(EnterpriseRagProperties properties) {
        return boundedSecurityContextExecutor(
                "rag-ingestion-",
                properties.getIngestion().getExecutorThreads(),
                properties.getIngestion().getExecutorQueueCapacity());
    }

    @Bean(name = "queryStreamExecutor")
    ThreadPoolTaskExecutor queryStreamExecutor(EnterpriseRagProperties properties) {
        return boundedSecurityContextExecutor(
                "rag-query-stream-",
                properties.getRetrieval().getStreamExecutorThreads(),
                properties.getRetrieval().getStreamExecutorQueueCapacity());
    }

    private ThreadPoolTaskExecutor boundedSecurityContextExecutor(
            String threadNamePrefix,
            int configuredThreads,
            int configuredQueueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        int threads = Math.max(2, configuredThreads);
        executor.setCorePoolSize(threads);
        executor.setMaxPoolSize(threads);
        executor.setQueueCapacity(Math.max(1, configuredQueueCapacity));
        executor.setThreadNamePrefix(threadNamePrefix);
        executor.setTaskDecorator(task -> new DelegatingSecurityContextRunnable(task));
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }
}
