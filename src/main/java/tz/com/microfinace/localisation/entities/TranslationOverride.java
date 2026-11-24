package tz.com.microfinace.localisation.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** An institution's own wording of a UI string in a language, over the built-in bundle (BP-79 language workstream). */
@Entity
@Table(name = "loc_translations", uniqueConstraints = @UniqueConstraint(name = "uq_loc_translations", columnNames = {"tenant_id", "locale", "message_key"}))
@Getter
@Setter
@NoArgsConstructor
public class TranslationOverride extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 10)
    private String locale;
    @Column(name = "message_key", nullable = false, length = 120)
    private String key;
    @Column(nullable = false, length = 1000)
    private String text;
}
