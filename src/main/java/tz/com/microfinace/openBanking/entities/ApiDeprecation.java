package tz.com.microfinace.openBanking.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.util.UUID;

/** A deprecation notice for an API version (BP-60: versioning with 12-month deprecation notices). */
@Getter
@Setter
@Entity
@Table(name = "api_deprecations")
public class ApiDeprecation extends BaseEntity<UUID> {
    @Column(nullable = false, length = 100)
    private String api;
    @Column(nullable = false, length = 10)
    private String version;
    @Column(name = "announced_on", nullable = false)
    private LocalDate announcedOn;
    @Column(name = "sunset_on", nullable = false)
    private LocalDate sunsetOn;
    @Column(name = "replacement", length = 100)
    private String replacement;
    @Column(length = 500)
    private String note;
}
