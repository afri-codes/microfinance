package tz.com.microfinace.notification.entities;

/** A template is used only when ACTIVE; a different user activates a DRAFT (BP-44: approval before activation). */
public enum TemplateStatus {
    DRAFT, ACTIVE, INACTIVE
}
