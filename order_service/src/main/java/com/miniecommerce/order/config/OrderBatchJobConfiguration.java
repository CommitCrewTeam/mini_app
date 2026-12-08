package com.miniecommerce.order.config;

import com.miniecommerce.order.app.job.BatchJobSubmitter;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.batch.BatchDataSource;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
public class OrderBatchJobConfiguration {

    /**
     * The service uses R2DBC for business data; Spring Batch needs a blocking JDBC DataSource
     * for its metadata and chunk transactions. DataSourceAutoConfiguration backs off when a
     * ConnectionFactory exists, so the batch DataSource is declared explicitly.
     */
    @Bean
    @BatchDataSource
    @Primary
    @ConfigurationProperties("spring.datasource.hikari")
    public HikariDataSource orderBatchDataSource(
            @Value("${spring.datasource.url}") String url,
            @Value("${spring.datasource.username}") String username,
            @Value("${spring.datasource.password}") String password) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(url);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        return dataSource;
    }

    /**
     * JPA is the blocking write side for the batch jobs, so chunk transactions and the
     * repository operations must share one JPA transaction manager. JpaTransactionManager
     * also exposes the underlying JDBC connection, which keeps Spring Batch metadata and
     * any plain JDBC access inside the same chunk transaction.
     */
    @Bean
    public PlatformTransactionManager transactionManager(EntityManagerFactory entityManagerFactory) {
        return new JpaTransactionManager(entityManagerFactory);
    }

    @Bean
    public ThreadPoolTaskExecutor batchTaskExecutor(
            @Value("${app.batch-import.worker-count:5}") int workerCount,
            @Value("${app.batch-import.queue-capacity:10}") int queueCapacity,
            @Value("${app.batch-import.shutdown-wait-seconds:30}") int shutdownWaitSeconds) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(workerCount);
        executor.setMaxPoolSize(workerCount);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix("batch-import-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(shutdownWaitSeconds);
        return executor;
    }

    @Bean("batchImportSubmitter")
    public BatchJobSubmitter batchImportSubmitter(
            JobRepository repository,
            @Qualifier("batchTaskExecutor") ThreadPoolTaskExecutor executor) throws Exception {
        TaskExecutorJobLauncher launcher = new TaskExecutorJobLauncher();
        launcher.setJobRepository(repository);
        launcher.setTaskExecutor(executor);
        launcher.afterPropertiesSet();
        return new BatchJobSubmitter(launcher);
    }
}
