package tz.com.microfinace.privacy.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.privacy.entities.ConsentText;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConsentTextRepository extends JpaRepository<ConsentText, UUID> {
    List<ConsentText> findByPurposeIdOrderByLanguageAscVersionNoDesc(UUID purposeId);

    Optional<ConsentText> findFirstByPurposeIdAndLanguageAndEffectiveFromLessThanEqualOrderByVersionNoDesc(UUID purposeId, String language, LocalDate on);

    Optional<ConsentText> findFirstByPurposeIdAndLanguageOrderByVersionNoDesc(UUID purposeId, String language);

    /** A material change after the version the customer agreed to: the consent must be asked again. */
    boolean existsByPurposeIdAndLanguageAndMaterialTrueAndVersionNoGreaterThanAndEffectiveFromLessThanEqual(UUID purposeId, String language,
                                                                                                         int versionNo, LocalDate on);
}
