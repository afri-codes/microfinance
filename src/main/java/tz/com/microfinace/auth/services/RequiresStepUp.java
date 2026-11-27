package tz.com.microfinace.auth.services;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The endpoint is a sensitive action (BP-04 controls: approve a disbursement, reverse a payment, export data): the
 * caller must send a fresh step-up token in the {@code X-Step-Up} header, obtained from POST /api/security/step-up.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface RequiresStepUp {
}
