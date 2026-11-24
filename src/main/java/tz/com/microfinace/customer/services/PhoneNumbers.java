package tz.com.microfinace.customer.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;

import java.util.Map;

/** Normalises phone numbers to international format (+255712000001) so the same number always matches. */
public final class PhoneNumbers {
    private static final Map<String, String> CALLING_CODES = Map.of(
            "TZ", "255", "KE", "254", "UG", "256", "RW", "250", "BI", "257", "MZ", "258", "ZM", "260", "MW", "265", "CD", "243");

    private PhoneNumbers() {
    }

    /** Local numbers starting with 0 get the institution's country code. */
    public static String normalize(String raw, String countryCode) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String digits = raw.replaceAll("[^0-9]", "");
        if (raw.trim().startsWith("00")) {
            digits = digits.substring(2);
        } else if (!raw.trim().startsWith("+") && digits.startsWith("0")) {
            String code = countryCode == null ? null : CALLING_CODES.get(countryCode);
            if (code == null) {
                throw new AfriException("Use the international format for phone numbers, e.g. +255712000001", ResponseEnum.VALIDATION_ERROR);
            }
            digits = code + digits.substring(1);
        }
        if (digits.length() < 10 || digits.length() > 15) {
            throw new AfriException("Invalid phone number " + raw, ResponseEnum.VALIDATION_ERROR);
        }
        return "+" + digits;
    }
}
