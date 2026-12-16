package com.miniecommerce.auth.adapter.outbound.persistence.jpa;

import java.util.List;

import org.springframework.stereotype.Component;

import com.miniecommerce.auth.app.port.outbound.persistence.LedgerTransactionPort;
import com.miniecommerce.auth.domain.LedgerPojo.LedgerTransactionEntry;

import jakarta.persistence.EntityManager;

@Component
public class LedgerTransactionPersistenceAdapter implements LedgerTransactionPort {

    private static final String INSERT_PREFIX = """
            INSERT INTO ledger_transaction
                (transaction_id, account_id, direction, amount, currency,
                 balance_after, type, idempotency_key, reference_id)
            VALUES
            """;

    private final EntityManager entityManager;

    public LedgerTransactionPersistenceAdapter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public void recordEntries(List<LedgerTransactionEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return;
        }
        StringBuilder sql = new StringBuilder(INSERT_PREFIX);
        int parameter = 1;
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) {
                sql.append(", ");
            }
            sql.append('(');
            for (int column = 0; column < 9; column++) {
                if (column > 0) {
                    sql.append(", ");
                }
                sql.append('?').append(parameter++);
            }
            sql.append(')');
        }
        var query = entityManager.createNativeQuery(sql.toString());
        int index = 1;
        for (LedgerTransactionEntry entry : entries) {
            query.setParameter(index++, entry.transactionId());
            query.setParameter(index++, entry.accountId());
            query.setParameter(index++, entry.direction().name());
            query.setParameter(index++, entry.amount());
            query.setParameter(index++, entry.currency());
            query.setParameter(index++, entry.balanceAfter());
            query.setParameter(index++, entry.type().name());
            query.setParameter(index++, entry.idempotencyKey());
            query.setParameter(index++, entry.referenceId());
        }
        query.executeUpdate();
    }
}
