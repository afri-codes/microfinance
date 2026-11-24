package tz.com.microfinace.integration.services;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.keySecrets.services.IntegrationSecrets;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;

/**
 * Bureau adapter over HTTP. Off until {@code integration.bureau.url} is set; the institution's API key and member
 * code come from its integration secrets (provider {@code credit-bureau}: apiKey, memberCode). It posts
 * {@code {memberCode, purpose, subject{idType,idNumber,fullName,dateOfBirth,phone}}} to {@code <url>/enquiries} and
 * reads {@code {reference, accounts:[{lender,memberCode,type,status,currency,outstanding,monthlyInstalment,daysPastDue}]}};
 * a provider with another format gets its own adapter behind {@link CreditBureau}.
 */
@Component
@RequiredArgsConstructor
public class HttpCreditBureau implements CreditBureau {
    static final String SECRETS = "credit-bureau";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final IntegrationSecrets secrets;
    private final ProviderRouter router;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Value("${integration.bureau.url:}")
    private String url;
    @Value("${integration.bureau.name:CREDIT_BUREAU}")
    private String name;

    @Override
    public String provider() {
        return name;
    }

    @Override
    public boolean configured() {
        return url != null && !url.isBlank();
    }

    @Override
    public String memberCode(UUID tenantId) {
        try {
            return secrets.read(tenantId, SECRETS, "bureau member code").get("memberCode");
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Override
    public Report enquire(UUID tenantId, Subject s) {
        Map<String, String> creds = secrets.read(tenantId, SECRETS, "credit bureau enquiry");
        Map<String, Object> subject = new LinkedHashMap<>();
        subject.put("idType", s.idType());
        subject.put("idNumber", s.idNumber());
        subject.put("fullName", s.fullName());
        subject.put("dateOfBirth", s.dateOfBirth() == null ? null : s.dateOfBirth().toString());
        subject.put("phone", s.phone());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("memberCode", creds.get("memberCode"));
        body.put("purpose", "CREDIT_APPLICATION");
        body.put("subject", subject);
        // an enquiry may be repeated: through the route, a failing bureau is replaced by the secondary one (BP-75, BP-76)
        HttpResponse<String> r = router.call("credit-bureau", tenantId, url, true, base -> {
            HttpResponse<String> res;
            try {
                res = http.send(HttpRequest.newBuilder(URI.create(base.replaceAll("/+$", "") + "/enquiries")).timeout(Duration.ofSeconds(20))
                        .header("Content-Type", "application/json").header("X-Api-Key", Objects.toString(creds.get("apiKey"), ""))
                        .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(), HttpResponse.BodyHandlers.ofString());
            } catch (Exception e) {
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                throw new IllegalStateException("the bureau did not answer: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()), e);
            }
            if (res.statusCode() >= 500) throw new IllegalStateException("the bureau answered HTTP " + res.statusCode());
            return res;
        });
        if (r.statusCode() / 100 != 2) throw new IllegalStateException("the bureau answered HTTP " + r.statusCode());
        JsonNode root = JSON.readTree(r.body());
        List<Account> accounts = new ArrayList<>();
        for (JsonNode a : root.path("accounts")) {
            accounts.add(new Account(a.path("lender").asString(""), a.path("memberCode").asString(""), a.path("type").asString(""),
                    a.path("status").asString("OPEN").toUpperCase(Locale.ROOT), a.path("currency").asString(""),
                    a.path("outstanding").isMissingNode() ? BigDecimal.ZERO : a.path("outstanding").decimalValue(),
                    a.path("monthlyInstalment").isMissingNode() ? BigDecimal.ZERO : a.path("monthlyInstalment").decimalValue(),
                    a.path("daysPastDue").asInt(0)));
        }
        return new Report(name, root.path("reference").asString(null), accounts);
    }

    /** Posts {@code {memberCode, period, records:[...]}} to {@code <url>/submissions}; reads {@code {reference, accepted, rejected:[{accountNo, reason}]}}. */
    @Override
    public Submission submit(UUID tenantId, String period, List<CreditRecord> records) {
        Map<String, String> creds = secrets.read(tenantId, SECRETS, "credit bureau data submission");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (CreditRecord c : records) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("idType", c.subject().idType());
            m.put("idNumber", c.subject().idNumber());
            m.put("fullName", c.subject().fullName());
            m.put("dateOfBirth", c.subject().dateOfBirth() == null ? null : c.subject().dateOfBirth().toString());
            m.put("phone", c.subject().phone());
            m.put("customerNo", c.customerNo());
            m.put("accountNo", c.accountNo());
            m.put("type", c.type());
            m.put("status", c.status());
            m.put("currency", c.currency());
            m.put("openedOn", c.openedOn() == null ? null : c.openedOn().toString());
            m.put("maturityDate", c.maturityDate() == null ? null : c.maturityDate().toString());
            m.put("closedOn", c.closedOn() == null ? null : c.closedOn().toString());
            m.put("principal", c.principal());
            m.put("outstanding", c.outstanding());
            m.put("overdue", c.overdue());
            m.put("monthlyInstalment", c.monthlyInstalment());
            m.put("daysPastDue", c.daysPastDue());
            rows.add(m);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("memberCode", creds.get("memberCode"));
        body.put("period", period);
        body.put("records", rows);
        // a submission is not repeated on the secondary bureau automatically: only if it never arrived
        HttpResponse<String> r = router.call("credit-bureau", tenantId, url, false, base -> {
            try {
                return http.send(HttpRequest.newBuilder(URI.create(base.replaceAll("/+$", "") + "/submissions")).timeout(Duration.ofSeconds(60))
                        .header("Content-Type", "application/json").header("X-Api-Key", Objects.toString(creds.get("apiKey"), ""))
                        .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(), HttpResponse.BodyHandlers.ofString());
            } catch (Exception e) {
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                throw new IllegalStateException("the bureau did not answer: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()), e);
            }
        });
        if (r.statusCode() / 100 != 2) throw new IllegalStateException("the bureau answered HTTP " + r.statusCode());
        JsonNode root = JSON.readTree(r.body());
        List<Rejected> rejected = new ArrayList<>();
        for (JsonNode x : root.path("rejected")) rejected.add(new Rejected(x.path("accountNo").asString(""), x.path("reason").asString("")));
        return new Submission(root.path("reference").asString(null), root.path("accepted").asInt(records.size() - rejected.size()), rejected);
    }
}
