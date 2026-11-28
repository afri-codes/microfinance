package tz.com.microfinace.support.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.support.entities.FaqArticle;
import tz.com.microfinace.support.repositories.FaqArticleRepository;

import java.text.Normalizer;
import java.util.*;

/**
 * Self-service help (BP-42 "service requests: AI FAQ assistant, escalation to a human"). A customer's question is
 * matched against the institution's own answers in their language (words of the question, answer and keywords,
 * weighted); the best answers come back with a confidence, and below the threshold the customer is offered a person:
 * escalating opens a service request with the question. Answers come only from the institution's articles, so the
 * assistant never invents terms or advice, and nothing about the customer's accounts is used.
 */
@Service
@RequiredArgsConstructor
public class FaqAssistant {
    static final double CONFIDENT = 0.35;
    static final Set<String> STOP = Set.of("the", "a", "an", "is", "are", "to", "of", "my", "i", "how", "what", "do", "can", "for", "in", "on", "and", "it",
            "ni", "na", "ya", "wa", "kwa", "je", "nini", "vipi", "gani", "la", "za", "cha");

    private final FaqArticleRepository repository;

    public record Match(UUID articleId, String question, String answer, double confidence) {
    }

    public record Answer(List<Match> matches, boolean offerPerson) {
    }

    public record ArticleRequest(String language, String question, String answer, String keywords, Boolean active) {
    }

    @Transactional
    public Answer ask(UUID tenantId, String question, String language) {
        if (question == null || question.isBlank()) throw new AfriException("Ask a question", ResponseEnum.VALIDATION_ERROR);
        List<Match> matches = rank(repository.findByTenantIdAndLanguageAndActiveTrue(tenantId, language == null ? "sw" : language), question);
        matches.stream().limit(1).forEach(m -> repository.findById(m.articleId()).ifPresent(a -> {
            a.setTimesShown(a.getTimesShown() + 1);
            repository.save(a);
        }));
        return new Answer(matches, matches.isEmpty() || matches.get(0).confidence() < CONFIDENT);
    }

    static List<Match> rank(List<FaqArticle> articles, String question) {
        Set<String> asked = words(question);
        if (asked.isEmpty()) return List.of();
        List<Match> out = new ArrayList<>();
        for (FaqArticle a : articles) {
            Set<String> q = words(a.getQuestion()), k = words(a.getKeywords()), body = words(a.getAnswer());
            double score = 0;
            for (String w : asked) score += q.contains(w) || k.contains(w) ? 1.0 : body.contains(w) ? 0.3 : 0;
            double confidence = score / asked.size();
            if (confidence > 0) out.add(new Match(a.getId(), a.getQuestion(), a.getAnswer(), Math.round(confidence * 100) / 100.0));
        }
        out.sort(Comparator.comparingDouble(Match::confidence).reversed());
        return out.stream().limit(3).toList();
    }

    static Set<String> words(String text) {
        if (text == null) return Set.of();
        String n = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        Set<String> out = new LinkedHashSet<>();
        for (String w : n.split("[^a-z0-9]+")) if (w.length() > 1 && !STOP.contains(w)) out.add(w);
        return out;
    }

    @Transactional
    public void helpful(UUID tenantId, UUID articleId) {
        repository.findById(articleId).filter(a -> a.getTenantId().equals(tenantId)).ifPresent(a -> {
            a.setTimesHelpful(a.getTimesHelpful() + 1);
            repository.save(a);
        });
    }

    // ---------------------------------------------------------------- staff maintain the answers

    @Transactional
    public FaqArticle save(UUID id, ArticleRequest r, AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Answers belong to an institution", ResponseEnum.VALIDATION_ERROR);
        if (r == null || blank(r.question()) || blank(r.answer()) || blank(r.language())) throw new AfriException("Give the language, question and answer", ResponseEnum.VALIDATION_ERROR);
        FaqArticle a = id == null ? new FaqArticle() : repository.findById(id).filter(x -> x.getTenantId().equals(ctx.tenantId()))
                .orElseThrow(() -> new AfriException("Article not found", ResponseEnum.NOT_FOUND));
        a.setTenantId(ctx.tenantId());
        a.setLanguage(r.language().trim().toLowerCase(Locale.ROOT));
        a.setQuestion(r.question().trim());
        a.setAnswer(r.answer().trim());
        a.setKeywords(blank(r.keywords()) ? null : r.keywords().trim());
        if (r.active() != null) a.setActive(r.active());
        if (id == null) a.setCreatedBy(ctx.userId());
        return repository.save(a);
    }

    @Transactional(readOnly = true)
    public List<FaqArticle> all(AuthContext ctx) {
        return repository.findByTenantIdOrderByLanguageAscQuestionAsc(ctx.tenantId());
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
