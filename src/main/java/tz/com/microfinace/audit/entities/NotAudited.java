package tz.com.microfinace.audit.entities;

import java.lang.annotation.*;

/**
 * Leaves an entity out of the change audit: rows derived from audited ones (instalment balances, accrual lines),
 * security material (tokens, attempts) and logs that are records themselves (notifications, snapshots).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface NotAudited {
}
