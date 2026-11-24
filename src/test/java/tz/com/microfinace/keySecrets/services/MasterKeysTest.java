package tz.com.microfinace.keySecrets.services;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MasterKeysTest {

    @Test
    void reWrappingMovesEnvironmentKeysIntoVaultAndOldVaultVersionsForward() {
        VaultClient vault = mock(VaultClient.class);
        when(vault.enabled()).thenReturn(true);
        when(vault.masterKeyId()).thenReturn("vault:transit/mf-master");
        when(vault.latestVersion()).thenReturn(2);
        when(vault.encrypt(any(), eq("t1"))).thenReturn("vault:v2:NEW");
        when(vault.rewrap("vault:v1:OLD", "t1")).thenReturn("vault:v2:REWRAPPED");
        MasterKeys m = new MasterKeys(vault);
        String env = Base64.getEncoder().encodeToString(Aead.newKey());
        ReflectionTestUtils.setField(m, "configured", "dev-1:" + env);
        m.load();

        // wrapped by the environment key before Vault: unwrapped locally once, wrapped by Vault
        MasterKeys envOnly = new MasterKeys(new VaultClient());
        ReflectionTestUtils.setField(envOnly, "configured", "dev-1:" + env);
        envOnly.load();
        String envWrapped = envOnly.wrap(Aead.newKey(), "t1");
        assertThat(m.currentId()).isEqualTo("vault:transit/mf-master");
        assertThat(m.rewrap("dev-1", envWrapped, "t1")).isEqualTo("vault:v2:NEW");

        // already in Vault: re-wrapped inside Vault only when an older key version made it
        assertThat(m.rewrap("vault:transit/mf-master", "vault:v1:OLD", "t1")).isEqualTo("vault:v2:REWRAPPED");
        assertThat(m.rewrap("vault:transit/mf-master", "vault:v2:CURRENT", "t1")).isNull();
        verify(vault, never()).rewrap(eq("vault:v2:CURRENT"), any());
        assertThat(MasterKeys.version("vault:v12:abc")).isEqualTo(12);
    }
}
