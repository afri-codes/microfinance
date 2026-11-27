package tz.com.microfinace.selfService.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.dto.LoginResponse;
import tz.com.microfinace.auth.services.AuthenticationService;
import tz.com.microfinace.auth.services.SecureTokens;
import tz.com.microfinace.auth.services.UserService;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.documentGeneration.services.OfferSms;
import tz.com.microfinace.selfService.entities.CustomerCredential;
import tz.com.microfinace.selfService.entities.CustomerOtp;
import tz.com.microfinace.selfService.repositories.CustomerCredentialRepository;
import tz.com.microfinace.selfService.repositories.CustomerOtpRepository;
import tz.com.microfinace.tenant.services.TenantService;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Customer sign-in for the app, portal and USSD (FR-IAM-09, BP-42 settings, security guide). Phone, then a one-time
 * code by SMS, then the PIN (set at the first sign-in). Five wrong PINs lock the credential; it is unlocked only by
 * a PIN reset with a new code and the customer's ID number. An unknown phone gets the same answer as a known one.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerAuthService {
    static final int MAX_PIN_FAILURES = 5, OTP_MINUTES = 5, MAX_OTP_ATTEMPTS = 3, OTPS_PER_HOUR = 5;

    private final CustomerCredentialRepository credentialRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.keySecrets.services.SimSwapCheck simSwap;
    private final CustomerOtpRepository otpRepository;
    private final CustomerService customerService;
    private final TenantService tenantService;
    private final UserService userService;
    private final AuthenticationService authenticationService;
    private final PasswordEncoder passwordEncoder;
    private final OfferSms sms;

    public record StartRequest(String institution, String phone, CustomerOtp.Purpose purpose) {
    }

    public record StartResponse(UUID challengeId, String sentTo, int expiresInMinutes) {
    }

    public record VerifyRequest(String institution, UUID challengeId, String code, String pin, String idNumber) {
    }

    @Transactional
    public StartResponse start(StartRequest r) {
        UUID tenantId = tenant(r == null ? null : r.institution());
        CustomerOtp.Purpose purpose = r.purpose() == null ? CustomerOtp.Purpose.SIGN_IN : r.purpose();
        Optional<UUID> customer = customerService.activeIdByPhone(tenantId, r.phone());
        CustomerOtp otp = new CustomerOtp();
        otp.setTenantId(tenantId);
        otp.setPurpose(purpose);
        otp.setExpiresAt(LocalDateTime.now().plusMinutes(OTP_MINUTES));
        otp.setPhoneMasked(mask(r.phone()));
        if (customer.isPresent()) {
            if (otpRepository.countByTenantIdAndCustomerIdAndCreatedAtAfter(tenantId, customer.get(), LocalDateTime.now().minusHours(1)) >= OTPS_PER_HOUR) {
                throw new AfriException("Too many codes requested; try again in an hour", ResponseEnum.VALIDATION_ERROR);
            }
            CustomerContactView c = customerService.getContact(tenantId, customer.get());
            String code = SecureTokens.newCode();
            otp.setCustomerId(customer.get());
            otp.setCodeHash(SecureTokens.hash(code));
            if (simSwap != null && simSwap.recentlySwapped(c.phone())) {
                throw new AfriException("For your safety no code can be sent to this number now (its SIM card changed recently). Visit a branch.",
                        ResponseEnum.VALIDATION_ERROR);
            }
            if (sms.configured()) {
                sms.send(c.phone(), "sw".equals(c.preferredLanguage())
                        ? "Namba yako ya kuingia ni " + code + ". Inaisha baada ya dakika " + OTP_MINUTES + ". Usimpe mtu yeyote."
                        : "Your sign-in code is " + code + ". It expires in " + OTP_MINUTES + " minutes. Do not share it.");
            }
        }
        otp = otpRepository.save(otp);
        return new StartResponse(otp.getId(), otp.getPhoneMasked(), OTP_MINUTES);
    }

    /** The code, then the PIN: checked, or set at the first sign-in or a reset (with the ID number). Issues the session. */
    @Transactional(noRollbackFor = AfriException.class)
    public LoginResponse verify(VerifyRequest r) {
        UUID tenantId = tenant(r == null ? null : r.institution());
        CustomerOtp otp = r.challengeId() == null ? null : otpRepository.findByIdAndTenantId(r.challengeId(), tenantId).orElse(null);
        if (otp == null || otp.getUsedAt() != null || otp.getExpiresAt().isBefore(LocalDateTime.now()) || otp.getAttempts() >= MAX_OTP_ATTEMPTS) {
            throw new AfriException("The code has expired; ask for a new one", ResponseEnum.AUTH_ERROR);
        }
        if (otp.getCustomerId() == null || !otp.getCodeHash().equals(SecureTokens.hash(r.code() == null ? "" : r.code().trim()))) {
            otp.setAttempts(otp.getAttempts() + 1);
            otpRepository.save(otp);
            throw new AfriException("The code is not right", ResponseEnum.AUTH_ERROR);
        }
        CustomerContactView c = customerService.getContact(tenantId, otp.getCustomerId());
        CustomerCredential cred = credentialRepository.findByTenantIdAndCustomerId(tenantId, otp.getCustomerId()).orElseGet(() -> {
            CustomerCredential n = new CustomerCredential();
            n.setTenantId(tenantId);
            n.setCustomerId(otp.getCustomerId());
            n.setUserId(userService.ensureCustomerUser(tenantId, otp.getCustomerId(), c.displayName(), c.phone()));
            return n;
        });
        if (otp.getPurpose() == CustomerOtp.Purpose.PIN_RESET) {
            if (!customerService.idNumberMatches(tenantId, otp.getCustomerId(), r.idNumber())) {
                otp.setAttempts(otp.getAttempts() + 1);
                otpRepository.save(otp);
                throw new AfriException("The ID number does not match our records", ResponseEnum.AUTH_ERROR);
            }
            setPin(cred, r.pin(), c);
            cred.setStatus(CustomerCredential.Status.ACTIVE);
            cred.setPinFailures(0);
            cred.setLockedAt(null);
        } else if (cred.getPinHash() == null) {
            setPin(cred, r.pin(), c); // first sign-in: the customer chooses the PIN
        } else {
            checkPin(cred, r.pin());
        }
        otp.setUsedAt(LocalDateTime.now());
        otpRepository.save(otp);
        cred.setLastSignInAt(LocalDateTime.now());
        cred.setLastChannel("APP");
        credentialRepository.save(cred);
        return authenticationService.signInCustomer(cred.getUserId());
    }

    /** The PIN check shared by the app and USSD: five wrong tries lock it until a reset. */
    @Transactional(noRollbackFor = AfriException.class)
    public void checkPin(CustomerCredential cred, String pin) {
        if (cred.getStatus() == CustomerCredential.Status.LOCKED) {
            throw new AfriException("Your PIN is locked after too many wrong tries; reset it with a code and your ID number", ResponseEnum.AUTH_ERROR);
        }
        if (cred.getPinHash() == null) throw new AfriException("Set your PIN in the app first", ResponseEnum.AUTH_ERROR);
        if (pin == null || !passwordEncoder.matches(pin, cred.getPinHash())) {
            cred.setPinFailures(cred.getPinFailures() + 1);
            if (cred.getPinFailures() >= MAX_PIN_FAILURES) {
                cred.setStatus(CustomerCredential.Status.LOCKED);
                cred.setLockedAt(LocalDateTime.now());
                log.warn("CUSTOMER_PIN_LOCKED {} after {} wrong PINs", cred.getCustomerId(), cred.getPinFailures());
            }
            credentialRepository.save(cred);
            int left = MAX_PIN_FAILURES - cred.getPinFailures();
            throw new AfriException(left > 0 ? "Wrong PIN; " + left + " tr" + (left == 1 ? "y" : "ies") + " left" : "Wrong PIN; it is now locked", ResponseEnum.AUTH_ERROR);
        }
        cred.setPinFailures(0);
        credentialRepository.save(cred);
    }

    private void setPin(CustomerCredential cred, String pin, CustomerContactView c) {
        if (pin == null || !pin.matches("\\d{4,6}")) throw new AfriException("The PIN is 4 to 6 digits", ResponseEnum.VALIDATION_ERROR);
        if (pin.chars().distinct().count() == 1 || "0123456789".contains(pin) || "9876543210".contains(pin)) {
            throw new AfriException("Choose a PIN that is not a repeated or running number", ResponseEnum.VALIDATION_ERROR);
        }
        if (c.phone() != null && c.phone().replaceAll("\\D", "").endsWith(pin)) throw new AfriException("Do not use the end of your phone number as the PIN", ResponseEnum.VALIDATION_ERROR);
        cred.setPinHash(passwordEncoder.encode(pin));
        cred.setPinSetAt(LocalDateTime.now());
    }

    /** The customer behind a signed-in customer account. */
    @Transactional(readOnly = true)
    public CustomerCredential credentialOf(UUID userId) {
        return credentialRepository.findByUserId(userId).orElseThrow(() -> new AfriException("Sign in with your phone first", ResponseEnum.AUTH_ERROR));
    }

    UUID tenant(String institution) {
        return tenantService.activeIdByCode(institution).orElseThrow(() -> new AfriException("Unknown institution", ResponseEnum.VALIDATION_ERROR));
    }

    static String mask(String phone) {
        String d = phone == null ? "" : phone.replaceAll("\\D", "");
        return d.length() < 4 ? "****" : "*".repeat(Math.max(0, d.length() - 3)) + d.substring(d.length() - 3);
    }
}
