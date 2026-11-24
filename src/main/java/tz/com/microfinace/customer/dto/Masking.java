package tz.com.microfinace.customer.dto;

/** Display masks (MF-DEV-06 section 4.2): +255 7** *** 001 and ****5678. */
public final class Masking {
    private Masking() {
    }

    public static String phone(String phone) {
        if (phone == null || phone.length() < 7) return phone == null ? null : "***";
        return phone.substring(0, Math.min(5, phone.length() - 3)) + "** *** " + phone.substring(phone.length() - 3);
    }

    public static String idNumber(String id) {
        if (id == null) return null;
        return id.length() <= 4 ? "****" : "****" + id.substring(id.length() - 4);
    }
}
