package com.nbc.payment.worker;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.retry.annotation.Backoff;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Kafka consumer for async payment event processing.
 *
 * Consumes events from the NBC payment platform event stream and
 * performs downstream actions: fraud scoring, ledger updates, notifications.
 *
 * Topic topology:
 *   payment.events.created   → fraud scoring + ledger credit
 *   payment.events.succeeded → customer notification + analytics
 *   payment.events.failed    → retry queue + alerting
 *   payment.events.refunded  → ledger debit + customer notification
 *
 * This class is build-system agnostic — it compiles identically under
 * BitBucket CI and GitHub Actions. The Kafka credentials are injected
 * at runtime via environment variables, never stored in code.
 */
@Component
public class PaymentEventProcessor {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventProcessor.class);

    private final FraudScoringService  fraudScoringService;
    private final LedgerService        ledgerService;
    private final NotificationService  notificationService;
    private final DeadLetterService    deadLetterService;

    public PaymentEventProcessor(FraudScoringService fraudScoringService,
                                  LedgerService ledgerService,
                                  NotificationService notificationService,
                                  DeadLetterService deadLetterService) {
        this.fraudScoringService = fraudScoringService;
        this.ledgerService       = ledgerService;
        this.notificationService = notificationService;
        this.deadLetterService   = deadLetterService;
    }

    // ── payment.events.created ─────────────────────────────────────────────────

    @KafkaListener(topics = "payment.events.created", groupId = "payment-worker-fraud")
    @Retryable(maxAttempts = 3, backoff = @Backoff(delay = 1000, multiplier = 2))
    public void onPaymentCreated(
            @Payload Map<String, Object> event,
            @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
            @Header(KafkaHeaders.OFFSET) long offset) {

        String paymentId = (String) event.get("paymentId");
        log.info("Processing payment.created event: paymentId={}, partition={}, offset={}",
                 paymentId, partition, offset);

        // Async fraud score — does not block the API response path
        FraudScoringService.FraudScore score = fraudScoringService.scoreAsync(paymentId, event);

        if (score.isHighRisk()) {
            log.warn("High-risk payment flagged for manual review: paymentId={}, score={}",
                     paymentId, score.getScore());
            notificationService.alertFraudTeam(paymentId, score);
        }

        // Credit the merchant ledger on payment creation
        ledgerService.creditPending(paymentId, event);
        log.debug("Ledger credit pending applied: paymentId={}", paymentId);
    }

    // ── payment.events.succeeded ───────────────────────────────────────────────

    @KafkaListener(topics = "payment.events.succeeded", groupId = "payment-worker-notify")
    public void onPaymentSucceeded(@Payload Map<String, Object> event) {
        String paymentId  = (String) event.get("paymentId");
        String customerId = (String) event.get("customerId");

        log.info("Payment succeeded — sending customer confirmation: paymentId={}", paymentId);

        // Confirm ledger credit
        ledgerService.confirmCredit(paymentId, event);

        // Customer notification (email + push)
        notificationService.sendPaymentConfirmation(customerId, paymentId, event);

        log.info("Payment success pipeline complete: paymentId={}", paymentId);
    }

    // ── payment.events.failed ──────────────────────────────────────────────────

    @KafkaListener(topics = "payment.events.failed", groupId = "payment-worker-dlq")
    public void onPaymentFailed(@Payload Map<String, Object> event) {
        String paymentId = (String) event.get("paymentId");
        String reason    = (String) event.get("failureReason");

        log.warn("Payment failed event received: paymentId={}, reason={}", paymentId, reason);

        // Reverse pending ledger entry
        ledgerService.reversePending(paymentId);

        // Customer notification — card decline or failure
        notificationService.sendPaymentFailureAlert((String) event.get("customerId"), paymentId, reason);

        // Route to DLQ for operations team review if repeated failures
        if ("FRAUD_BLOCKED".equals(reason) || "CARD_STOLEN".equals(reason)) {
            deadLetterService.enqueue(paymentId, event, "MANUAL_REVIEW_REQUIRED");
        }
    }

    // ── payment.events.refunded ────────────────────────────────────────────────

    @KafkaListener(topics = "payment.events.refunded", groupId = "payment-worker-refund")
    public void onPaymentRefunded(@Payload Map<String, Object> event) {
        String paymentId = (String) event.get("paymentId");

        log.info("Processing refund event: paymentId={}", paymentId);
        ledgerService.processRefundDebit(paymentId, event);
        notificationService.sendRefundConfirmation((String) event.get("customerId"), paymentId, event);
    }
}
