package com.miniecommerce.debcredworker.app.job;

import com.miniecommerce.debcredworker.app.port.inbound.ApplyBalanceUpdateUseCase;
import com.miniecommerce.debcredworker.app.port.outbound.BalanceUpdateEntryPort;
import com.miniecommerce.debcredworker.domain.event.BalanceUpdateCommand;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Case 1 (app.worker.mode=poll): the worker itself polls QUEUED entries from the shared database
 * and calls account_service. A transient failure leaves the entry QUEUED so the next round retries.
 */
@Component
@ConditionalOnProperty(name = "app.worker.mode", havingValue = "poll")
public class BalanceUpdatePollingJob {
    private static final Logger log = LoggerFactory.getLogger(BalanceUpdatePollingJob.class);

    private final BalanceUpdateEntryPort entries;
    private final ApplyBalanceUpdateUseCase worker;
    private final int batchSize;
    private final ExecutorService pool;

    public BalanceUpdatePollingJob(BalanceUpdateEntryPort entries, ApplyBalanceUpdateUseCase worker,
            @Value("${app.worker.poll-batch-size:100}") int batchSize,
            @Value("${app.worker.poll-threads:10}") int threads) {
        this.entries = entries;
        this.worker = worker;
        this.batchSize = batchSize;
        this.pool = Executors.newFixedThreadPool(threads);
    }

    @Scheduled(fixedDelayString = "${app.worker.poll-delay-ms:500}")
    public void poll() {
        List<BalanceUpdateCommand> commands = entries.pollQueued(batchSize);
        if (commands.isEmpty()) {
            return;
        }
        List<Future<?>> futures = new ArrayList<>();
        for (BalanceUpdateCommand command : commands) {
            futures.add(pool.submit(() -> applyQuietly(command)));
        }
        for (Future<?> future : futures) {
            try {
                future.get();
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return;
            } catch (ExecutionException error) {
                log.warn("Poll task failed unexpectedly", error.getCause());
            }
        }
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

    @PreDestroy
    public void shutdown() {
        pool.shutdown();
    }
}
