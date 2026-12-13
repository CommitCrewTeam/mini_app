package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/**
 * One payment order row; the id is the order id, so it doubles as the idempotency key.
 */
@Table("payment_order")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentOrderEntity {

    @Id
    private Long id;
    private Long sourceAccountId;
    private long amount;
    private String currency;
    private String status;
    @KeyTakeWay(type = KeyTakeWayType.DOMAIN,
            message = "Hold id from the transaction service; null until the hold exists.")
    private String holdId;
    @KeyTakeWay(type = KeyTakeWayType.DOMAIN,
            message = "Ledger posting id; null when the payment was reversed or failed.")
    private String ledgerTxnId;
    @KeyTakeWay(type = KeyTakeWayType.CONCURRENCY,
            message = "Last applied worker transition. Replies with a lower number update zero rows, so a stale or replayed reply cannot overwrite a newer state.")
    private long paymentWorkerSagaVersion;
    @KeyTakeWay(type = KeyTakeWayType.READABILITY,
            message = "Worker saga step after the last applied transition. Stored for tracing only; the own status column drives the state machine.")
    private String paymentWorkerSagaState;
    private String[] sagaStepFail;
}
