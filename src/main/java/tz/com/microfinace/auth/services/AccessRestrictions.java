package tz.com.microfinace.auth.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;

import java.math.BigInteger;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Where and when a person may sign in (BP-04 4b "checks time-based and IP restrictions where configured"): a list of
 * IP addresses or CIDR ranges, and a daily window such as "07:00-19:00" (a window like "22:00-06:00" spans midnight).
 */
public final class AccessRestrictions {
    private AccessRestrictions() {
    }

    /** Refuses the sign-in when the user has restrictions that the request does not meet. */
    public static void check(String allowedIps, String loginHours, String ip, ZoneId zone) {
        if (allowedIps != null && !allowedIps.isBlank() && !ipAllowed(allowedIps, ip)) {
            throw new AfriException("Sign-in is not allowed from this network for this account", ResponseEnum.AUTH_ERROR);
        }
        if (loginHours != null && !loginHours.isBlank() && !withinHours(loginHours, ZonedDateTime.now(zone).toLocalTime())) {
            throw new AfriException("Sign-in is allowed only between " + loginHours + " for this account", ResponseEnum.AUTH_ERROR);
        }
    }

    /** Validates the settings an administrator enters. */
    public static void validate(String allowedIps, String loginHours) {
        if (allowedIps != null && !allowedIps.isBlank()) {
            for (String entry : allowedIps.split(",")) {
                try {
                    parse(entry.trim());
                } catch (RuntimeException e) {
                    throw new AfriException("Not an IP address or CIDR range: " + entry.trim(), ResponseEnum.VALIDATION_ERROR);
                }
            }
        }
        if (loginHours != null && !loginHours.isBlank()) {
            try {
                window(loginHours);
            } catch (RuntimeException e) {
                throw new AfriException("Give the hours as HH:mm-HH:mm, e.g. 07:00-19:00", ResponseEnum.VALIDATION_ERROR);
            }
        }
    }

    static boolean ipAllowed(String allowedIps, String ip) {
        if (ip == null || ip.isBlank()) return false;
        BigInteger address;
        int bits;
        try {
            byte[] raw = InetAddress.getByName(ip.trim()).getAddress();
            address = new BigInteger(1, raw);
            bits = raw.length * 8;
        } catch (UnknownHostException e) {
            return false;
        }
        for (String entry : allowedIps.split(",")) {
            Range r = parse(entry.trim());
            if (r.bits() != bits) continue;
            BigInteger mask = BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE).shiftRight(r.prefix()).not()
                    .and(BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE));
            if (address.and(mask).equals(r.network().and(mask))) return true;
        }
        return false;
    }

    static boolean withinHours(String loginHours, LocalTime now) {
        LocalTime[] w = window(loginHours);
        return w[0].isBefore(w[1]) ? !now.isBefore(w[0]) && now.isBefore(w[1]) : !now.isBefore(w[0]) || now.isBefore(w[1]);
    }

    private record Range(BigInteger network, int prefix, int bits) {
    }

    private static Range parse(String entry) {
        String[] parts = entry.split("/");
        try {
            byte[] raw = InetAddress.getByName(parts[0]).getAddress();
            int bits = raw.length * 8;
            int prefix = parts.length > 1 ? Integer.parseInt(parts[1]) : bits;
            if (prefix < 0 || prefix > bits) throw new IllegalArgumentException("prefix");
            return new Range(new BigInteger(1, raw), prefix, bits);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static LocalTime[] window(String loginHours) {
        String[] p = loginHours.trim().split("-");
        if (p.length != 2) throw new IllegalArgumentException("window");
        return new LocalTime[]{LocalTime.parse(p[0].trim()), LocalTime.parse(p[1].trim())};
    }
}
