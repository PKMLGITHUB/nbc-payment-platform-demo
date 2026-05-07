package com.nbc.payment;

import com.nbc.payment.model.Payment;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

/**
 * REST controller for NBC Payment Processing API.
 * Exposes payment lifecycle endpoints consumed by mobile apps and partner systems.
 *
 * Base path: /api/v1/payments
 *
 * This controller is identical whether the CI/CD pipeline is BitBucket or GitHub Actions.
 * The build system compiles this file — it has zero knowledge of the pipeline underneath.
 */
@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    // ── POST /api/v1/payments ──────────────────────────────────────────────────

    @PostMapping
    public ResponseEntity<PaymentResponse> createPayment(
            @Valid @RequestBody PaymentRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {

        Payment payment = paymentService.processPayment(
            request.customerId(),
            request.amount(),
            request.currency(),
            request.cardToken(),
            idempotencyKey != null ? idempotencyKey : request.customerId() + "_" + System.currentTimeMillis()
        );

        HttpStatus status = payment.getStatus() == Payment.PaymentStatus.SUCCEEDED
            ? HttpStatus.CREATED
            : HttpStatus.UNPROCESSABLE_ENTITY;

        return ResponseEntity.status(status).body(PaymentResponse.from(payment));
    }

    // ── GET /api/v1/payments/{id} ──────────────────────────────────────────────

    @GetMapping("/{id}")
    public ResponseEntity<PaymentResponse> getPayment(@PathVariable String id) {
        return paymentService.findById(id)
            .map(p -> ResponseEntity.ok(PaymentResponse.from(p)))
            .orElse(ResponseEntity.notFound().build());
    }

    // ── POST /api/v1/payments/{id}/refunds ────────────────────────────────────

    @PostMapping("/{id}/refunds")
    public ResponseEntity<PaymentResponse> refundPayment(
            @PathVariable String id,
            @Valid @RequestBody RefundRequest request) {

        try {
            Payment refunded = paymentService.processRefund(id, request.amount());
            return ResponseEntity.ok(PaymentResponse.from(refunded));
        } catch (PaymentService.PaymentNotFoundException e) {
            return ResponseEntity.notFound().build();
        } catch (PaymentService.PaymentException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    // ── GET /api/v1/payments/health ────────────────────────────────────────────

    @GetMapping("/health")
    public ResponseEntity<HealthResponse> health() {
        return ResponseEntity.ok(new HealthResponse("UP", "2.4.1"));
    }

    // ── Request / Response DTOs ────────────────────────────────────────────────

    public record PaymentRequest(
        @NotBlank String customerId,
        @NotNull @DecimalMin("0.01") BigDecimal amount,
        @NotBlank @Size(min=3, max=3) String currency,
        @NotBlank String cardToken
    ) {}

    public record RefundRequest(
        @NotNull @DecimalMin("0.01") BigDecimal amount
    ) {}

    public record PaymentResponse(
        String id,
        String customerId,
        BigDecimal amount,
        String currency,
        String status,
        String maskedCardNumber,
        String cardType,
        String createdAt
    ) {
        static PaymentResponse from(Payment p) {
            return new PaymentResponse(
                p.getId(), p.getCustomerId(), p.getAmount(), p.getCurrency(),
                p.getStatus().name(), p.getMaskedCardNumber(), p.getCardType(),
                p.getCreatedAt().toString()
            );
        }
    }

    public record HealthResponse(String status, String version) {}
}
