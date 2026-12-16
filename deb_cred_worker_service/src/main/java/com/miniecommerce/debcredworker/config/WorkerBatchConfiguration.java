package com.miniecommerce.debcredworker.config;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.debcredworker.app.port.inbound.ApplyBalanceUpdateUseCase;
import com.miniecommerce.debcredworker.app.port.outbound.BalanceUpdateEntryPort;
import com.miniecommerce.debcredworker.domain.event.BalanceUpdateCommand;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.repository.support.JobRepositoryFactoryBean;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.batch.support.transaction.ResourcelessTransactionManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.scheduling.annotation.Scheduled;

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
    @KeyTakeWay(type = KeyTakeWayType.FLOW,
            message = "Mode poll only: scheduler reads QUEUED entries from the shared DB and calls worker.apply directly; no Kafka listener or outbox relay is involved.")
    static class PollBatchConfiguration {
        private static final Logger log = LoggerFactory.getLogger(PollBatchConfiguration.class);

        private final JobLauncher jobLauncher;
        private final JobRepository jobRepository;
        private final Job job;

        PollBatchConfiguration(JobLauncher jobLauncher, JobRepository jobRepository,
                               BalanceUpdateEntryPort entries, ApplyBalanceUpdateUseCase worker,
                               @Value("${app.worker.poll-batch-size:100}") int batchSize) {
            this.jobLauncher = jobLauncher;
            this.jobRepository = jobRepository;
            // The poll loop must not own a database transaction; each worker step commits on its
            // own so remote calls never share a transaction with attempt/entry writes.
            Step step = new StepBuilder("balanceUpdatePollStep", jobRepository)
                    .tasklet((contribution, chunkContext) -> {
                        for (BalanceUpdateCommand command : entries.pollQueued(batchSize)) {
                            try {
                                worker.apply(command);
                            } catch (RuntimeException error) {
                                Throwable cause = error;
                                while (cause.getCause() != null && cause.getCause() != cause) {
                                    cause = cause.getCause();
                                }
                                String message = cause.getMessage() == null
                                        ? cause.getClass().getSimpleName() : cause.getMessage();
                                log.warn("Entry {} failed transiently, stays QUEUED for the next round: {}",
                                        command.entryId(), message);
                            }
                        }
                        return RepeatStatus.FINISHED;
                    }, new ResourcelessTransactionManager())
                    .build();
            this.job = new JobBuilder("balanceUpdatePollJob", jobRepository).start(step).build();
        }

        @Scheduled(fixedDelayString = "${app.worker.poll-delay-ms:500}")
        @FlowStep(flow = "balance_update_approval", id = "debcred.worker.poll",
                next = @FlowNext(step = "debcred.worker.apply", via = FlowTransport.LOCAL,
                        when = "mode=poll; for each QUEUED entry read from the shared DB"))
        public void launch() throws Exception {
            JobExecution execution = jobLauncher.run(job, new JobParametersBuilder()
                    .addLong("run.id", System.currentTimeMillis())
                    .toJobParameters());
            // The in-memory repository is only kept so the job can run; drop each run so the
            // 500ms poll loop does not grow H2 indefinitely.
            jobRepository.deleteJobInstance(execution.getJobInstance());
        }

    }
}
