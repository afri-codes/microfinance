package tz.com.microfinace.support.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.support.entities.FaqArticle;

import java.util.List;
import java.util.UUID;

public interface FaqArticleRepository extends JpaRepository<FaqArticle, UUID> {
    List<FaqArticle> findByTenantIdAndLanguageAndActiveTrue(UUID tenantId, String language);

    List<FaqArticle> findByTenantIdOrderByLanguageAscQuestionAsc(UUID tenantId);
}
