package com.miniecommerce.partner.controller;

import com.miniecommerce.partner.dto.PartnerRequest;
import com.miniecommerce.partner.dto.PartnerResult;
import com.miniecommerce.partner.service.PartnerService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Một endpoint duy nhất cho payment và shipping; caller bắn nguyên order message vào.
 */
@RestController
@RequestMapping("/api/v1/partner")
public class PartnerController {
    private final PartnerService service;

    public PartnerController(PartnerService service) {
        this.service = service;
    }

    @PostMapping
    public PartnerResult process(@Valid @RequestBody PartnerRequest request) {
        return service.process(request);
    }
}
