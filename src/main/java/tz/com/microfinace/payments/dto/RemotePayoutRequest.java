package tz.com.microfinace.payments.dto;

import java.math.BigDecimal;

/** payment-service POST /api/v2/payouts/{provider}: idempotent on system + reference. */
public record RemotePayoutRequest(String system, String reference, BigDecimal amount, String currency, String phoneNumber, String recipientName,
                                  String description) {
}
