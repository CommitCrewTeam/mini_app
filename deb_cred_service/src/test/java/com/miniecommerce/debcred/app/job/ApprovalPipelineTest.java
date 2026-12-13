package com.miniecommerce.debcred.app.job;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.miniecommerce.common.transaction.SpringTransactionRunner;
import com.miniecommerce.debcred.app.port.outbound.AccountBalanceQueryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateImportRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalSummary;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.repository.support.JobRepositoryFactoryBean;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

class ApprovalPipelineTest {
    @ParameterizedTest
    @CsvSource({"Poll,true", "Poll,false", "Kafka,true", "Kafka,false"})
    void validatesBeforeGateAndQueuesOnlyWhenAllowed(String mode, boolean allowed) throws Exception {
        var database = new EmbeddedDatabaseBuilder().generateUniqueName(true)
                .setType(EmbeddedDatabaseType.H2)
                .addScript("/org/springframework/batch/core/schema-h2.sql").build();
        try {
            var factory = new JobRepositoryFactoryBean();
            factory.setDataSource(database);
            factory.setTransactionManager(new DataSourceTransactionManager(database));
            factory.afterPropertiesSet();
            var repository = factory.getObject();
            var launcher = new TaskExecutorJobLauncher();
            launcher.setJobRepository(repository);
            launcher.afterPropertiesSet();
            var entries = mock(BalanceUpdateEntryRepositoryPort.class);
            when(entries.summarizeStatuses(1L)).thenReturn(new BalanceUpdateApprovalSummary(1, 1, 0, 0, 0, 0));
            var transactionManager = new DataSourceTransactionManager(database);
            var support = spy(new ApprovalJobSupport(mock(AccountBalanceQueryPort.class),
                    mock(BalanceUpdateImportRepositoryPort.class), entries,
                    new SpringTransactionRunner(transactionManager), launcher, repository));
            var header = BalanceUpdateImport.uploading("input.csv");
            header.setId(1L);
            var context = new ApprovalJobSupport.Context(null, header, 1);
            var invalid = mock(BalanceUpdateEntry.class);
            when(invalid.getStatus()).thenReturn(BalanceUpdateEntryStatus.INVALID);
            var valid = mock(BalanceUpdateEntry.class);
            when(valid.getStatus()).thenReturn(BalanceUpdateEntryStatus.VALID);
            // A full filtered-out page must not end the validation reader.
            when(entries.findPage(1L, 0, 1)).thenReturn(List.of(invalid));
            when(entries.findPage(1L, 1, 1)).thenReturn(List.of(valid));
            when(entries.findPage(1L, 2, 1)).thenReturn(List.of());
            when(entries.findApprovableEntries(1L, 1)).thenReturn(List.of(valid), List.of());
            var events = new ArrayList<String>();
            doAnswer(call -> {
                assertEquals(List.of(valid), call.getArgument(0));
                events.add("validate");
                return null;
            }).when(support).validateApprovalEntries(anyList(), same(context));
            doAnswer(call -> {
                events.add("gate");
                context.allowQueue = allowed;
                return null;
            }).when(support).evaluateApprovalEligibility(context);

            var job = support.createApprovalJob(context, mode, 1, transactionManager, rows -> {
                assertEquals(List.of(valid), rows);
                events.add("queue");
            });
            var execution = launcher.run(job, new JobParameters());

            assertEquals(BatchStatus.COMPLETED, execution.getStatus());
            assertEquals("approve" + mode + "BalanceUpdates", job.getName());
            assertEquals(allowed ? List.of("validate", "gate", "queue") : List.of("validate", "gate"), events);
            if (!allowed) verify(entries, never()).findApprovableEntries(anyLong(), anyInt());
        } finally {
            database.shutdown();
        }
    }
}
