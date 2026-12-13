package com.miniecommerce.partner.strategy.shipping;

import com.miniecommerce.partner.dto.PartnerRequest;
import com.miniecommerce.partner.dto.PartnerResult;
import com.miniecommerce.partner.strategy.ShipperPartner;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * GHTK strategy — giả lập, chỉ in log cho vui.
 */
@Component
public class GhtkShipperPartner implements ShipperPartner {
    private static final Logger log = LoggerFactory.getLogger(GhtkShipperPartner.class);

    private final long baseFee;
    private final int estimatedDays;

    public GhtkShipperPartner(
            @Value("${partner.shippers.ghtk.base-fee:25000}") long baseFee,
            @Value("${partner.shippers.ghtk.estimated-days:1}") int estimatedDays) {
        this.baseFee = baseFee;
        this.estimatedDays = estimatedDays;
    }

    @Override
    public String code() {
        return "GHTK";
    }

    @Override
    public String displayName() {
        return "Giao Hàng Tiết Kiệm";
    }

    @Override
    public PartnerResult process(PartnerRequest request) {
        return switch (request.action()) {
            case CREATE -> create(request);
            case TRACK -> track(request);
            case CANCEL -> cancel(request);
            default -> throw new IllegalArgumentException("GHTK does not support action " + request.action());
        };
    }

    private PartnerResult create(PartnerRequest request) {
        String trackingCode = "GHTK" + randomDigits();
        long fee = baseFee + (request.weightGram() / 1000) * 4000;
        String receiver = receiver(request);
        log.info(
                "🛵 GHTK nhận đơn {} | giao cho {} | phí {} | tracking {}",
                request.orderId(),
                receiver,
                fee,
                trackingCode);
        return new PartnerResult(
                code(),
                request.action(),
                "WAITING_PICKUP",
                null,
                trackingCode,
                fee,
                estimatedDays,
                "GHTK đã tạo đơn " + request.orderId() + ", đang chờ lấy hàng 📦");
    }

    private PartnerResult track(PartnerRequest request) {
        log.info("📦 GHTK đang vận chuyển {}", request.trackingCode());
        return new PartnerResult(
                code(),
                request.action(),
                "IN_TRANSIT",
                null,
                request.trackingCode(),
                0,
                estimatedDays,
                "GHTK đang vận chuyển " + request.trackingCode());
    }

    private PartnerResult cancel(PartnerRequest request) {
        log.info("🛑 GHTK huỷ đơn {}", request.trackingCode());
        return new PartnerResult(
                code(),
                request.action(),
                "CANCELLED",
                null,
                request.trackingCode(),
                0,
                estimatedDays,
                "GHTK đã huỷ " + request.trackingCode());
    }

    private static String receiver(PartnerRequest request) {
        return request.receiverName() == null || request.receiverName().isBlank()
                ? "khách hàng"
                : request.receiverName();
    }

    private String randomDigits() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
    }
}
