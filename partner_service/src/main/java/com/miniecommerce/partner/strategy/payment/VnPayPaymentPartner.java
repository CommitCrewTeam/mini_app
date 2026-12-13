package com.miniecommerce.partner.strategy.payment;

import com.miniecommerce.partner.dto.PartnerRequest;
import com.miniecommerce.partner.dto.PartnerResult;
import com.miniecommerce.partner.strategy.PaymentPartner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * VNPAY strategy — giả lập, chỉ in log cho vui.
 */
@Component
public class VnPayPaymentPartner implements PaymentPartner {
    private static final Logger log = LoggerFactory.getLogger(VnPayPaymentPartner.class);

    @Override
    public String code() {
        return "VNPAY";
    }

    @Override
    public String displayName() {
        return "VNPay";
    }

    @Override
    public PartnerResult process(PartnerRequest request) {
        return switch (request.action()) {
            case AUTHORIZE -> decide(request, false);
            case CAPTURE -> decide(request, true);
            default -> throw new IllegalArgumentException("VNPAY does not support action " + request.action());
        };
    }

    private PartnerResult decide(PartnerRequest request, boolean capture) {
        log.info(
                "💳 VNPAY {} đơn {} | {} {} | fail={}",
                capture ? "chốt tiền" : "giữ tiền",
                request.orderId(),
                request.amount(),
                request.currency(),
                request.forceFail());

        if (request.forceFail()) {
            return result(
                    request,
                    capture ? "FAILED" : "DECLINED",
                    "VNPAY nói không với đơn " + request.orderId() + " 😢");
        }
        return result(
                request,
                capture ? "CAPTURED" : "AUTHORIZED",
                "VNPAY xử lý xong đơn " + request.orderId() + " ✅");
    }

    private PartnerResult result(PartnerRequest request, String status, String message) {
        return new PartnerResult(code(), request.action(), status, null, null, 0, 0, message);
    }
}
