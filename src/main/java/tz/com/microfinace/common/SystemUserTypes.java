package tz.com.microfinace.common;

import afriUtils.enums.UserType;

import java.util.EnumSet;
import java.util.Set;

/**
 * User types used on the platform (afriUtils 1.0.2): SUPER_ADMIN for platform operator staff, ADMIN for an
 * institution's staff, CUSTOMER for borrowers and savers. CLIENT is accepted as a customer but never assigned to new
 * accounts. Other library types are unsupported.
 */
public final class SystemUserTypes {
    public static final UserType SUPER_ADMIN = UserType.SUPER_ADMIN;
    public static final UserType ADMIN = UserType.ADMIN;
    public static final UserType CUSTOMER = UserType.CUSTOMER;
    /** Customers created before the CUSTOMER type existed. */
    public static final UserType LEGACY_CUSTOMER = UserType.CLIENT;

    public static final Set<UserType> STAFF = EnumSet.of(SUPER_ADMIN, ADMIN);
    /** Types that can be given to a new or updated account. */
    public static final Set<UserType> ASSIGNABLE = EnumSet.of(SUPER_ADMIN, ADMIN, CUSTOMER);
    /** Types that may sign in and be listed. */
    public static final Set<UserType> RECOGNISED = EnumSet.of(SUPER_ADMIN, ADMIN, CUSTOMER, LEGACY_CUSTOMER);

    private SystemUserTypes() {
    }

    public static boolean isSupported(UserType type) {
        return type != null && RECOGNISED.contains(type);
    }

    public static boolean isAssignable(UserType type) {
        return type != null && ASSIGNABLE.contains(type);
    }

    public static boolean isStaff(String typeName) {
        return STAFF.stream().anyMatch(t -> t.name().equals(typeName));
    }

    public static boolean isCustomer(String typeName) {
        return CUSTOMER.name().equals(typeName) || LEGACY_CUSTOMER.name().equals(typeName);
    }
}
