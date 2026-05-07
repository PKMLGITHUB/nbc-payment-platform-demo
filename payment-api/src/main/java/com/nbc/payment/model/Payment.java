package com.nbc.payment.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Payment domain entity.
 * Represents a single payment transaction in the NBC Payment Processing system.
 */
@Entity
@Table(name = "payments", indexes = {
    @Index(name = "idx_payment_customer", columnList = "customerId"),
    @Index(name = "idx_payment_status",   columnList = "status"),
    @Index(name = "idx_payment_created",  columnList = "createdAt")
})
public class Payment {

    @Id
    @Column(name = "id", updatable = false, nullable = false)
    private String id = UUID.randomUUID().toString();

    @NotNull
    @Column(name = "customer_id", nullable = false)
    private String customerId;

    @NotNull
    @DecimalMin(value = "0.01", message = "Amount must be greater than zero")
    @DecimalMax(value = "999999.99", message = "Amount exceeds maximum transaction limit")
    @Column(name = "amount", precision = 10, scale = 2, nullable = false)
    private BigDecimal amount;

    @NotBlank
    @Size(min = 3, max = 3)
    @Column(name = "currency", length = 3, nullable = false)
    private String currency;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private PaymentStatus status = PaymentStatus.PENDING;

    @Column(name = "masked_card_number", length = 19)
    private String maskedCardNumber;   // e.g. "**** **** **** 4242"

    @Column(name = "card_type", length = 20)
    private String cardType;           // VISA, MASTERCARD, AMEX, etc.

    @Column(name = "idempotency_key", unique = true, length = 64)
    private String idempotencyKey;

    @Column(name = "stripe_payment_intent_id", length = 64)
    private String stripePaymentIntentId;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Column(name = "metadata", columnDefinition = "TEXT")
    private String metadata;           // JSON blob for extensibility

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    public void onUpdate() {
        this.updatedAt = Instant.now();
    }

    // ── Enums ──────────────────────────────────────────────────────────────────

    public enum PaymentStatus {
        PENDING,
        PROCESSING,
        SUCCEEDED,
        FAILED,
        REFUNDED,
        PARTIALLY_REFUNDED,
        CANCELLED
    }

    // ── Constructors ───────────────────────────────────────────────────────────

    protected Payment() {}

    public Payment(String customerId, BigDecimal amount, String currency) {
        this.customerId = customerId;
        this.amount     = amount;
        this.currency   = currency;
    }

    // ── Getters & Setters ──────────────────────────────────────────────────────

    public String getId()                         { return id; }
    public String getCustomerId()                 { return customerId; }
    public BigDecimal getAmount()                 { return amount; }
    public String getCurrency()                   { return currency; }
    public PaymentStatus getStatus()              { return status; }
    public void setStatus(PaymentStatus status)   { this.status = status; }
    public String getMaskedCardNumber()           { return maskedCardNumber; }
    public void setMaskedCardNumber(String v)     { this.maskedCardNumber = v; }
    public String getCardType()                   { return cardType; }
    public void setCardType(String cardType)      { this.cardType = cardType; }
    public String getIdempotencyKey()             { return idempotencyKey; }
    public void setIdempotencyKey(String key)     { this.idempotencyKey = key; }
    public String getStripePaymentIntentId()      { return stripePaymentIntentId; }
    public void setStripePaymentIntentId(String v){ this.stripePaymentIntentId = v; }
    public String getFailureReason()              { return failureReason; }
    public void setFailureReason(String reason)   { this.failureReason = reason; }
    public String getMetadata()                   { return metadata; }
    public void setMetadata(String metadata)      { this.metadata = metadata; }
    public Instant getCreatedAt()                 { return createdAt; }
    public Instant getUpdatedAt()                 { return updatedAt; }
}
