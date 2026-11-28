package tz.com.microfinace.channelGateway.services;

import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.channelGateway.entities.IvrCall;
import tz.com.microfinace.channelGateway.entities.UssdServiceCode;
import tz.com.microfinace.channelGateway.repositories.IvrCallRepository;
import tz.com.microfinace.channelGateway.repositories.UssdServiceCodeRepository;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.keySecrets.services.FieldCrypto;
import tz.com.microfinace.selfService.repositories.CustomerCredentialRepository;
import tz.com.microfinace.selfService.services.MeService;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Voice self-service (BP-72 IVR: balances, due dates and complaints by phone in local languages, with call-recording
 * consent). The voice gateway calls with the caller's number and the digits just pressed; the call's digits are kept
 * in USSD form and answered by the same menus as USSD (language, PIN, balances, mini statement, repayment, offer), so
 * rules and limits are the same on both channels. Pressing 9 at the start asks for a call back from the service desk.
 * Answers are XML for the gateway: a prompt that collects digits, or a final message that ends the call.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IvrService {
    static final String FIELD = "ivr.pin";

    private final UssdService ussd;
    private final IvrCallRepository callRepository;
    private final UssdServiceCodeRepository codeRepository;
    private final CustomerService customerService;
    private final CustomerCredentialRepository credentialRepository;
    private final MeService me;

    public record Request(String sessionId, String callerNumber, String ivrNumber, String digits) {
    }

    @Transactional
    public String handle(Request r, String key) {
        IvrCall call = callRepository.findBySessionId(r.sessionId()).orElseGet(() -> {
            IvrCall c = new IvrCall();
            c.setSessionId(r.sessionId());
            c.setIvrNumber(r.ivrNumber());
            c.setCallerMasked(r.callerNumber() == null || r.callerNumber().length() < 4 ? "****" : "****" + r.callerNumber().substring(r.callerNumber().length() - 3));
            c.setInputs("");
            return c;
        });
        UssdServiceCode code = codeRepository.findByServiceCode(r.ivrNumber() == null ? "" : r.ivrNumber().trim()).orElse(null);
        if (code != null) call.setTenantId(code.getTenantId());
        String digits = r.digits() == null ? "" : r.digits().replaceAll("[^0-9]", "");
        List<String> in = new ArrayList<>(call.getInputs().isEmpty() ? List.of() : Arrays.asList(call.getInputs().split("\\*", -1)));
        if (in.isEmpty() && "9".equals(digits)) return end(call, "CALLBACK", callback(r, call));
        if (!digits.isEmpty()) {
            if (in.size() == 1 && call.getPinEnc() == null && code != null) { // the PIN: kept encrypted for this call only
                call.setPinEnc(FieldCrypto.get() == null ? digits : FieldCrypto.get().encrypt(code.getTenantId(), FIELD, digits));
            } else {
                in.add(digits);
            }
        }
        call.setInputs(String.join("*", in));
        List<String> ussdInput = new ArrayList<>(in);
        if (call.getPinEnc() != null && ussdInput.size() >= 1) {
            ussdInput.add(1, FieldCrypto.get() == null ? call.getPinEnc() : FieldCrypto.get().decrypt(call.getTenantId(), FIELD, call.getPinEnc()));
        }
        String answer;
        try {
            answer = ussd.handle(new UssdService.Request("IVR-" + r.sessionId(), r.callerNumber(), r.ivrNumber(), String.join("*", ussdInput)), key);
        } catch (AfriException e) {
            return end(call, "REFUSED", "Service unavailable.");
        }
        if (in.isEmpty() && answer.startsWith("CON")) { // first prompt: the recording notice and the call-back option
            callRepository.save(call);
            return prompt("Simu hii inaweza kurekodiwa kwa ubora wa huduma. This call may be recorded for quality. "
                    + "Kwa Kiswahili bonyeza 1. For English press 2. To be called back by our staff, press 9.");
        }
        if (answer.startsWith("END")) return end(call, "DONE", answer.substring(3).trim());
        callRepository.save(call);
        return prompt(answer.startsWith("CON") ? answer.substring(3).trim() : answer);
    }

    /** A service request so a person calls the customer back (BP-43 takes it from there). */
    private String callback(Request r, IvrCall call) {
        if (call.getTenantId() == null) return "Service unavailable.";
        var customer = customerService.activeIdByPhone(call.getTenantId(), r.callerNumber());
        if (customer.isEmpty()) return "This number is not registered. Please visit a branch.";
        var cred = credentialRepository.findByTenantIdAndCustomerId(call.getTenantId(), customer.get()).orElse(null);
        if (cred == null) return "Please visit a branch to register for phone services.";
        me.askPerson("Call-back requested from the voice line (" + call.getCallerMasked() + ")", "IVR", new AuthContext(cred.getUserId(), call.getTenantId(), null, "CUSTOMER"));
        return "Tutakupigia simu hivi karibuni. We will call you back shortly. Asante.";
    }

    private String end(IvrCall call, String outcome, String text) {
        call.setOutcome(outcome);
        call.setEndedAt(LocalDateTime.now());
        call.setPinEnc(null); // the PIN does not outlive the call
        callRepository.save(call);
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response><Say>" + say(text) + "</Say><Reject/></Response>";
    }

    private static String prompt(String text) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response><GetDigits timeout=\"20\" finishOnKey=\"#\"><Say>" + say(text) + "</Say></GetDigits></Response>";
    }

    private static String say(String text) {
        return text.replace("\n", ". ").replace("&", "and").replace("<", "").replace(">", "");
    }

}
