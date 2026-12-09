--liquibase formatted sql
--changeset codex:002-order-outbox
CREATE TABLE inbox (
    consumer varchar(100) NOT NULL,
    event_id bigint NOT NULL,
    processed_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (consumer, event_id)
);

COMMENT ON TABLE inbox IS 'Dùng chung cho các consumer trong service; mỗi consumer chỉ ghi hiệu ứng nghiệp vụ một lần cho cùng event. Ghi inbox, nghiệp vụ và outbox trong cùng transaction; commit xong mới ACK broker.';
COMMENT ON COLUMN inbox.consumer IS 'Tên logic của handler/consumer, dùng chung giữa các instance; không phải ID pod. Mỗi consumer có thể xử lý độc lập cùng một event.';
COMMENT ON COLUMN inbox.event_id IS 'Numeric deduplication key; order.payment_result uses orderId, stable across retries.';
COMMENT ON COLUMN inbox.processed_at IS 'Thời điểm ghi dấu xử lý; bản ghi chỉ có hiệu lực khi transaction commit. Nghiệp vụ lỗi thì inbox cũng rollback.';

CREATE TABLE order_outbox (
    id varchar(64) PRIMARY KEY,
    aggregate_id varchar(64) NOT NULL,
    aggregate_type varchar(100) NOT NULL,
    topic varchar(255) NOT NULL,
    message_key varchar(255) NOT NULL,
    event_type varchar(100) NOT NULL,
    payload text NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PUBLISHED')),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at timestamptz,
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error text,
    CHECK ((status = 'PENDING' AND published_at IS NULL)
        OR (status = 'PUBLISHED' AND published_at IS NOT NULL)),
    UNIQUE (aggregate_id)
);
CREATE INDEX idx_order_outbox_pending ON order_outbox(next_attempt_at, created_at) WHERE status = 'PENDING';

COMMENT ON TABLE order_outbox IS 'Message chờ gửi Kafka, được ghi cùng transaction với nghiệp vụ.';
COMMENT ON COLUMN order_outbox.id IS 'ID duy nhất của message (chuỗi UUID); giữ nguyên khi retry, gửi qua Kafka header message_id để consumer chống trùng.';
COMMENT ON COLUMN order_outbox.topic IS 'Topic Kafka nhận message, ví dụ order.create_payment.command.payment_order.';
COMMENT ON COLUMN order_outbox.message_key IS 'Key khi publish Kafka; hiện dùng orderId để các message cùng order vào cùng partition của topic.';
COMMENT ON COLUMN order_outbox.event_type IS 'Loại event hoặc command, ví dụ OrderPlacedEvent, ReserveStockCommand, PaymentCommand.';
COMMENT ON COLUMN order_outbox.aggregate_type IS 'Loại đối tượng nghiệp vụ phát sinh message; hiện là Order.';
COMMENT ON COLUMN order_outbox.aggregate_id IS 'ID đối tượng nghiệp vụ phát sinh message; hiện là orderId.';
COMMENT ON COLUMN order_outbox.payload IS 'Nội dung message dạng chuỗi JSON, được gửi nguyên vẹn khi retry.';
COMMENT ON COLUMN order_outbox.status IS 'PENDING: chờ gửi hoặc chờ retry; PUBLISHED: broker đã ACK và DB đã ghi nhận thành công.';
COMMENT ON COLUMN order_outbox.attempts IS 'Số lần gửi thất bại đã ghi nhận; tăng khi gửi lỗi, không tăng khi gửi thành công.';
COMMENT ON COLUMN order_outbox.last_error IS 'Loại lỗi và thông báo lỗi gửi gần nhất; xóa khi publish thành công.';
COMMENT ON COLUMN order_outbox.created_at IS 'Thời điểm tạo bản ghi outbox trong transaction nghiệp vụ.';
COMMENT ON COLUMN order_outbox.published_at IS 'Thời điểm DB ghi nhận publish thành công sau broker ACK; NULL khi chưa ghi nhận thành công.';
COMMENT ON COLUMN order_outbox.next_attempt_at IS 'Thời điểm sớm nhất job được thử gửi lại message, phục vụ retry có backoff.';

CREATE INDEX idx_orders_payment_pending ON orders(updated_at, id)
    WHERE status IN ('AWAITING_PAYMENT','PAYMENT_PROCESSING');
