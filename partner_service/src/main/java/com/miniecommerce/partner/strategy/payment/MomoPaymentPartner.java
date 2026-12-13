package com.miniecommerce.partner.strategy.payment;

import com.miniecommerce.partner.dto.PartnerRequest;
import com.miniecommerce.partner.dto.PartnerResult;
import com.miniecommerce.partner.strategy.PaymentPartner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * MOMO strategy — giả lập, chỉ in log cho vui.
 */
@Component
public class MomoPaymentPartner implements PaymentPartner {
    private static final Logger log = LoggerFactory.getLogger(MomoPaymentPartner.class);

    @Override
    public String code() {
        return "MOMO";
    }

    @Override
    public String displayName() {
        return "MoMo e-wallet";
    }

    @Override
    public PartnerResult process(PartnerRequest request) {
        return switch (request.action()) {
            case AUTHORIZE -> decide(request, false);
            case CAPTURE -> decide(request, true);
            default -> throw new IllegalArgumentException("MOMO does not support action " + request.action());
        };
    }

    private PartnerResult decide(PartnerRequest request, boolean capture) {
        log.info(
                "📱 MOMO {} đơn {} | {} {} | fail={}",
                capture ? "trừ ví" : "giữ ví",
                request.orderId(),
                request.amount(),
                request.currency(),
                request.forceFail());

        if (request.forceFail()) {
            return result(
                    request,
                    capture ? "FAILED" : "DECLINED",
                    "MoMo hết tiền rồi, đơn " + request.orderId() + " bị từ chối 😅");
        }
        return result(
                request,
                capture ? "CAPTURED" : "AUTHORIZED",
                "MoMo ví mượt, đơn " + request.orderId() + " xong 🚀");
    }

    private PartnerResult result(PartnerRequest request, String status, String message) {
        return new PartnerResult(code(), request.action(), status, null, null, 0, 0, message);
    }
}
