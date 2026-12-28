package com.clinicpilot.billing;

import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.billing.BillingService.BillRequest;
import com.clinicpilot.billing.BillingService.BillingResponse;
import com.clinicpilot.billing.BillingService.PaymentRequest;
import com.clinicpilot.billing.BillingService.VoidRequest;
import com.clinicpilot.security.CurrentUser;

import jakarta.validation.Valid;

/** The bill and payments of a visit. Doctors and receptionists both take payments. */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasAnyRole('DOCTOR', 'RECEPTIONIST')")
public class BillingController {

    private final BillingService billingService;

    public BillingController(BillingService billingService) {
        this.billingService = billingService;
    }

    @GetMapping("/appointments/{id}/billing")
    public BillingResponse get(@PathVariable("id") UUID appointmentId) {
        return billingService.get(appointmentId);
    }

    @PutMapping("/appointments/{id}/bill")
    public BillingResponse setBill(@PathVariable("id") UUID appointmentId, @Valid @RequestBody BillRequest request,
                                   @AuthenticationPrincipal Jwt jwt) {
        return billingService.setBill(appointmentId, request.amount(), CurrentUser.from(jwt));
    }

    @PostMapping("/appointments/{id}/payments")
    public BillingResponse addPayment(@PathVariable("id") UUID appointmentId,
                                      @Valid @RequestBody PaymentRequest request,
                                      @AuthenticationPrincipal Jwt jwt) {
        return billingService.addPayment(appointmentId, request, CurrentUser.from(jwt));
    }

    @PostMapping("/payments/{id}/void")
    public BillingResponse voidPayment(@PathVariable("id") UUID paymentId, @Valid @RequestBody VoidRequest request,
                                       @AuthenticationPrincipal Jwt jwt) {
        return billingService.voidPayment(paymentId, request.reason(), CurrentUser.from(jwt));
    }
}
