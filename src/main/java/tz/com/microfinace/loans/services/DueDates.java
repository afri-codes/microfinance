package tz.com.microfinace.loans.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.localisation.services.BusinessCalendar;

import java.time.LocalDate;
import java.util.UUID;
import java.util.function.UnaryOperator;

/** The institution's business days for loan due dates (BP-22): a date on a weekend or holiday moves to the next business day. */
@Component
@RequiredArgsConstructor
public class DueDates {
    private final BusinessCalendar calendar;

    public UnaryOperator<LocalDate> of(UUID tenantId) {
        return d -> calendar.onOrAfter(tenantId, d);
    }
}
