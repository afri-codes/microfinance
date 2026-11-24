package tz.com.microfinace.localisation.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.localisation.repositories.HolidayRepository;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.UUID;

/** Business days of an institution: not Saturday, Sunday or one of its holidays. */
@Service
@RequiredArgsConstructor
public class BusinessCalendar {
    private final HolidayRepository holidayRepository;

    @Transactional(readOnly = true)
    public boolean isBusinessDay(UUID tenantId, LocalDate d) {
        return d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY && !holidayRepository.existsByTenantIdAndDate(tenantId, d);
    }

    /** The date itself, or the next business day after it. */
    @Transactional(readOnly = true)
    public LocalDate onOrAfter(UUID tenantId, LocalDate d) {
        LocalDate x = d;
        for (int i = 0; i < 14 && !isBusinessDay(tenantId, x); i++) x = x.plusDays(1);
        return x;
    }
}
