package tz.com.microfinace.documentGeneration.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.documentGeneration.entities.SigningKey;
import tz.com.microfinace.documentGeneration.repositories.SigningKeyRepository;
import tz.com.microfinace.keySecrets.services.VaultClient;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DocumentSignerTest {
    private final UUID tenantId = UUID.randomUUID();
    private final List<SigningKey> keys = new ArrayList<>();

    private DocumentSigner signer() {
        SigningKeyRepository r = mock(SigningKeyRepository.class);
        when(r.save(any())).thenAnswer(i -> { SigningKey k = i.getArgument(0); if (!keys.contains(k)) keys.add(k); return k; });
        when(r.findFirstByTenantIdAndStatusOrderByCreatedAtDesc(eq(tenantId), eq(SigningKey.Status.ACTIVE)))
                .thenAnswer(i -> keys.stream().filter(k -> k.getStatus() == SigningKey.Status.ACTIVE).reduce((a, b) -> b));
        VaultClient vault = mock(VaultClient.class);
        when(vault.enabled()).thenReturn(false);
        return new DocumentSigner(r, vault);
    }

    @Test
    void theInstitutionsSealVerifiesAndAnyChangeBreaksIt() {
        DocumentSigner s = signer();
        byte[] pdf = OfferPdf.report("Upendo SACCOS Ltd", "Loan offer", List.of("Amount TZS 1,000,000", "12 instalments"), List.of());
        assertThat(DocumentSigner.verify(pdf).signed()).isFalse();

        byte[] sealed = s.seal(tenantId, "Upendo SACCOS Ltd", "TZ", pdf, "Loan offer OF-1 accepted by one-time code");
        DocumentSigner.Verification v = DocumentSigner.verify(sealed);
        assertThat(v.signed()).isTrue();
        assertThat(v.intact()).isTrue();
        assertThat(v.signer()).contains("CN=Upendo SACCOS Ltd").contains("C=TZ");
        assertThat(new String(sealed, StandardCharsets.ISO_8859_1)).contains("/ETSI.CAdES.detached");
        assertThat(keys).hasSize(1);
        assertThat(keys.get(0).getKeyRef()).isEqualTo("local");

        // the same key signs the next document
        s.seal(tenantId, "Upendo SACCOS Ltd", "TZ", pdf, "again");
        assertThat(keys).hasSize(1);

        // flip one byte of the page content (inside the signed range)
        byte[] tampered = sealed.clone();
        String text = new String(tampered, StandardCharsets.ISO_8859_1);
        int at = text.indexOf("stream") + 20;
        tampered[at] ^= 0x01;
        assertThat(DocumentSigner.verify(tampered).intact()).isFalse();
    }
}
