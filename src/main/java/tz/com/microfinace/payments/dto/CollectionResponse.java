package tz.com.microfinace.payments.dto;

import tz.com.microfinace.payments.entities.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class CollectionResponse {
    private UUID id;
    private String reference;
    private CollectionPurpose purpose;
    private TargetType targetType;
    private UUID targetId;
    private String targetRef;
    private UUID customerId;
    private String provider;
    private String method;
    private BigDecimal amount;
    private String currency;
    private String phone;
    private CollectionStatus status;
    private String remoteStatus;
    private Integer attempt;
    private String paymentReference;
    /** BILLPAY: tell the customer to pay this number. */
    private String controlNumber;
    /** CHECKOUT: send the customer to this page. */
    private String paymentUrl;
    private String transactionId;
    private String channel;
    private BigDecimal paidAmount;
    private LocalDateTime paidAt;
    private String message;
    private UUID postingId;
    private UUID createdBy;
    private LocalDateTime createdAt;
    private UUID resolvedBy;

    public static CollectionResponse from(PaymentCollection c) {
        return new CollectionResponse(c.getId(), c.getReference(), c.getPurpose(), c.getTargetType(), c.getTargetId(), c.getTargetRef(), c.getCustomerId(),
                c.getProvider(), c.getMethod(), c.getAmount(), c.getCurrency(), c.getPhone(), c.getStatus(), c.getRemoteStatus(), c.getAttempt(),
                c.getPaymentReference(), c.getControlNumber(), c.getPaymentUrl(), c.getTransactionId(), c.getChannel(), c.getPaidAmount(), c.getPaidAt(),
                c.getMessage(), c.getPostingId(), c.getCreatedBy(), c.getCreatedAt(), c.getResolvedBy());
    }
}
