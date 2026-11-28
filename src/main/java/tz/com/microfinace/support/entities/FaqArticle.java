package tz.com.microfinace.support.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** A question and answer of the institution's help (BP-42 "AI FAQ assistant": answers first, a person when it cannot). */
@Entity
@Table(name = "support_faq_articles", indexes = @Index(name = "ix_faq_tenant", columnList = "tenant_id, language, active"))
@Getter
@Setter
@NoArgsConstructor
public class FaqArticle extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 5)
    private String language;
    @Column(nullable = false, length = 300)
    private String question;
    @Column(nullable = false, length = 3000)
    private String answer;
    /** Extra words people use for it, comma-separated (e.g. "salio, balance, kiasi"). */
    @Column(length = 500)
    private String keywords;
    @Column(nullable = false)
    private boolean active = true;
    @Column(name = "times_shown", nullable = false)
    private long timesShown;
    @Column(name = "times_helpful", nullable = false)
    private long timesHelpful;
}
