package tz.com.microfinace.integration.services;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A licensed credit reference bureau (e.g. Creditinfo Tanzania): the customer's credit accounts with all lenders. */
public interface CreditBureau {

    record Subject(String idType, String idNumber, String fullName, LocalDate dateOfBirth, String phone) {
    }

    /** status: OPEN, CLOSED, WRITTEN_OFF; memberCode identifies the reporting lender (ours is left out of the burden). */
    record Account(String lender, String memberCode, String type, String status, String currency, BigDecimal outstanding, BigDecimal monthlyInstalment,
                   int daysPastDue) {
    }

    record Report(String provider, String reference, List<Account> accounts) {
    }

    String provider();

    boolean configured();

    /** The institution's own member code at the bureau, if known. */
    String memberCode(UUID tenantId);

    Report enquire(UUID tenantId, Subject subject);

    /** One of our credit accounts as reported to the bureau each month (BP-26): status OPEN, CLOSED or WRITTEN_OFF. */
    record CreditRecord(Subject subject, String customerNo, String accountNo, String type, String status, String currency, LocalDate openedOn,
                        LocalDate maturityDate, LocalDate closedOn, BigDecimal principal, BigDecimal outstanding, BigDecimal overdue,
                        BigDecimal monthlyInstalment, int daysPastDue) {
    }

    record Rejected(String accountNo, String reason) {
    }

    record Submission(String reference, int accepted, List<Rejected> rejected) {
    }

    /** The month's data submission of the institution's credit accounts; a resubmission of a month replaces it at the bureau. */
    Submission submit(UUID tenantId, String period, List<CreditRecord> records);
}
