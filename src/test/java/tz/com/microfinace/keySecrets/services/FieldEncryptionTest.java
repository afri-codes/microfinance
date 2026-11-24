package tz.com.microfinace.keySecrets.services;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import tz.com.microfinace.customer.entities.Customer;
import tz.com.microfinace.keySecrets.entities.DataKey;
import tz.com.microfinace.keySecrets.entities.KeyPurpose;
import tz.com.microfinace.keySecrets.entities.KeyStatus;
import tz.com.microfinace.keySecrets.repositories.DataKeyRepository;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FieldEncryptionTest {
    private final UUID ziwa = UUID.randomUUID(), mwanga = UUID.randomUUID();
    private final Map<UUID, DataKey> stored = new LinkedHashMap<>();
    private final DataKeyRepository repository = mock(DataKeyRepository.class);
    private MasterKeys masterKeys;
    private DataKeys dataKeys;
    private FieldCrypto crypto;

    @BeforeEach
    void setUp() {
        masterKeys = master("m1:" + Base64.getEncoder().encodeToString(Aead.newKey()));
        dataKeys = new DataKeys(repository, masterKeys, mock(PlatformTransactionManager.class));
        crypto = new FieldCrypto(dataKeys);
        FieldCrypto.install(crypto);
        when(repository.saveAndFlush(any())).thenAnswer(inv -> save(inv.getArgument(0)));
        when(repository.save(any())).thenAnswer(inv -> save(inv.getArgument(0)));
        when(repository.saveAll(any())).thenAnswer(inv -> {
            inv.<Iterable<DataKey>>getArgument(0).forEach(this::save);
            return List.of();
        });
        when(repository.findById(any())).thenAnswer(inv -> Optional.ofNullable(stored.get(inv.<UUID>getArgument(0))));
        when(repository.findFirstByScopeKeyAndPurposeAndStatus(any(), any(), any())).thenAnswer(inv -> stored.values().stream()
                .filter(k -> k.getScopeKey().equals(inv.getArgument(0)) && k.getPurpose() == inv.getArgument(1) && k.getStatus() == inv.getArgument(2)).findFirst());
        when(repository.findByScopeKeyOrderByPurposeAscKeyVersionDesc(any())).thenAnswer(inv -> stored.values().stream()
                .filter(k -> k.getScopeKey().equals(inv.getArgument(0))).toList());
    }

    @AfterEach
    void tearDown() {
        FieldCrypto.install(null);
    }

    @Test
    void aeadDetectsAnyChangeAndAWrongContext() {
        byte[] key = Aead.newKey();
        byte[] sealed = Aead.encrypt(key, "19880412-12345".getBytes(StandardCharsets.UTF_8), "t1|customer.idNumber");
        assertThat(new String(Aead.decrypt(key, sealed, "t1|customer.idNumber"), StandardCharsets.UTF_8)).isEqualTo("19880412-12345");
        sealed[20] ^= 1;
        assertThatThrownBy(() -> Aead.decrypt(key, sealed, "t1|customer.idNumber")).hasMessageContaining("altered");
        byte[] other = Aead.encrypt(key, "x".getBytes(StandardCharsets.UTF_8), "t1|customer.phone");
        assertThatThrownBy(() -> Aead.decrypt(key, other, "t1|customer.idNumber")).hasMessageContaining("altered");
    }

    @Test
    void namesAreEncryptedAndFoundByTheStartOfAnyWord() {
        Customer c = new Customer();
        c.setTenantId(ziwa);
        c.setFirstName("Ashura");
        c.setLastName("Mwakyusa");
        c.setDisplayName("Ashura Mwakyusa");
        assertThat(c.getDisplayName()).isEqualTo("Ashura Mwakyusa");
        assertThat(c.getFirstName()).isEqualTo("Ashura");
        assertThat((String) ReflectionTestUtils.getField(c, "displayNameEnc")).startsWith("e1:").doesNotContain("Ashura");
        assertThat(ReflectionTestUtils.getField(c, "legacyDisplayName")).isNull();
        assertThat(ReflectionTestUtils.getField(c, "legacyFirstName")).isNull();
        // "ash mwak" finds her: each query word is the start of a word of the name; the stored tokens are blind indexes
        List<String> query = Customer.nameQueryIndexes(ziwa, "ash MWAK");
        assertThat(c.getNameTokens()).containsAll(query).noneMatch(t -> t.contains("ash"));
        assertThat(c.getNameTokens()).doesNotContainAnyElementsOf(Customer.nameQueryIndexes(ziwa, "shura"));
        assertThat(c.getNameTokens()).doesNotContainAnyElementsOf(Customer.nameQueryIndexes(mwanga, "ash")).as("other institutions' indexes differ");
        assertThat(Customer.nameSearchTokens("Zawadi Ñdege-Béatrice", true)).containsExactly("zawadi", "ndege", "beatrice");

        c.pseudonymise(java.time.LocalDateTime.now());
        assertThat(c.getFirstName()).isNull();
        assertThat(c.getDisplayName()).startsWith("Erased customer");
        assertThat(c.getNameTokens()).doesNotContainAnyElementsOf(query);
    }

    @Test
    void theStreetAndGpsOfAnAddressAreEncrypted() {
        Customer c = new Customer();
        c.setTenantId(ziwa);
        tz.com.microfinace.customer.entities.CustomerAddress a = new tz.com.microfinace.customer.entities.CustomerAddress(c,
                tz.com.microfinace.customer.entities.AddressType.values()[0], "Plot 12, Ilemela road", "Mwanza", "Ilemela", "Mwanza", "TZ",
                new java.math.BigDecimal("-2.5164000"), new java.math.BigDecimal("32.9175000"), true);
        assertThat(a.getLine()).isEqualTo("Plot 12, Ilemela road");
        assertThat(a.getLatitude()).isEqualByComparingTo("-2.5164");
        assertThat(a.getLongitude()).isEqualByComparingTo("32.9175");
        assertThat(a.getCity()).isEqualTo("Mwanza");
        assertThat((String) ReflectionTestUtils.getField(a, "lineEnc")).startsWith("e1:").doesNotContain("Ilemela road");
        assertThat(ReflectionTestUtils.getField(a, "legacyLatitude")).isNull();
        assertThat(a.hasPlaintextPersonalData()).isFalse();
        a.setLongitude(new java.math.BigDecimal("33.0"));
        assertThat(a.getLatitude()).isEqualByComparingTo("-2.5164");
        assertThat(a.getLongitude()).isEqualByComparingTo("33.0");
    }

    @Test
    void customerDataIsStoredEncryptedReadPlainAndMatchedByBlindIndex() {
        Customer a = customer(ziwa, "1988041212345", "+255754111222", "Asha@Example.com", LocalDate.of(1988, 4, 12));
        assertThat(a.getIdNumber()).isEqualTo("1988041212345");
        assertThat(a.getPhone()).isEqualTo("+255754111222");
        assertThat(a.getDateOfBirth()).isEqualTo(LocalDate.of(1988, 4, 12));
        String storedId = (String) ReflectionTestUtils.getField(a, "idNumberEnc");
        assertThat(storedId).startsWith("e1:").doesNotContain("1988041212345");
        assertThat(ReflectionTestUtils.getField(a, "legacyIdNumber")).isNull();
        assertThat(a.hasPlaintextPersonalData()).isFalse();

        Customer b = customer(ziwa, "1988041212345", "+255700000000", "asha@example.com", null);
        assertThat(b.getIdNumberIndex()).isEqualTo(a.getIdNumberIndex()).isEqualTo(Customer.blindIndex(ziwa, "idNumber", "1988041212345"));
        assertThat(b.getEmailIndex()).as("email matched case-insensitively").isEqualTo(a.getEmailIndex());
        assertThat(ReflectionTestUtils.getField(b, "idNumberEnc")).as("random nonce").isNotEqualTo(storedId);
        Customer other = customer(mwanga, "1988041212345", null, null, null);
        assertThat(other.getIdNumberIndex()).as("indexes differ between institutions").isNotEqualTo(a.getIdNumberIndex());

        // a ciphertext copied into another institution's record does not decrypt there
        ReflectionTestUtils.setField(other, "idNumberEnc", storedId);
        assertThatThrownBy(other::getIdNumber).hasMessageContaining("another tenant");
    }

    @Test
    void legacyPlaintextIsReadThenEncryptedAndRotationKeepsOldValuesReadable() {
        Customer legacy = new Customer();
        legacy.setTenantId(ziwa);
        ReflectionTestUtils.setField(legacy, "legacyPhone", "+255754999888");
        ReflectionTestUtils.setField(legacy, "legacyDateOfBirth", LocalDate.of(1990, 1, 2));
        assertThat(legacy.getPhone()).isEqualTo("+255754999888");
        assertThat(legacy.hasPlaintextPersonalData()).isTrue();
        legacy.encryptPersonalData();
        assertThat(legacy.hasPlaintextPersonalData()).isFalse();
        assertThat(legacy.getPhone()).isEqualTo("+255754999888");
        assertThat(legacy.getDateOfBirth()).isEqualTo(LocalDate.of(1990, 1, 2));
        String v1 = (String) ReflectionTestUtils.getField(legacy, "phoneEnc");

        DataKey rotated = dataKeys.rotate(ziwa.toString());
        assertThat(rotated.getKeyVersion()).isEqualTo(2);
        assertThat(legacy.getPhone()).as("v1 still decrypts").isEqualTo("+255754999888");
        legacy.encryptPersonalData();
        assertThat((String) ReflectionTestUtils.getField(legacy, "phoneEnc")).isNotEqualTo(v1).contains(rotated.getId().toString());
        assertThat(legacy.getPhoneIndex()).as("blind index key is not rotated").isEqualTo(Customer.blindIndex(ziwa, "phone", "+255754999888"));
    }

    @Test
    void destroyedKeysMakeTheDataUnreadableAndRewrapKeepsItReadable() {
        Customer c = customer(ziwa, "X1", "+255754000001", null, null);
        // a new master key first: the data key is re-wrapped and still opens
        String m2 = Base64.getEncoder().encodeToString(Aead.newKey());
        String old = (String) ReflectionTestUtils.getField(masterKeys, "configured");
        MasterKeys both = master("m2:" + m2 + "," + old);
        for (DataKey k : stored.values()) {
            byte[] material = both.unwrap(k.getMasterKeyId(), k.getWrappedSecret(), k.getScopeKey());
            k.setWrappedSecret(both.wrap(material, k.getScopeKey()));
            k.setMasterKeyId(both.currentId());
        }
        DataKeys fresh = new DataKeys(repository, master("m2:" + m2), mock(PlatformTransactionManager.class));
        FieldCrypto.install(new FieldCrypto(fresh));
        assertThat(c.getPhone()).isEqualTo("+255754000001");

        stored.values().forEach(k -> {
            k.setStatus(KeyStatus.DESTROYED);
            k.setWrappedSecret(null);
        });
        FieldCrypto.install(new FieldCrypto(new DataKeys(repository, master("m2:" + m2), mock(PlatformTransactionManager.class))));
        assertThatThrownBy(c::getPhone).hasMessageContaining("destroyed");
    }

    @Test
    void childRecordsUseTheirInstitutionsKeyAndTheGuarantorDtoStaysPlain() {
        Customer owner = customer(ziwa, "A1", "+255754000002", null, null);
        var contact = new tz.com.microfinace.customer.entities.CustomerContact(owner, tz.com.microfinace.customer.entities.ContactType.NEXT_OF_KIN,
                "Said Ali", "+255754000999", "Brother");
        assertThat(contact.getPhone()).isEqualTo("+255754000999");
        assertThat((String) ReflectionTestUtils.getField(contact, "phoneEnc")).startsWith("e1:").doesNotContain("754000999");
        assertThat(contact.hasPlaintextPersonalData()).isFalse();

        var g = new tz.com.microfinace.loans.entities.Guarantor(null, "Said Ali", "+255754000999", "19800101-11111", "Brother", null, true);
        g.seal(ziwa);
        ReflectionTestUtils.setField(g, "phone", null);   // as loaded from the database: only the stored columns
        ReflectionTestUtils.setField(g, "idNumber", null);
        assertThat(g.getPhone()).isEqualTo("+255754000999");
        assertThat(g.getIdNumber()).isEqualTo("19800101-11111");
        assertThat(g.hasPlaintextPersonalData()).isFalse();
    }

    private Customer customer(UUID tenant, String id, String phone, String email, LocalDate dob) {
        Customer c = new Customer();
        c.setTenantId(tenant);
        c.setIdNumber(id);
        c.setPhone(phone);
        c.setEmail(email);
        c.setDateOfBirth(dob);
        return c;
    }

    private DataKey save(DataKey k) {
        if (k.getId() == null) k.setId(UUID.randomUUID());
        stored.put(k.getId(), k);
        return k;
    }

    private static MasterKeys master(String configured) {
        MasterKeys m = new MasterKeys(new VaultClient());
        ReflectionTestUtils.setField(m, "configured", configured);
        m.load();
        return m;
    }
}
