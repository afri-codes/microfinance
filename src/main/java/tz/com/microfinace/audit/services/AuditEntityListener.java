package tz.com.microfinace.audit.services;

import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManagerFactory;
import lombok.RequiredArgsConstructor;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.*;
import org.hibernate.persister.entity.EntityPersister;
import org.springframework.stereotype.Component;
import tz.com.microfinace.audit.entities.NotAudited;

import java.util.UUID;

/**
 * Writes one audit record for every insert, update and delete of a microfinance entity (FR: audit records for every
 * create and update), with the changed properties' old and new values. Updates that change nothing but bookkeeping
 * columns are not recorded. Entities marked {@link NotAudited} are left out.
 */
@Component
@RequiredArgsConstructor
public class AuditEntityListener implements PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {
    private static final String ROOT = "tz.com.microfinace.";

    private final EntityManagerFactory entityManagerFactory;
    private final AuditWriter auditWriter;

    @PostConstruct
    void register() {
        EventListenerRegistry registry = entityManagerFactory.unwrap(SessionFactoryImplementor.class).getServiceRegistry()
                .getService(EventListenerRegistry.class);
        registry.appendListeners(EventType.POST_INSERT, this);
        registry.appendListeners(EventType.POST_UPDATE, this);
        registry.appendListeners(EventType.POST_DELETE, this);
    }

    @Override
    public void onPostInsert(PostInsertEvent event) {
        if (!audited(event.getEntity())) return;
        String[] names = event.getPersister().getPropertyNames();
        auditWriter.write(new AuditWriter.Entry(tenant(event.getEntity(), names, event.getState()), "CREATE", type(event.getEntity()),
                String.valueOf(event.getId()), null, AuditValues.json(names, event.getState(), null)));
    }

    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        if (!audited(event.getEntity())) return;
        String[] names = event.getPersister().getPropertyNames();
        int[] changed = AuditValues.changed(names, event.getOldState(), event.getState(), event.getDirtyProperties());
        if (changed != null && changed.length == 0) return;
        auditWriter.write(new AuditWriter.Entry(tenant(event.getEntity(), names, event.getState()), "UPDATE", type(event.getEntity()),
                String.valueOf(event.getId()), AuditValues.json(names, event.getOldState(), changed), AuditValues.json(names, event.getState(), changed)));
    }

    @Override
    public void onPostDelete(PostDeleteEvent event) {
        if (!audited(event.getEntity())) return;
        String[] names = event.getPersister().getPropertyNames();
        auditWriter.write(new AuditWriter.Entry(tenant(event.getEntity(), names, event.getDeletedState()), "DELETE", type(event.getEntity()),
                String.valueOf(event.getId()), AuditValues.json(names, event.getDeletedState(), null), null));
    }

    @Override
    public boolean requiresPostCommitHandling(EntityPersister persister) {
        return false;
    }

    static boolean audited(Object entity) {
        Class<?> c = entity.getClass();
        return c.getName().startsWith(ROOT) && !c.getName().startsWith(ROOT + "audit.") && !c.isAnnotationPresent(NotAudited.class);
    }

    static String type(Object entity) {
        return entity.getClass().getSimpleName();
    }

    /** The record's own tenant, the tenant of the record it belongs to (a customer's address), or for a tenant its own id. */
    static UUID tenant(Object entity, String[] names, Object[] state) {
        UUID own = AuditValues.tenantOf(entity);
        if (own != null || state == null) return own;
        for (int i = 0; i < names.length; i++) {
            if (state[i] instanceof UUID u && names[i].equals("tenantId")) return u;
            if (state[i] != null && !(state[i] instanceof UUID)) {
                UUID linked = AuditValues.tenantOf(state[i]);
                if (linked != null) return linked;
            }
        }
        return null; // the writer falls back to the caller's tenant
    }
}
