package tz.com.microfinace.customer.services;

import tz.com.microfinace.customer.entities.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * How complete a customer's profile is (BP-07 business rule: "profile completeness score must reach the threshold
 * before submission"). Each item the onboarding form asks for counts once; the score is the share present, 0 to 100,
 * with the missing items named so the officer knows what to collect.
 */
public final class ProfileCompleteness {
    private ProfileCompleteness() {
    }

    public record Score(int percent, List<String> missing) {
    }

    private record Item(String label, Predicate<Customer> present) {
    }

    private static final List<Item> INDIVIDUAL = List.of(
            new Item("first and last name", c -> has(c.getFirstName()) && has(c.getLastName())),
            new Item("gender", c -> c.getGender() != null),
            new Item("date of birth", c -> c.getDateOfBirth() != null),
            new Item("ID number", c -> has(c.getIdNumber())),
            new Item("phone", c -> has(c.getPhone())),
            new Item("marital status", c -> c.getMaritalStatus() != null),
            new Item("number of dependants", c -> c.getDependants() != null),
            new Item("residential address", ProfileCompleteness::hasAddress),
            new Item("GPS position of an address", ProfileCompleteness::hasGps),
            new Item("next of kin", c -> c.getContacts().stream().anyMatch(k -> has(k.getName()) && has(k.getPhone()))),
            new Item("employment or business profile with income", ProfileCompleteness::hasIncome),
            new Item("monthly household expenses", c -> positive(c.getMonthlyHouseholdExpenses())),
            new Item("segment", c -> c.getSegment() != null),
            new Item("relationship officer", c -> c.getOfficerId() != null));

    private static final List<Item> BUSINESS = List.of(
            new Item("business name", c -> has(c.getBusinessName())),
            new Item("TIN", c -> has(c.getTin())),
            new Item("registration number", c -> c.getBusinessProfile() != null && has(c.getBusinessProfile().getRegistrationNo())),
            new Item("phone", c -> has(c.getPhone())),
            new Item("business address", ProfileCompleteness::hasAddress),
            new Item("GPS position of an address", ProfileCompleteness::hasGps),
            new Item("contact person", c -> c.getContacts().stream().anyMatch(k -> has(k.getName()) && has(k.getPhone()))),
            new Item("business type and years in business", c -> c.getBusinessProfile() != null && has(c.getBusinessProfile().getBusinessType())
                    && c.getBusinessProfile().getYearsInBusiness() != null),
            new Item("monthly revenue and expenses", c -> c.getBusinessProfile() != null && positive(c.getBusinessProfile().getMonthlyRevenue())
                    && c.getBusinessProfile().getMonthlyExpenses() != null),
            new Item("segment", c -> c.getSegment() != null),
            new Item("relationship officer", c -> c.getOfficerId() != null));

    public static Score of(Customer c) {
        List<Item> items = c.getType() == CustomerType.BUSINESS ? BUSINESS : INDIVIDUAL;
        List<String> missing = new ArrayList<>();
        for (Item i : items) {
            boolean ok;
            try {
                ok = i.present().test(c);
            } catch (RuntimeException e) { // an encrypted field that cannot be read counts as missing
                ok = false;
            }
            if (!ok) missing.add(i.label());
        }
        int percent = (int) Math.round(100.0 * (items.size() - missing.size()) / items.size());
        return new Score(percent, missing);
    }

    private static boolean hasAddress(Customer c) {
        return c.getAddresses().stream().anyMatch(a -> has(a.getLine()) || has(a.getCity()));
    }

    private static boolean hasGps(Customer c) {
        return c.getAddresses().stream().anyMatch(a -> a.getLatitude() != null && a.getLongitude() != null);
    }

    private static boolean hasIncome(Customer c) {
        return c.getEmployment() != null && positive(c.getEmployment().getMonthlyIncome())
                || c.getBusinessProfile() != null && positive(c.getBusinessProfile().getMonthlyRevenue());
    }

    private static boolean has(String s) {
        return s != null && !s.isBlank();
    }

    private static boolean positive(BigDecimal b) {
        return b != null && b.signum() > 0;
    }
}
