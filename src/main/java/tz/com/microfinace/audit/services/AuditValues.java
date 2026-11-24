package tz.com.microfinace.audit.services;

import org.hibernate.Hibernate;
import org.hibernate.proxy.HibernateProxy;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Method;
import java.time.temporal.Temporal;
import java.util.*;
import java.util.regex.Pattern;

/** Turns entity state into the JSON kept in old_value / new_value: scalars as they are, links as ids, secrets masked. */
final class AuditValues {
    static final String MASK = "*****";
    private static final Pattern SECRET = Pattern.compile("(?i).*(password|secret|token|apikey|credential|hash).*");
    /** Short words matched as whole name parts only, so "keepingDays" or "footprint" stay readable. */
    private static final Pattern SECRET_WORD = Pattern.compile("(pin|otp)([A-Z].*)?|.*(Pin|Otp)([A-Z].*)?");
    /** BaseEntity bookkeeping: it changes on every update and adds nothing to the record. */
    private static final Set<String> SKIP = Set.of("updatedAt", "updatedBy", "createdAt", "version", "lastLogin");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private AuditValues() {
    }

    static String json(String[] names, Object[] state, int[] only) {
        if (state == null) return null;
        Map<String, Object> out = new TreeMap<>();
        if (only != null) {
            for (int i : only) put(out, names[i], state[i]);
        } else {
            for (int i = 0; i < names.length; i++) put(out, names[i], state[i]);
        }
        return out.isEmpty() ? null : JSON.writeValueAsString(out);
    }

    /** Indices of the properties that really changed, without bookkeeping columns; null when Hibernate gave no old state. */
    static int[] changed(String[] names, Object[] oldState, Object[] state, int[] dirty) {
        if (oldState == null) return null;
        List<Integer> out = new ArrayList<>();
        int[] candidates = dirty != null ? dirty : java.util.stream.IntStream.range(0, names.length).toArray();
        for (int i : candidates) {
            if (SKIP.contains(names[i]) || state[i] instanceof Collection<?> || state[i] instanceof Map<?, ?>) continue;
            if (!same(oldState[i], state[i])) out.add(i);
        }
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    private static boolean same(Object a, Object b) {
        if (a instanceof java.math.BigDecimal x && b instanceof java.math.BigDecimal y) return x.compareTo(y) == 0;
        return Objects.equals(scalar(a), scalar(b));
    }

    private static void put(Map<String, Object> out, String name, Object value) {
        if (SKIP.contains(name) || value instanceof Collection<?> || value instanceof Map<?, ?>) return;
        // legacy* columns hold personal data from before field encryption: never copied into the audit trail
        boolean hidden = SECRET.matcher(name).matches() || SECRET_WORD.matcher(name).matches() || name.startsWith("legacy");
        out.put(name, value != null && hidden ? MASK : scalar(value));
    }

    static Object scalar(Object v) {
        if (v == null || v instanceof Number || v instanceof Boolean || v instanceof String) return v;
        if (v instanceof Enum<?> e) return e.name();
        if (v instanceof UUID || v instanceof Temporal || v instanceof Character) return v.toString();
        Object id = idOf(v);
        if (id != null) return id.toString(); // a linked entity: its id
        try {
            return JSON.convertValue(v, Map.class); // an embeddable
        } catch (RuntimeException e) {
            return v.toString();
        }
    }

    /** The id of a linked entity (or proxy), or null when the value is not an entity. */
    static Object idOf(Object v) {
        if (v instanceof HibernateProxy p) return p.getHibernateLazyInitializer().getIdentifier();
        if (v.getClass().isAnnotationPresent(jakarta.persistence.Entity.class)) return invoke(v, "getId");
        return null;
    }

    /** The tenant of a linked entity, when it is loaded; never initialises a lazy proxy in the middle of a flush. */
    static UUID tenantOf(Object v) {
        if (v == null || !Hibernate.isInitialized(v)) return null;
        Object target = v instanceof HibernateProxy p ? p.getHibernateLazyInitializer().getImplementation() : v;
        if (!target.getClass().isAnnotationPresent(jakarta.persistence.Entity.class)) return null;
        if (target.getClass().getSimpleName().equals("Tenant")) return (UUID) invoke(target, "getId");
        Object t = invoke(target, "getTenantId");
        return t instanceof UUID u ? u : null;
    }

    private static Object invoke(Object target, String getter) {
        try {
            Method m = target.getClass().getMethod(getter);
            return m.invoke(target);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
