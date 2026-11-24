package tz.com.microfinace.common;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.function.Predicate;

/** Human-friendly document numbers like ORD-261003-K7Q2MX (no 0/O/1/I, so they read back cleanly). */
public final class DocumentNumbers {
    private static final String CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private DocumentNumbers() {
    }

    public static String next(String prefix, Predicate<String> exists) {
        String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyMMdd"));
        for (int attempt = 0; attempt < 5; attempt++) {
            StringBuilder code = new StringBuilder(prefix).append('-').append(date).append('-');
            for (int i = 0; i < 6; i++) code.append(CHARS.charAt(RANDOM.nextInt(CHARS.length())));
            if (!exists.test(code.toString())) return code.toString();
        }
        throw new AfriException("Could not generate a " + prefix + " number, please try again", ResponseEnum.FAILED);
    }
}
