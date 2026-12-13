package com.miniecommerce.common.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class TransactionNamingIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void autoConfiguredJpaRunnerLabelsTheBusinessConnectionAndPreservesPropagation() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class,
                        HibernateJpaAutoConfiguration.class, TransactionRunnerAutoConfiguration.class))
                .withPropertyValues("spring.datasource.url=" + postgres.getJdbcUrl(),
                        "spring.datasource.username=" + postgres.getUsername(),
                        "spring.datasource.password=" + postgres.getPassword(),
                        "spring.jpa.hibernate.ddl-auto=none")
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(TransactionRunner.class);
                    assertThat(context.getBean(PlatformTransactionManager.class)).isInstanceOf(JpaTransactionManager.class);
                    var runner = context.getBean(TransactionRunner.class);
                    var jdbc = new JdbcTemplate(context.getBean(DataSource.class));
                    runner.required("debcred:import:save-validation-results", () -> {
                        assertThat(label(jdbc)).isEqualTo("debcred:import:save-validation-results");
                        Integer outerPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                        runner.outsideTransaction(() -> {
                            assertThat(jdbc.queryForObject(
                                    "SELECT application_name FROM pg_stat_activity WHERE pid = ?",
                                    String.class, outerPid)).isEqualTo("debcred:import:save-validation-results");
                        });
                        runner.required("inner-required", () -> {
                            assertThat(label(jdbc)).isEqualTo("debcred:import:save-validation-results");
                            assertThat(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class)).isEqualTo(outerPid);
                        });
                        runner.requiresNew("inner-new", () -> {
                            assertThat(label(jdbc)).isEqualTo("inner-new");
                            assertThat(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class)).isNotEqualTo(outerPid);
                        });
                        assertThat(label(jdbc)).isEqualTo("debcred:import:save-validation-results");
                        runner.outsideTransaction("remote-call", () -> {
                            assertThat(label(jdbc)).isNotEqualTo("remote-call");
                            assertThat(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class)).isNotEqualTo(outerPid);
                        });
                        assertThat(label(jdbc)).isEqualTo("debcred:import:save-validation-results");
                    });
                    String readOnlyLabel = runner.readOnly("read-only", () -> label(jdbc));
                    assertThat(readOnlyLabel).isEqualTo("read-only");
                });
    }

    @Test
    void jdbcLabelResetsOnCommitAndRollbackOnTheSamePhysicalConnection() {
        var dataSource = new SingleConnectionDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword(), true);
        try {
            var jdbc = new JdbcTemplate(dataSource);
            jdbc.execute("SET application_name = 'original-session'");
            var runner = new SpringTransactionRunner(new DataSourceTransactionManager(dataSource),
                    new PostgresTransactionNameBinder(dataSource));
            // A quote verifies that the name is a bound value, never interpolated into SQL.
            runner.required("import's chunk", () -> {
                assertThat(label(jdbc)).isEqualTo("import's chunk");
            });
            assertThat(label(jdbc)).isEqualTo("original-session");
            assertThatThrownBy(() -> runner.required("rollback-chunk", (Runnable) () -> {
                assertThat(label(jdbc)).isEqualTo("rollback-chunk");
                throw new IllegalStateException("rollback");
            })).isInstanceOf(IllegalStateException.class).hasMessage("rollback");
            assertThat(label(jdbc)).isEqualTo("original-session");
            assertThatThrownBy(() -> new PostgresTransactionNameBinder(dataSource).bind("outside"))
                    .isInstanceOf(IllegalStateException.class);
        } finally {
            dataSource.destroy();
        }
    }

    private static String label(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT current_setting('application_name')", String.class);
    }
}
