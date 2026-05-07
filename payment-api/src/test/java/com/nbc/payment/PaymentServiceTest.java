package com.nbc.payment;

import com.nbc.payment.model.Payment;
import com.nbc.payment.repository.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for PaymentService.
 * These tests run identically on BitBucket CI agents and GitHub Actions runners —
 * the test code has zero dependency on the CI platform underneath.
 *
 * Run: mvn test -pl . -Dtest=PaymentServiceTest
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("PaymentService Unit Tests")
class PaymentServiceTest {

    @Mock private PaymentRepository      paymentRepository;
    @Mock private FraudDetectionService  fraudService;
    @Mock private CardValidationService  cardService;

    @InjectMocks
    private PaymentService paymentService;

    private static final String CUSTOMER_ID    = "cust_NBC_001";
    private static final String CARD_TOKEN     = "tok_visa_4242";
    private static final String IDEMPOTENCY_KEY = UUID.randomUUID().toString();

    private CardValidationService.CardDetails validCard;
    private FraudDetectionService.FraudResult noFraud;

    @BeforeEach
    void setUp() {
        validCard = new CardValidationService.CardDetails("**** **** **** 4242", "VISA", false);
        noFraud   = new FraudDetectionService.FraudResult(false, null);

        when(cardService.validate(CARD_TOKEN)).thenReturn(validCard);
        when(fraudService.assess(eq(CUSTOMER_ID), any(), any())).thenReturn(noFraud);
        when(paymentRepository.findByIdempotencyKey(IDEMPOTENCY_KEY)).thenReturn(Optional.empty());
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    // ── Successful payment ─────────────────────────────────────────────────────

    @Test
    @DisplayName("processPayment — valid card — returns SUCCEEDED status")
    void testProcessPayment_validCard_success() {
        BigDecimal amount = new BigDecimal("99.99");

        Payment result = paymentService.processPayment(
            CUSTOMER_ID, amount, "USD", CARD_TOKEN, IDEMPOTENCY_KEY
        );

        assertThat(result.getStatus()).isEqualTo(Payment.PaymentStatus.SUCCEEDED);
        assertThat(result.getAmount()).isEqualByComparingTo(amount);
        assertThat(result.getMaskedCardNumber()).isEqualTo("**** **** **** 4242");
        assertThat(result.getCardType()).isEqualTo("VISA");
        verify(paymentRepository, times(2)).save(any(Payment.class)); // PROCESSING + SUCCEEDED
    }

    @Test
    @DisplayName("processPayment — idempotency key already used — returns existing payment")
    void testProcessPayment_duplicateTransaction_returnsIdempotentResult() {
        Payment existing = new Payment(CUSTOMER_ID, new BigDecimal("50.00"), "USD");
        existing.setStatus(Payment.PaymentStatus.SUCCEEDED);
        when(paymentRepository.findByIdempotencyKey(IDEMPOTENCY_KEY)).thenReturn(Optional.of(existing));

        Payment result = paymentService.processPayment(
            CUSTOMER_ID, new BigDecimal("50.00"), "USD", CARD_TOKEN, IDEMPOTENCY_KEY
        );

        assertThat(result).isSameAs(existing);
        verify(paymentRepository, never()).save(any());
    }

    // ── Validation failures ────────────────────────────────────────────────────

    @Test
    @DisplayName("processPayment — amount exceeds limit — throws PaymentException")
    void testProcessPayment_amountExceedsLimit_throwsPaymentException() {
        BigDecimal overLimit = new BigDecimal("50001.00");

        assertThatThrownBy(() ->
            paymentService.processPayment(CUSTOMER_ID, overLimit, "USD", CARD_TOKEN, IDEMPOTENCY_KEY)
        ).isInstanceOf(PaymentService.PaymentException.class)
         .hasMessageContaining("exceeds single-transaction limit");

        verify(paymentRepository, never()).save(any());
    }

    @Test
    @DisplayName("processPayment — fraud blocked — payment saved as FAILED")
    void testProcessPayment_fraudDetected_savesFailedPayment() {
        FraudDetectionService.FraudResult blocked = new FraudDetectionService.FraudResult(true, "VELOCITY_EXCEEDED");
        when(fraudService.assess(eq(CUSTOMER_ID), any(), any())).thenReturn(blocked);

        Payment result = paymentService.processPayment(
            CUSTOMER_ID, new BigDecimal("200.00"), "USD", CARD_TOKEN, IDEMPOTENCY_KEY
        );

        assertThat(result.getStatus()).isEqualTo(Payment.PaymentStatus.FAILED);
        assertThat(result.getFailureReason()).contains("FRAUD_BLOCKED");
    }

    // ── Refunds ────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("processRefund — valid payment — status becomes REFUNDED")
    void testProcessRefund_validTransaction_success() {
        Payment payment = new Payment(CUSTOMER_ID, new BigDecimal("100.00"), "USD");
        payment.setStatus(Payment.PaymentStatus.SUCCEEDED);
        when(paymentRepository.findById(payment.getId())).thenReturn(Optional.of(payment));

        Payment result = paymentService.processRefund(payment.getId(), new BigDecimal("100.00"));

        assertThat(result.getStatus()).isEqualTo(Payment.PaymentStatus.REFUNDED);
    }

    @Test
    @DisplayName("processRefund — partial refund — status becomes PARTIALLY_REFUNDED")
    void testProcessRefund_partialRefund_appliesCorrectAmount() {
        Payment payment = new Payment(CUSTOMER_ID, new BigDecimal("100.00"), "USD");
        payment.setStatus(Payment.PaymentStatus.SUCCEEDED);
        when(paymentRepository.findById(payment.getId())).thenReturn(Optional.of(payment));

        Payment result = paymentService.processRefund(payment.getId(), new BigDecimal("40.00"));

        assertThat(result.getStatus()).isEqualTo(Payment.PaymentStatus.PARTIALLY_REFUNDED);
    }

    @Test
    @DisplayName("processRefund — already refunded — throws PaymentException")
    void testProcessRefund_alreadyRefunded_throwsAlreadyRefundedException() {
        Payment payment = new Payment(CUSTOMER_ID, new BigDecimal("50.00"), "USD");
        payment.setStatus(Payment.PaymentStatus.REFUNDED);
        when(paymentRepository.findById(payment.getId())).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> paymentService.processRefund(payment.getId(), new BigDecimal("50.00")))
            .isInstanceOf(PaymentService.PaymentException.class)
            .hasMessageContaining("already fully refunded");
    }

    @Test
    @DisplayName("processRefund — refund exceeds original — throws PaymentException")
    void testProcessRefund_refundExceedsOriginal_throwsValidationException() {
        Payment payment = new Payment(CUSTOMER_ID, new BigDecimal("50.00"), "USD");
        payment.setStatus(Payment.PaymentStatus.SUCCEEDED);
        when(paymentRepository.findById(payment.getId())).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> paymentService.processRefund(payment.getId(), new BigDecimal("75.00")))
            .isInstanceOf(PaymentService.PaymentException.class)
            .hasMessageContaining("exceeds original");
    }
}
