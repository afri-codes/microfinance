package tz.com.microfinace.localisation.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.documentGeneration.entities.DeliveryChannel;
import tz.com.microfinace.keySecrets.services.IntegrationSecrets;
import tz.com.microfinace.localisation.entities.CustomerAccessibility;
import tz.com.microfinace.localisation.repositories.CustomerAccessibilityRepository;
import tz.com.microfinace.localisation.repositories.HolidayRepository;
import tz.com.microfinace.localisation.repositories.TranslationOverrideRepository;
import tz.com.microfinace.socialPerformance.entities.PpiTable;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class LocalisationTest {
    @Test
    void countryPacksComputeEasterAndHolidays() {
        assertThat(CountryPacks.easterSunday(2024)).isEqualTo(LocalDate.of(2024, 3, 31));
        assertThat(CountryPacks.easterSunday(2025)).isEqualTo(LocalDate.of(2025, 4, 20));
        assertThat(CountryPacks.easterSunday(2026)).isEqualTo(LocalDate.of(2026, 4, 5));
        var tz = CountryPacks.holidaysOf(CountryPacks.of("TZ").orElseThrow(), 2026);
        assertThat(tz).containsEntry(LocalDate.of(2026, 4, 3), "Good Friday").containsEntry(LocalDate.of(2026, 7, 7), "Saba Saba").hasSize(13);
        assertThat(CountryPacks.of("KE").orElseThrow().currency()).isEqualTo("KES");
    }

    @Test
    void bundlesFallBackToEnglishAndNeedsDecideHowKeyFactsAreDelivered() {
        CustomerAccessibilityRepository repo = mock(CustomerAccessibilityRepository.class);
        Localisation l = new Localisation(mock(HolidayRepository.class), mock(TranslationOverrideRepository.class), repo, mock(TenantService.class), mock(IntegrationSecrets.class));
        assertThat(Localisation.base("sw").keySet()).isEqualTo(Localisation.base("en").keySet());
        assertThat(l.bundle("fr", null).messages().get("nav.loans")).isEqualTo("Loans");
        assertThat(l.bundle("ar", null).direction()).isEqualTo("rtl");
        assertThat(l.bundle("sw", null).messages().get("nav.loans")).isEqualTo("Mikopo");

        UUID t = UUID.randomUUID(), c = UUID.randomUUID();
        CustomerAccessibility a = new CustomerAccessibility();
        a.setNeeds("LITERACY");
        when(repo.findByTenantIdAndCustomerId(t, c)).thenReturn(Optional.of(a));
        assertThat(l.acceptableDeliveries(t, c)).containsExactlyInAnyOrder(DeliveryChannel.READ_ALOUD, DeliveryChannel.AUDIO_RECORDING);
        a.setNeeds("HEARING");
        assertThat(l.acceptableDeliveries(t, c)).contains(DeliveryChannel.PRINTED).doesNotContain(DeliveryChannel.READ_ALOUD);
        a.setNeeds("HEARING,VISUAL");
        assertThat(l.acceptableDeliveries(t, c)).as("both: any channel, with the support person").isEmpty();
        assertThat(l.acceptableDeliveries(t, UUID.randomUUID())).isEmpty();
    }

    @Test
    void ppiLikelihoodComesFromTheInstitutionsTable() {
        PpiTable table = new PpiTable();
        table.setBands("[{\"from\":0,\"to\":29,\"likelihood\":78.5},{\"from\":30,\"to\":59,\"likelihood\":31.2},{\"from\":60,\"to\":100,\"likelihood\":4.0}]");
        assertThat(tz.com.microfinace.socialPerformance.services.SocialPerformanceAccess.likelihood(table, 42)).isEqualByComparingTo(new BigDecimal("31.2"));
        assertThat(tz.com.microfinace.socialPerformance.services.SocialPerformanceAccess.likelihood(table, 100)).isEqualByComparingTo("4.0");
    }
}
