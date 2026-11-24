package tz.com.microfinace.channelGateway.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.SecureTokens;
import tz.com.microfinace.channelGateway.entities.UssdServiceCode;
import tz.com.microfinace.channelGateway.entities.UssdSession;
import tz.com.microfinace.channelGateway.repositories.UssdServiceCodeRepository;
import tz.com.microfinace.channelGateway.repositories.UssdSessionRepository;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.documentGeneration.services.OfferSms;
import tz.com.microfinace.loans.entities.TopUpOffer;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.savings.dto.TransactionResponse;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.selfService.entities.CustomerCredential;
import tz.com.microfinace.selfService.repositories.CustomerCredentialRepository;
import tz.com.microfinace.selfService.services.CustomerAuthService;
import tz.com.microfinace.selfService.services.MeService;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * USSD (BP-72, API spec section 5). The aggregator posts the session, the caller's number, the short code and the
 * accumulated input ("1*2*45000"); the answer is "CON menu" to continue or "END text" to finish, at most 182
 * characters a screen, in the customer's chosen language. The menu: language, PIN, then balances, a mini statement,
 * a loan repayment by mobile money prompt (once per session), and accepting a pre-approved top-up with the PIN.
 * The short code names the institution; the aggregator authenticates with its key.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UssdService {
    static final int MAX_SCREEN = 182, SESSION_MINUTES = 3;

    private final UssdServiceCodeRepository codeRepository;
    private final UssdSessionRepository sessionRepository;
    private final CustomerCredentialRepository credentialRepository;
    private final CustomerAuthService auth;
    private final MeService me;
    private final CustomerService customerService;
    private final LoanPortfolio loanPortfolio;
    private final SavingsDirectory savingsDirectory;
    private final TenantService tenantService;
    private final OfferSms sms;

    public record Request(String sessionId, String msisdn, String serviceCode, String text) {
    }

    /** Maps a short code to an institution, with the aggregator's key (platform staff). */
    @Transactional
    public UssdServiceCode map(String serviceCode, String institution, String key) {
        UUID tenantId = tenantService.activeIdByCode(institution).orElseThrow(() -> new AfriException("Unknown institution", ResponseEnum.VALIDATION_ERROR));
        if (serviceCode == null || !serviceCode.matches("\\*[0-9*]+#")) throw new AfriException("A short code looks like *150*12#", ResponseEnum.VALIDATION_ERROR);
        if (key == null || key.length() < 24) throw new AfriException("The aggregator key is at least 24 characters", ResponseEnum.VALIDATION_ERROR);
        UssdServiceCode c = codeRepository.findByServiceCode(serviceCode).orElseGet(UssdServiceCode::new);
        c.setServiceCode(serviceCode);
        c.setTenantId(tenantId);
        c.setKeyHash(SecureTokens.hash(key));
        c.setActive(true);
        return codeRepository.save(c);
    }

    @Transactional(noRollbackFor = AfriException.class)
    public String handle(Request r, String key) {
        UssdServiceCode code = r == null || r.serviceCode() == null ? null : codeRepository.findByServiceCode(r.serviceCode().trim()).filter(UssdServiceCode::isActive).orElse(null);
        if (code == null || key == null || !SecureTokens.hash(key).equals(code.getKeyHash())) throw new AfriException("Unknown short code or key", ResponseEnum.AUTH_ERROR);
        UUID tenantId = code.getTenantId();
        UssdSession s = sessionRepository.findByTenantIdAndSessionId(tenantId, r.sessionId()).orElseGet(() -> {
            UssdSession n = new UssdSession();
            n.setTenantId(tenantId);
            n.setSessionId(r.sessionId());
            n.setStartedAt(LocalDateTime.now());
            n.setMsisdnMasked(mask(r.msisdn()));
            return n;
        });
        s.setSteps(s.getSteps() + 1);
        s.setLastInputAt(LocalDateTime.now());
        if (s.getStartedAt().plusMinutes(SESSION_MINUTES).isBefore(LocalDateTime.now())) return finish(s, "TIMEOUT", "END Session timed out. Please dial again.");
        Optional<UUID> customer = customerService.activeIdByPhone(tenantId, r.msisdn());
        String institution = tenantService.getTenant(tenantId).getLegalName();
        if (customer.isEmpty()) return finish(s, "UNKNOWN_NUMBER", "END This number is not registered with " + institution + ". Please visit a branch.");
        s.setCustomerId(customer.get());
        List<String> in = r.text() == null || r.text().isBlank() ? List.of() : Arrays.asList(r.text().split("\\*", -1));
        if (in.isEmpty()) return cont(s, "Karibu " + institution + "\n1 Kiswahili\n2 English");
        boolean sw = !"2".equals(in.get(0));
        CustomerCredential cred = credentialRepository.findByTenantIdAndCustomerId(tenantId, customer.get()).orElse(null);
        if (cred == null || cred.getPinHash() == null) {
            return finish(s, "NO_PIN", sw ? "END Weka PIN kwanza kwenye app au tawini." : "END Set your PIN in the app or at the branch first.");
        }
        if (in.size() == 1) return cont(s, sw ? "Weka PIN yako:" : "Enter your PIN:");
        try {
            auth.checkPin(cred, in.get(1));
        } catch (AfriException e) {
            return finish(s, "PIN_REFUSED", "END " + (sw ? (cred.getStatus() == CustomerCredential.Status.LOCKED ? "PIN imefungwa. Ibadilishe kwenye app kwa namba ya simu na kitambulisho."
                    : "PIN si sahihi.") : e.getMessage()));
        }
        AuthContext ctx = new AuthContext(cred.getUserId(), tenantId, null, "CUSTOMER");
        if (in.size() == 2) {
            return cont(s, sw ? "1 Salio\n2 Taarifa fupi\n3 Lipa mkopo\n4 Ofa ya mkopo\n0 Toka" : "1 Balances\n2 Mini statement\n3 Repay loan\n4 Loan offer\n0 Exit");
        }
        String choice = in.get(2);
        try {
            return switch (choice) {
                case "1" -> finish(s, "BALANCES", "END " + balances(ctx, sw));
                case "2" -> statement(s, ctx, in, sw);
                case "3" -> repay(s, ctx, in, sw, r.sessionId());
                case "4" -> offer(s, ctx, cred, in, sw);
                default -> finish(s, "EXIT", sw ? "END Asante." : "END Thank you.");
            };
        } catch (AfriException e) {
            return finish(s, "REFUSED", "END " + e.getMessage());
        }
    }

    private String balances(AuthContext ctx, boolean sw) {
        MeService.Accounts a = me.accounts(ctx);
        StringBuilder b = new StringBuilder();
        for (SavingsDirectory.AccountSummary x : a.savings()) b.append(sw ? "Akiba " : "Savings ").append(last4(x.accountNo())).append(": ").append(money(x.currency(), x.balance())).append('\n');
        for (LoanPortfolio.LoanSummary l : a.loans()) {
            b.append(sw ? "Mkopo " : "Loan ").append(l.loanNo()).append(": ").append(money(l.currency(), l.outstanding()));
            if (l.nextDueDate() != null) b.append(sw ? ", rejesho " : ", next ").append(money(l.currency(), l.nextDueAmount())).append(' ').append(l.nextDueDate());
            b.append('\n');
        }
        return b.length() == 0 ? (sw ? "Huna akaunti hai." : "You have no open accounts.") : b.toString().trim();
    }

    private String statement(UssdSession s, AuthContext ctx, List<String> in, boolean sw) {
        List<SavingsDirectory.AccountSummary> accounts = me.accounts(ctx).savings();
        if (accounts.isEmpty()) return finish(s, "NO_ACCOUNT", sw ? "END Huna akaunti ya akiba." : "END You have no savings account.");
        if (in.size() == 3) return cont(s, numbered(accounts.stream().map(x -> (sw ? "Akiba " : "Savings ") + last4(x.accountNo())).toList(), sw));
        SavingsDirectory.AccountSummary acct = pick(accounts, in.get(3));
        List<TransactionResponse> t = me.statement(acct.accountId(), LocalDate.now().minusMonths(3), LocalDate.now(), ctx).getTransactions();
        StringBuilder b = new StringBuilder();
        for (TransactionResponse x : t.subList(Math.max(0, t.size() - 4), t.size())) {
            b.append(x.getBusinessDate().getDayOfMonth()).append('/').append(x.getBusinessDate().getMonthValue()).append(' ')
                    .append(x.getDirection().name().charAt(0) == 'C' ? "+" : "-").append(String.format("%,.0f", x.getAmount())).append('\n');
        }
        b.append(sw ? "Salio " : "Bal ").append(money(acct.currency(), acct.balance()));
        return finish(s, "MINI_STATEMENT", "END " + b);
    }

    private String repay(UssdSession s, AuthContext ctx, List<String> in, boolean sw, String sessionId) {
        List<LoanPortfolio.LoanSummary> loans = me.accounts(ctx).loans();
        if (loans.isEmpty()) return finish(s, "NO_LOAN", sw ? "END Huna mkopo hai." : "END You have no active loan.");
        if (in.size() == 3) return cont(s, numbered(loans.stream().map(l -> l.loanNo() + " " + money(l.currency(), l.outstanding())).toList(), sw));
        LoanPortfolio.LoanSummary loan = pick(loans, in.get(3));
        if (in.size() == 4) {
            return cont(s, (sw ? "Weka kiasi" : "Enter amount") + (loan.nextDueAmount() == null ? "" : (sw ? " (rejesho " : " (due ") + String.format("%,.0f", loan.nextDueAmount()) + ")") + ":");
        }
        BigDecimal amount;
        try {
            amount = new BigDecimal(in.get(4).trim());
        } catch (NumberFormatException e) {
            return finish(s, "BAD_AMOUNT", sw ? "END Kiasi si sahihi." : "END The amount is not valid.");
        }
        if (in.size() == 5) {
            return cont(s, (sw ? "Lipa " : "Pay ") + money(loan.currency(), amount) + (sw ? " kwa " : " to ") + loan.loanNo() + "?\n1 " + (sw ? "Ndiyo" : "Confirm") + "\n2 " + (sw ? "Hapana" : "Cancel"));
        }
        if (!"1".equals(in.get(5))) return finish(s, "CANCELLED", sw ? "END Umesitisha." : "END Cancelled.");
        me.pay(new MeService.PayRequest(loan.loanId(), null, amount, null), "USSD:" + sessionId, "USSD", ctx);
        return finish(s, "PAYMENT_STARTED", sw ? "END Utapokea ombi la kulipa kwenye simu yako. Weka PIN ya pesa kuthibitisha." : "END You will get a payment prompt on your phone. Enter your mobile money PIN to confirm.");
    }

    /** A pre-approved top-up (BP-72): the offer, its terms by SMS, and the request with the PIN; key facts come before signing. */
    private String offer(UssdSession s, AuthContext ctx, CustomerCredential cred, List<String> in, boolean sw) {
        List<TopUpOffer> offers = me.offers(ctx);
        if (offers.isEmpty()) return finish(s, "NO_OFFER", sw ? "END Huna ofa kwa sasa." : "END You have no offer now.");
        TopUpOffer o = offers.get(0);
        if (in.size() == 3) {
            return cont(s, (sw ? "Ofa: ongeza mkopo " : "Offer: top up ") + o.getLoanNo() + (sw ? " hadi " : " to ") + money(o.getCurrency(), o.getMaxAmount())
                    + (sw ? " kabla ya " : " by ") + o.getExpiresOn() + "\n1 " + (sw ? "Omba" : "Request") + "\n2 " + (sw ? "Nitumie SMS" : "Send me an SMS"));
        }
        if ("2".equals(in.get(3))) {
            CustomerContactView c = customerService.getContact(cred.getTenantId(), cred.getCustomerId());
            if (sms.configured()) sms.send(c.phone(), (sw ? "Ofa: unaweza kuongeza mkopo " : "Offer: you may top up loan ") + o.getLoanNo() + (sw ? " hadi " : " to ")
                    + money(o.getCurrency(), o.getMaxAmount()) + (sw ? ". Taarifa muhimu (riba, ada, marejesho) utapewa kabla ya kusaini; una siku za kubadili mawazo baada ya kupokea."
                    : ". You get the key facts (rate, fees, instalments) before you sign, and a cooling-off period after payout."));
            return finish(s, "OFFER_SMS", sw ? "END Tumekutumia SMS." : "END We have sent you an SMS.");
        }
        if (in.size() == 4) return cont(s, (sw ? "Kiasi (hadi " : "Amount (up to ") + String.format("%,.0f", o.getMaxAmount()) + "):");
        BigDecimal amount;
        try {
            amount = new BigDecimal(in.get(4).trim());
        } catch (NumberFormatException e) {
            return finish(s, "BAD_AMOUNT", sw ? "END Kiasi si sahihi." : "END The amount is not valid.");
        }
        if (amount.compareTo(o.getMaxAmount()) > 0) return finish(s, "ABOVE_OFFER", (sw ? "END Kiasi kinazidi ofa ya " : "END Above the offer of ") + String.format("%,.0f", o.getMaxAmount()));
        if (in.size() == 5) return cont(s, sw ? "Weka PIN kuthibitisha ombi:" : "Enter your PIN to confirm the request:");
        auth.checkPin(cred, in.get(5));
        var a = me.requestLoan(new MeService.LoanRequest(o.getLoanId(), null, amount, 12, "Top-up requested by USSD", null, null), "USSD", ctx);
        return finish(s, "LOAN_REQUESTED", (sw ? "END Ombi " : "END Request ") + a.getApplicationNo() + (sw ? " limepokelewa. Afisa wako atakupigia. Utapata taarifa muhimu kabla ya kusaini."
                : " received. Your officer will call you. You get the key facts before you sign."));
    }

    // ---------------------------------------------------------------- screens

    private String cont(UssdSession s, String body) {
        sessionRepository.save(s);
        return fit("CON " + body);
    }

    private String finish(UssdSession s, String outcome, String body) {
        s.setOutcome(outcome);
        sessionRepository.save(s);
        log.info("USSD {} {} {}", s.getSessionId(), s.getMsisdnMasked(), outcome);
        return fit(body);
    }

    /** At most 182 characters a screen (API spec section 5). */
    static String fit(String screen) {
        return screen.length() <= MAX_SCREEN ? screen : screen.substring(0, MAX_SCREEN - 1) + "…";
    }

    private static String numbered(List<String> items, boolean sw) {
        StringBuilder b = new StringBuilder(sw ? "Chagua:\n" : "Choose:\n");
        for (int i = 0; i < Math.min(items.size(), 4); i++) b.append(i + 1).append(' ').append(items.get(i)).append('\n');
        return b.toString().trim();
    }

    private static <T> T pick(List<T> items, String choice) {
        try {
            int i = Integer.parseInt(choice.trim()) - 1;
            if (i >= 0 && i < items.size()) return items.get(i);
        } catch (NumberFormatException e) {
            // fall through
        }
        throw new AfriException("Invalid choice", ResponseEnum.VALIDATION_ERROR);
    }

    private static String money(String ccy, BigDecimal v) {
        return ccy + " " + String.format("%,.0f", v);
    }

    private static String last4(String accountNo) {
        return accountNo == null || accountNo.length() < 4 ? String.valueOf(accountNo) : "..." + accountNo.substring(accountNo.length() - 4);
    }

    private static String mask(String msisdn) {
        String d = msisdn == null ? "" : msisdn.replaceAll("\\D", "");
        return d.length() < 4 ? "****" : "*".repeat(d.length() - 3) + d.substring(d.length() - 3);
    }
}
