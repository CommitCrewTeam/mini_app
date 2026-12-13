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
 * GHN strategy — giả lập, chỉ in log cho vui.
 */
@Component
public class GhnShipperPartner implements ShipperPartner {
    private static final Logger log = LoggerFactory.getLogger(GhnShipperPartner.class);

    private final long baseFee;
    private final int estimatedDays;

    public GhnShipperPartner(
            @Value("${partner.shippers.ghn.base-fee:30000}") long baseFee,
            @Value("${partner.shippers.ghn.estimated-days:2}") int estimatedDays) {
        this.baseFee = baseFee;
        this.estimatedDays = estimatedDays;
    }

    @Override
    public String code() {
        return "GHN";
    }

    @Override
    public String displayName() {
        return "Giao Hàng Nhanh";
    }

    @Override
    public PartnerResult process(PartnerRequest request) {
        return switch (request.action()) {
            case CREATE -> create(request);
            case TRACK -> track(request);
            case CANCEL -> cancel(request);
            default -> throw new IllegalArgumentException("GHN does not support action " + request.action());
        };
    }

    private PartnerResult create(PartnerRequest request) {
        String trackingCode = "GHN" + randomDigits();
        long fee = baseFee + (request.weightGram() / 1000) * 5000;
        String receiver = receiver(request);
        log.info(
                "🚚 GHN nhận đơn {} | giao cho {} | phí {} | tracking {}",
                request.orderId(),
                receiver,
                fee,
                trackingCode);
        return new PartnerResult(
                code(),
                request.action(),
                "READY_TO_PICK",
                null,
                trackingCode,
                fee,
                estimatedDays,
                "GHN đã nhận đơn " + request.orderId() + ", shipper chuẩn bị lên đường 🏍️");
    }

    private PartnerResult track(PartnerRequest request) {
        log.info("📦 GHN đang giao {}", request.trackingCode());
        return new PartnerResult(
                code(),
                request.action(),
                "DELIVERING",
                null,
                request.trackingCode(),
                0,
                estimatedDays,
                "GHN đang giao " + request.trackingCode());
    }

    private PartnerResult cancel(PartnerRequest request) {
        log.info("🛑 GHN huỷ đơn {}", request.trackingCode());
        return new PartnerResult(
                code(),
                request.action(),
                "CANCELLED",
                null,
                request.trackingCode(),
                0,
                estimatedDays,
                "GHN đã huỷ " + request.trackingCode());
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
