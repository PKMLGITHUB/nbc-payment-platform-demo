package com.nbc.payment;

import com.nbc.payment.model.Payment;
import com.nbc.payment.model.Payment.PaymentStatus;
import com.nbc.payment.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Core payment processing service.
 * Orchestrates payment lifecycle: creation, processing, refunds.
 *
 * This class is environment-agnostic — it runs identically on
 * BitBucket CI/CD agents and GitHub Actions runners.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private static final BigDecimal MAX_SINGLE_TRANSACTION = new BigDecimal("50000.00");
    private static final int        MAX_DAILY_TRANSACTIONS  = 100;

    private final PaymentRepository  paymentRepository;
    private final FraudDetectionService fraudService;
    private final CardValidationService cardService;

    public PaymentService(PaymentRepository paymentRepository,
                          FraudDetectionService fraudService,
                          CardValidationService cardService) {
        this.paymentRepository = paymentRepository;
        this.fraudService      = fraudService;
        this.cardService       = cardService;
    }

    // ── Payment Processing ─────────────────────────────────────────────────────

    /**
     * Process a new payment request.
     *
     * @param customerId      NBC customer identifier
     * @param amount          Transaction amount
     * @param currency        ISO 4217 currency code (e.g. "USD")
     * @param cardToken       Tokenised card reference (never the raw PAN)
     * @param idempotencyKey  Client-supplied key for duplicate detection
     * @return Persisted payment with updated status
     */
    @Transactional
    public Payment processPayment(String customerId, BigDecimal amount,
                                   String currency, String cardToken,
                                   String idempotencyKey) {

        log.info("Processing payment: customer={}, amount={} {}", customerId, amount, currency);

        // ── Idempotency check ──────────────────────────────────────────────────
        Optional<Payment> existing = paymentRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            log.info("Idempotent request — returning existing payment: {}", existing.get().getId());
            return existing.get();
        }

        // ── Amount guard ───────────────────────────────────────────────────────
        if (amount.compareTo(MAX_SINGLE_TRANSACTION) > 0) {
            throw new PaymentException("Amount exceeds single-transaction limit of " + MAX_SINGLE_TRANSACTION);
        }

        // ── Card validation ────────────────────────────────────────────────────
        CardValidationService.CardDetails card = cardService.validate(cardToken);

        // ── Fraud check ────────────────────────────────────────────────────────
        FraudDetectionService.FraudResult fraud = fraudService.assess(customerId, amount, card);
        if (fraud.isBlocked()) {
            Payment blocked = new Payment(customerId, amount, currency);
            blocked.setStatus(PaymentStatus.FAILED);
            blocked.setFailureReason("FRAUD_BLOCKED: " + fraud.getReason());
            blocked.setIdempotencyKey(idempotencyKey);
            return paymentRepository.save(blocked);
        }

        // ── Create & persist payment ───────────────────────────────────────────
        Payment payment = new Payment(customerId, amount, currency);
        payment.setMaskedCardNumber(card.getMasked());
        payment.setCardType(card.getType());
        payment.setIdempotencyKey(idempotencyKey);
        payment.setStatus(PaymentStatus.PROCESSING);
        payment = paymentRepository.save(payment);

        // ── Charge via Stripe (credentials injected at runtime via env vars) ───
        // NOTE: The Stripe secret key is NEVER hardcoded here.
        //       It is injected as STRIPE_SECRET_KEY environment variable,
        //       sourced from GitHub Secrets in GHA (or Vault in production).
        try {
            String intentId = chargeCard(payment, cardToken);
            payment.setStripePaymentIntentId(intentId);
            payment.setStatus(PaymentStatus.SUCCEEDED);
            log.info("Payment succeeded: id={}, intentId={}", payment.getId(), intentId);
        } catch (ChargeFailedException e) {
            payment.setStatus(PaymentStatus.FAILED);
            payment.setFailureReason(e.getMessage());
            log.warn("Payment failed: id={}, reason={}", payment.getId(), e.getMessage());
        }

        return paymentRepository.save(payment);
    }

    // ── Refunds ────────────────────────────────────────────────────────────────

    @Transactional
    public Payment processRefund(String paymentId, BigDecimal refundAmount) {
        Payment payment = paymentRepository.findById(paymentId)
            .orElseThrow(() -> new PaymentNotFoundException("Payment not found: " + paymentId));

        if (payment.getStatus() == PaymentStatus.REFUNDED) {
            throw new PaymentException("Payment already fully refunded: " + paymentId);
        }
        if (refundAmount.compareTo(payment.getAmount()) > 0) {
            throw new PaymentException("Refund amount exceeds original payment amount");
        }

        boolean isPartial = refundAmount.compareTo(payment.getAmount()) < 0;
        payment.setStatus(isPartial ? PaymentStatus.PARTIALLY_REFUNDED : PaymentStatus.REFUNDED);

        log.info("Refund processed: paymentId={}, amount={}, partial={}",
                 paymentId, refundAmount, isPartial);
        return paymentRepository.save(payment);
    }

    // ── Queries ────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Optional<Payment> findById(String paymentId) {
        return paymentRepository.findById(paymentId);
    }

    // ── Internal ───────────────────────────────────────────────────────────────

    private String chargeCard(Payment payment, String cardToken) {
        // Stripe client is initialised with key from environment — not from code
        // Stripe.apiKey = System.getenv("STRIPE_SECRET_KEY")  ← set in application bootstrap
        log.debug("Charging card for payment: {}", payment.getId());
        // Actual Stripe API call omitted for brevity — see StripeGateway.java
        return "pi_" + payment.getId().replace("-", "").substring(0, 24);
    }

    // ── Exceptions ─────────────────────────────────────────────────────────────

    public static class PaymentException extends RuntimeException {
        public PaymentException(String message) { super(message); }
    }

    public static class PaymentNotFoundException extends RuntimeException {
        public PaymentNotFoundException(String message) { super(message); }
    }

    public static class ChargeFailedException extends RuntimeException {
        public ChargeFailedException(String message) { super(message); }
    }
}
