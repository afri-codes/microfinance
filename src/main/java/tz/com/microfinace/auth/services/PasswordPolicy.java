package tz.com.microfinace.auth.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;

/** Staff passwords (MF-DEV-06 section 3.1): at least 12 characters with upper and lower case, a digit and a symbol. */
public final class PasswordPolicy {
    public static final int MIN_LENGTH = 12;
    public static final String RULE = "Use at least " + MIN_LENGTH + " characters with upper and lower case letters, a digit and a symbol";

    private PasswordPolicy() {
    }

    public static boolean isStrong(String password) {
        return password != null && password.length() >= MIN_LENGTH && password.length() <= 128
                && password.chars().anyMatch(Character::isUpperCase)
                && password.chars().anyMatch(Character::isLowerCase)
                && password.chars().anyMatch(Character::isDigit)
                && password.chars().anyMatch(c -> !Character.isLetterOrDigit(c));
    }

    public static void require(String password) {
        if (!isStrong(password)) {
            throw new AfriException("Password does not meet strength requirements. " + RULE, ResponseEnum.VALIDATION_ERROR);
        }
    }
}
