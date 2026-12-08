package com.miniecommerce.partner.controller;

import com.miniecommerce.partner.dto.AuthorizationRequest;
import com.miniecommerce.partner.dto.CaptureRequest;
import com.miniecommerce.partner.dto.PartnerAccepted;
import com.miniecommerce.partner.service.PartnerService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/partner")
public class PartnerController {
  private final PartnerService service;

  public PartnerController(PartnerService service) {
    this.service = service;
  }

  @PostMapping("/authorizations")
  public ResponseEntity<PartnerAccepted> authorize(
      @Valid @RequestBody AuthorizationRequest request) {
    return ResponseEntity.accepted().body(service.authorize(request));
  }

  @PostMapping("/captures")
  public ResponseEntity<PartnerAccepted> capture(@Valid @RequestBody CaptureRequest request) {
    return ResponseEntity.accepted().body(service.capture(request));
  }
}
