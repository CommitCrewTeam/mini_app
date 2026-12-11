package com.miniecommerce.debcredworker.config;

import com.miniecommerce.debcredworker.app.port.inbound.ApplyBalanceUpdateUseCase;
import com.miniecommerce.debcredworker.app.port.outbound.BalanceUpdateEntryPort;
import com.miniecommerce.debcredworker.domain.event.BalanceUpdateCommand;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.repository.support.JobRepositoryFactoryBean;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
public class WorkerBatchConfiguration {

    @Bean
    JobRepository jobRepository() throws Exception {
        DataSource db = new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.H2)
                .addScript("/org/springframework/batch/core/schema-h2.sql")
                .build();
        JobRepositoryFactoryBean factory = new JobRepositoryFactoryBean();
        factory.setDataSource(db);
        factory.setTransactionManager(new DataSourceTransactionManager(db));
        factory.afterPropertiesSet();
        return factory.getObject();
    }

    @Bean
    JobLauncher jobLauncher(JobRepository jobRepository) throws Exception {
        TaskExecutorJobLauncher launcher = new TaskExecutorJobLauncher();
        launcher.setJobRepository(jobRepository);
        launcher.afterPropertiesSet();
        return launcher;
    }

    @Configuration
    @ConditionalOnProperty(name = "app.worker.mode", havingValue = "poll")
    static class PollBatchConfiguration {
        private static final Logger log = LoggerFactory.getLogger(PollBatchConfiguration.class);

        private final JobLauncher jobLauncher;
        private final BalanceUpdateEntryPort entries;
        private final ApplyBalanceUpdateUseCase worker;
        private final int batchSize;
        private final Job job;

        PollBatchConfiguration(JobLauncher jobLauncher, JobRepository jobRepository,
                PlatformTransactionManager transactionManager, BalanceUpdateEntryPort entries,
                ApplyBalanceUpdateUseCase worker,
                @Value("${app.worker.poll-batch-size:100}") int batchSize) {
            this.jobLauncher = jobLauncher;
            this.entries = entries;
            this.worker = worker;
            this.batchSize = batchSize;
            Step step = new StepBuilder("balanceUpdatePollStep", jobRepository)
                    .tasklet((contribution, chunkContext) -> {
                        for (BalanceUpdateCommand command : entries.pollQueued(batchSize)) {
                            applyQuietly(command);
                        }
                        return RepeatStatus.FINISHED;
                    }, transactionManager)
                    .build();
            this.job = new JobBuilder("balanceUpdatePollJob", jobRepository).start(step).build();
        }

        @Scheduled(fixedDelayString = "${app.worker.poll-delay-ms:500}")
        public void launch() throws Exception {
            jobLauncher.run(job, new JobParametersBuilder()
                    .addLong("run.id", System.currentTimeMillis())
                    .toJobParameters());
        }

        private void applyQuietly(BalanceUpdateCommand command) {
            try {
                worker.apply(command);
            } catch (RuntimeException error) {
                log.warn("Entry {} failed transiently, stays QUEUED for the next round: {}",
                        command.entryId(), rootMessage(error));
            }
        }

        private static String rootMessage(Throwable error) {
            Throwable current = error;
            while (current.getCause() != null && current.getCause() != current) {
                current = current.getCause();
            }
            String message = current.getMessage();
            return message == null ? current.getClass().getSimpleName() : message;
        }
    }
}
