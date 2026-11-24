package tz.com.microfinace.privacy.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tz.com.microfinace.privacy.entities.ConsentChannel;
import tz.com.microfinace.privacy.entities.ConsentStatus;
import tz.com.microfinace.privacy.entities.LegalBasis;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Consent ledger requests and views (BP-48, FR-CUS-05). */
public final class ConsentDtos {
    private ConsentDtos() {
    }

    public enum Decision { GRANT, REFUSE, WITHDRAW }

    /** @param language the text shown (en/sw); default the customer's language */
    public record ConsentRequest(@NotBlank String purpose, @NotNull Decision decision, @NotNull ConsentChannel channel,
                                 @Size(max = 200) String evidenceRef, @Pattern(regexp = "en|sw") String language) {
    }

    public record PurposeRequest(@NotBlank @Pattern(regexp = "[A-Z][A-Z0-9_]{1,39}") String code, @NotBlank @Size(max = 150) String name,
                                 @Size(max = 500) String description, @NotNull LegalBasis legalBasis, Integer defaultExpiryDays) {
    }

    public record TextRequest(@NotBlank @Pattern(regexp = "en|sw") String language, @NotBlank @Size(max = 2000) String text, boolean material,
                              LocalDate effectiveFrom) {
    }

    public record PurposeView(UUID id, String code, String name, String description, LegalBasis legalBasis, Integer defaultExpiryDays, boolean active,
                              List<TextView> texts) {
    }

    public record TextView(UUID id, String language, int version, String text, LocalDate effectiveFrom, boolean material) {
    }

    /** Current state per purpose; {@code allowed} is what services see in the ledger. */
    public record ConsentState(String purpose, String name, LegalBasis legalBasis, ConsentStatus status, boolean allowed, boolean renewalDue,
                               Integer textVersion, LocalDateTime decidedAt, LocalDateTime expiresAt, ConsentChannel channel) {
    }

    public record ConsentHistory(UUID id, String purpose, ConsentStatus status, Integer textVersion, String language, ConsentChannel channel,
                                 String evidenceRef, UUID recordedBy, LocalDateTime recordedAt, LocalDateTime expiresAt) {
    }
}
