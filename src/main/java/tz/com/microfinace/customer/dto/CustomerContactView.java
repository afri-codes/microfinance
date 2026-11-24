package tz.com.microfinace.customer.dto;

import tz.com.microfinace.customer.entities.CustomerStatus;

import java.util.UUID;

/** For notifications: how to reach the customer and in which language. For system use only. */
public record CustomerContactView(UUID id, String customerNo, String displayName, String firstName, String phone, String email,
                                  String preferredLanguage, CustomerStatus status) {
}
