package com.miniecommerce.auth.app.job;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobExecutionListener;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.batch.item.ItemReader;
import org.springframework.batch.item.ItemWriter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import com.miniecommerce.auth.app.port.outbound.PasswordHasherPort;
import com.miniecommerce.auth.domain.AccountImportPojo.AccountImportRecord;
import com.miniecommerce.auth.domain.AccountImportPojo.AccountImportRow;
import com.miniecommerce.auth.domain.enums.LedgerDirection;
import com.miniecommerce.auth.domain.enums.LedgerTransactionType;
import com.miniecommerce.common.storage.FileUtil;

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
      INSERT INTO auth_accounts (id, username, password_hash, active, created_at, updated_at)
      VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
      ON CONFLICT (username) DO NOTHING
      """;

  private static final String SELECT_ACCOUNT_ID_SQL =
      "SELECT id FROM auth_accounts WHERE username = ?";

  private static final String INSERT_BALANCE_SQL =
      """
      INSERT INTO account_balance (account_id, currency, balance, version, updated_at)
      VALUES (?, ?, ?, 0, CURRENT_TIMESTAMP)
      ON CONFLICT (account_id) DO NOTHING
      """;

  private static final String INSERT_LEDGER_SQL =
      """
      INSERT INTO ledger_transaction
        (transaction_id, account_id, direction, amount, currency, balance_after,
         type, idempotency_key, reference_id, created_at)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
      """;

  @Bean
  @StepScope
  public ItemReader<AccountImportRow> accountImportReader(
      @Value("#{jobParameters['inputFile']}") String inputFile) {
    return new AccountImportItemReader(Path.of(inputFile));
  }

  @Bean
  public ItemProcessor<AccountImportRow, AccountImportRecord> accountImportProcessor(
      PasswordHasherPort passwordHasher) {
    return row ->
        new AccountImportRecord(
            UUID.randomUUID(),
            row.username().trim().toLowerCase(Locale.ROOT),
            passwordHasher.hash(row.password()),
            row.balance(),
            row.active());
  }

  @Bean
  public ItemWriter<AccountImportRecord> accountImportWriter(
      JdbcTemplate jdbcTemplate, @Value("${app.account.currency:VND}") String currency) {
    return chunk -> writeAccounts(jdbcTemplate, currency, chunk);
  }

  private static void writeAccounts(
      JdbcTemplate jdbcTemplate, String currency, Chunk<? extends AccountImportRecord> chunk) {
    List<AccountImportRecord> accounts = List.copyOf(chunk.getItems());
    jdbcTemplate.batchUpdate(
        INSERT_ACCOUNT_SQL,
        accounts.stream()
            .map(
                account ->
                    new Object[] {
                      account.id(), account.username(), account.passwordHash(), account.active()
                    })
            .toList());
    for (AccountImportRecord account : accounts) {
      UUID accountId =
          jdbcTemplate.queryForObject(SELECT_ACCOUNT_ID_SQL, UUID.class, account.username());
      long balance = account.balance();
      int inserted = jdbcTemplate.update(INSERT_BALANCE_SQL, accountId, currency, balance);
      long amount = Math.abs(balance);
      // The balance row is the guard: a re-imported username never books a second opening entry.
      if (inserted == 1 && amount > 0) {
        jdbcTemplate.update(
            INSERT_LEDGER_SQL,
            UUID.randomUUID(),
            accountId,
            (balance >= 0 ? LedgerDirection.CREDIT : LedgerDirection.DEBIT).name(),
            amount,
            currency,
            balance,
            LedgerTransactionType.IMPORT.name(),
            "IMPORT:" + account.username(),
            null);
      }
    }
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
        .listener(
            new JobExecutionListener() {
              @Override
              public void afterJob(JobExecution execution) {
                // The job owns the temporary upload from the moment it is submitted.
                fileUtil.deleteQuietly(execution.getJobParameters().getString("inputFile"));
              }
            })
        .start(step)
        .build();
  }
}
