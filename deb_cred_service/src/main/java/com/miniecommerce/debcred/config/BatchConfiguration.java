package com.miniecommerce.debcred.config;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import com.miniecommerce.common.batch.BatchJobSubmitter;
import com.miniecommerce.common.storage.FileUtil;
import org.springframework.batch.core.scope.StepScope;
import org.springframework.context.annotation.Import;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.repository.support.JobRepositoryFactoryBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

/**
 * Ephemeral Batch bookkeeping, isolated from the application's PostgreSQL datasource.
 */
@Configuration
@Import(FileUtil.class)
public class BatchConfiguration {
    private EmbeddedDatabase metadata;

    @Bean
    public static StepScope stepScope() {
        return new StepScope();
    }

    @Bean
    ThreadPoolTaskExecutor balanceImportExecutor(
            @Value("${app.batch-import.worker-count:5}") int workers,
            @Value("${app.batch-import.queue-capacity:10}") int capacity) {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(workers);
        executor.setMaxPoolSize(workers);
        executor.setQueueCapacity(capacity);
        executor.setThreadNamePrefix("balance-import-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        return executor;
    }

    @Bean
    BatchJobSubmitter balanceImportSubmitter(JobRepository repository,
                                             @Qualifier("balanceImportExecutor") ThreadPoolTaskExecutor executor) throws Exception {
        var launcher = new TaskExecutorJobLauncher();
        launcher.setJobRepository(repository);
        launcher.setTaskExecutor(executor);
        launcher.afterPropertiesSet();
        return new BatchJobSubmitter(launcher);
    }

    @Bean
    JobRepository jobRepository() throws Exception {
        metadata = new EmbeddedDatabaseBuilder()
                .generateUniqueName(true)
                .setType(EmbeddedDatabaseType.H2)
                .addScript("/org/springframework/batch/core/schema-h2.sql")
                .build();
        var factory = new JobRepositoryFactoryBean();
        factory.setDataSource(metadata);
        factory.setTransactionManager(new DataSourceTransactionManager(metadata));
        factory.afterPropertiesSet();
        return factory.getObject();
    }

    @Bean
    JobLauncher jobLauncher(JobRepository jobRepository) throws Exception {
        var launcher = new TaskExecutorJobLauncher();
        launcher.setJobRepository(jobRepository);
        launcher.afterPropertiesSet();
        return launcher;
    }

    @PreDestroy
    void closeMetadata() {
        if (metadata != null) metadata.shutdown();
    }
}
