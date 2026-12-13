package com.miniecommerce.auth.config;

import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import com.miniecommerce.common.batch.BatchJobSubmitter;

@Configuration
public class BatchConfiguration {

    @Bean
    public ThreadPoolTaskExecutor accountBatchTaskExecutor(
            @Value("${app.batch-import.worker-count:2}") int workerCount,
            @Value("${app.batch-import.queue-capacity:10}") int queueCapacity,
            @Value("${app.batch-import.shutdown-wait-seconds:30}") int shutdownWaitSeconds) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(workerCount);
        executor.setMaxPoolSize(workerCount);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix("account-import-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(shutdownWaitSeconds);
        return executor;
    }

    @Bean
    public BatchJobSubmitter accountBatchJobSubmitter(
            JobRepository jobRepository,
            @Qualifier("accountBatchTaskExecutor") ThreadPoolTaskExecutor executor)
            throws Exception {
        TaskExecutorJobLauncher launcher = new TaskExecutorJobLauncher();
        launcher.setJobRepository(jobRepository);
        launcher.setTaskExecutor(executor);
        launcher.afterPropertiesSet();
        return new BatchJobSubmitter(launcher);
    }
}
