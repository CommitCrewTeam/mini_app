package com.miniecommerce.auth.app.job;

import com.miniecommerce.common.batch.SpringBatchSupport.JobLifeCycle;
import com.miniecommerce.auth.app.port.outbound.PasswordHasherPort;
import com.miniecommerce.auth.domain.AccountImportPojo.AccountImportRecord;
import com.miniecommerce.auth.domain.AccountImportPojo.AccountImportRow;
import com.miniecommerce.auth.domain.enums.Direction;
import com.miniecommerce.auth.domain.enums.LedgerEntryType;
import com.miniecommerce.common.storage.FileUtil;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.batch.item.ItemReader;
import org.springframework.batch.item.ItemWriter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
public class AccountImportBatchConfiguration {

    public static final String JOB_NAME = "accountImportJob";
    public static final String STEP_NAME = "accountImportStep";

    /**
     * Writes accounts directly to the tables. There is deliberately no application-level validation:
     * NOT NULL, UNIQUE and type checks are left to PostgreSQL.
     */
    private static final String INSERT_ACCOUNT_SQL =
            """
                    INSERT INTO auth_accounts (username, password_hash, active, created_at, updated_at)
                    VALUES (?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                    ON CONFLICT (username) DO NOTHING
                    """;

    private static final String INSERT_BALANCE_AND_OPENING_JOURNAL_SQL =
            """
                    WITH new_balance AS (
                        INSERT INTO account_balance (account_id, currency, balance, version, updated_at)
                        SELECT a.id, ?, ?, 0, CURRENT_TIMESTAMP
                        FROM auth_accounts a
                        WHERE a.username = ?
                        ON CONFLICT (account_id) DO NOTHING
                        RETURNING account_id, balance
                    ),
                    new_journal AS (
                        INSERT INTO ledger_transaction
                            (transaction_id, account_id, direction, amount, currency,
                             balance_after, type, idempotency_key, reference_id)
                        SELECT ?, account_id, ?, balance, ?, balance, ?,
                               'IMPORT:' || account_id, account_id::text
                        FROM new_balance
                        WHERE balance <> 0
                    )
                    SELECT account_id FROM new_balance
                    """;

    @Bean
    @StepScope
    public AccountImportItemReader accountImportReader(
            @Value("#{jobParameters['inputFile']}") String inputFile) {
        return new AccountImportItemReader(Path.of(inputFile));
    }

    @Bean
    public ItemProcessor<AccountImportRow, AccountImportRecord> accountImportProcessor(
            PasswordHasherPort passwordHasher) {
        return row ->
                new AccountImportRecord(
                        row.username().trim().toLowerCase(Locale.ROOT),
                        passwordHasher.hash(row.password()),
                        row.balance(),
                        row.active());
    }

    @Bean
    public ItemWriter<AccountImportRecord> accountImportWriter(
            JdbcTemplate jdbcTemplate,
            @Value("${app.account.currency:VND}") String currency) {
        return chunk -> {
            List<AccountImportRecord> accounts = List.copyOf(chunk.getItems());
            jdbcTemplate.batchUpdate(
                    INSERT_ACCOUNT_SQL,
                    accounts.stream()
                            .map(
                                    account ->
                                            new Object[]{
                                                    account.username(), account.passwordHash(), account.active()
                                            })
                            .toList());
            for (AccountImportRecord account : accounts) {
                long balance = account.balance();
                // Opening balance and journal share the batch chunk transaction and one SQL statement.
                jdbcTemplate.query(
                        INSERT_BALANCE_AND_OPENING_JOURNAL_SQL,
                        statement -> {
                            statement.setString(1, currency);
                            statement.setLong(2, balance);
                            statement.setString(3, account.username());
                            statement.setObject(4, UUID.randomUUID());
                            statement.setString(5, Direction.CREDIT.name());
                            statement.setString(6, currency);
                            statement.setString(7, LedgerEntryType.IMPORT.name());
                        },
                        resultSet -> null);
            }
        };
    }

    @Bean(STEP_NAME)
    public Step accountImportStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            @Qualifier("accountImportReader") ItemReader<AccountImportRow> reader,
            @Qualifier("accountImportProcessor")
            ItemProcessor<AccountImportRow, AccountImportRecord> processor,
            @Qualifier("accountImportWriter") ItemWriter<AccountImportRecord> writer,
            @Value("${app.account-import.chunk-size:500}") int chunkSize) {
        return new StepBuilder(STEP_NAME, jobRepository)
                .<AccountImportRow, AccountImportRecord>chunk(chunkSize, transactionManager)
                .reader(reader)
                .processor(processor)
                .writer(writer)
                .build();
    }

    @Bean(JOB_NAME)
    public Job accountImportJob(
            JobRepository jobRepository, @Qualifier(STEP_NAME) Step step, FileUtil fileUtil) {
        return new JobBuilder(JOB_NAME, jobRepository)
                .preventRestart()
                // The job owns the temporary upload from the moment it is submitted.
                .listener(JobLifeCycle.afterJobFactory(execution -> fileUtil.deleteQuietly(
                        execution.getJobParameters().getString("inputFile"))))
                .start(step)
                .build();
    }
}
