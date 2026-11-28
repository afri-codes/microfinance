package tz.com.microfinace.support.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.support.entities.FaqArticle;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FaqAssistantTest {

    private static FaqArticle article(String q, String a, String keywords) {
        FaqArticle f = new FaqArticle();
        f.setId(UUID.randomUUID());
        f.setQuestion(q);
        f.setAnswer(a);
        f.setKeywords(keywords);
        return f;
    }

    @Test
    void theClosestArticleComesFirstAndUnrelatedQuestionsAskForAPerson() {
        List<FaqArticle> kb = List.of(
                article("Nitaangaliaje salio langu?", "Piga *150*88# au fungua app, chagua Salio.", "balance, kiasi"),
                article("Ninawezaje kulipa mkopo kwa simu?", "Lipa kwa M-Pesa namba ya biashara 888888, kumbukumbu ni namba ya mkopo.", "rejesho, lipa, mpesa"));
        List<FaqAssistant.Match> m = FaqAssistant.rank(kb, "Nataka kulipa mkopo kwa M-Pesa");
        assertThat(m.get(0).question()).startsWith("Ninawezaje kulipa");
        assertThat(m.get(0).confidence()).isGreaterThanOrEqualTo(FaqAssistant.CONFIDENT);
        assertThat(FaqAssistant.rank(kb, "Hali ya hewa kesho")).isEmpty();
    }

    @Test
    void accentsCaseAndStopWordsDoNotMatter() {
        assertThat(FaqAssistant.words("How do I check MY Balánce?")).containsExactly("check", "balance");
    }
}
