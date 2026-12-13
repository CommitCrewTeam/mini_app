package com.miniecommerce.common.transaction;

import java.sql.SQLException;
import javax.sql.DataSource;

import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Labels the already-bound JDBC connection; never opens a separate connection.
 */
public final class PostgresTransactionNameBinder implements TransactionNameBinder {
    private static final String SQL = "SELECT set_config('application_name', ?, true)";
    private final DataSource dataSource;

    public PostgresTransactionNameBinder(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void bind(String name) {
        Object resource = TransactionSynchronizationManager.getResource(dataSource);
        if (!(resource instanceof ConnectionHolder holder)) {
            throw new IllegalStateException("Named transaction has no JDBC connection bound to its datasource");
        }
        try {
            var connection = holder.getConnection();
            // Embedded test databases and other JDBC engines do not support set_config.
            if (!"PostgreSQL".equals(connection.getMetaData().getDatabaseProductName())) {
                return;
            }
            try (var statement = connection.prepareStatement(SQL)) {
                statement.setString(1, name);
                statement.execute();
            }
        } catch (SQLException error) {
            throw new UncategorizedSQLException("Cannot label transaction " + name, SQL, error);
        }
    }
}
