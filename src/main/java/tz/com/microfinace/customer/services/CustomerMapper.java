package tz.com.microfinace.customer.services;

import tz.com.microfinace.customer.dto.*;
import tz.com.microfinace.customer.entities.*;

import java.util.Comparator;
import java.util.List;

/** Entity to response mapping, and copying the non-identity sections of a request onto a customer. */
final class CustomerMapper {
    private CustomerMapper() {
    }

    static CustomerDetail detail(Customer c, List<CustomerStatusHistory> history, List<CustomerChangeRequest> pending) {
        return new CustomerDetail(c.getId(), c.getCustomerNo(), c.getType(), c.getStatus(), c.getStatusReason(), c.getStatusExpiresAt(),
                c.getKycStatus(), c.getDisplayName(), c.getFirstName(), c.getMiddleName(), c.getLastName(), c.getGender(),
                c.getDateOfBirth(), c.getMaritalStatus(), c.getDependants(), c.getBusinessName(), c.getTin(), c.getIdType(),
                Masking.idNumber(c.getIdNumber()), Masking.phone(c.getPhone()), c.getEmail(), c.getPreferredLanguage(), c.getSegment(),
                c.getBranchId(), c.getOfficerId(), c.getCreatedChannel(), c.getMonthlyHouseholdExpenses(), c.getCurrency(),
                c.getMergedIntoId(),
                c.getJointHolders().stream().sorted(Comparator.comparing(Customer::getDisplayName)).map(CustomerSummary::from).toList(),
                c.getAddresses().stream().map(a -> new AddressDto(a.getType(), a.getLine(), a.getCity(), a.getDistrict(), a.getRegion(),
                        a.getCountryCode(), a.getLatitude(), a.getLongitude(), a.isPrimaryAddress())).toList(),
                c.getContacts().stream().map(k -> new ContactDto(k.getType(), k.getName(), k.getPhone(), k.getRelationship())).toList(),
                c.getHouseholdMembers().stream().map(h -> new HouseholdMemberDto(h.getRelationship(), h.getAgeBand(),
                        h.getMonthlyIncomeContribution())).toList(),
                c.getEmployment() == null ? null : new EmploymentDto(c.getEmployment().getEmployerName(), c.getEmployment().getOccupation(),
                        c.getEmployment().getMonthlyIncome(), c.getEmployment().isVerified()),
                c.getBusinessProfile() == null ? null : new BusinessProfileDto(c.getBusinessProfile().getBusinessType(),
                        c.getBusinessProfile().getYearsInBusiness(), c.getBusinessProfile().getMonthlyRevenue(),
                        c.getBusinessProfile().getMonthlyExpenses(), c.getBusinessProfile().getRegistrationNo()),
                history.stream().map(StatusHistoryResponse::from).toList(),
                pending.stream().map(ChangeRequestResponse::from).toList(),
                c.getCreatedBy(), c.getCreatedAt(), c.getActivatedAt());
    }

    /** Omitted lists arrive as null: Jackson builds the request through its constructor, so field initialisers do not run. */
    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }

    /** Everything except identity data (names, date of birth, ID, phone), which may need approval. */
    static void applyProfile(Customer c, CustomerRequest r) {
        c.setGender(r.getGender());
        c.setMaritalStatus(r.getMaritalStatus());
        c.setDependants(r.getDependants());
        c.setTin(r.getTin());
        c.setEmail(r.getEmail() == null || r.getEmail().isBlank() ? null : r.getEmail().trim().toLowerCase());
        c.setPreferredLanguage(r.getPreferredLanguage());
        c.setSegment(r.getSegment());
        c.setBranchId(r.getBranchId());
        c.setOfficerId(r.getOfficerId());
        c.setMonthlyHouseholdExpenses(r.getMonthlyHouseholdExpenses());
        c.setCurrency(r.getCurrency());

        c.getAddresses().clear();
        boolean primarySet = false;
        for (AddressDto a : orEmpty(r.getAddresses())) {
            CustomerAddress address = new CustomerAddress(c, a.getType(), a.getLine(), a.getCity(), a.getDistrict(), a.getRegion(),
                    a.getCountryCode(), a.getLatitude(), a.getLongitude(), Boolean.TRUE.equals(a.getPrimary()) && !primarySet);
            primarySet |= address.isPrimaryAddress();
            c.getAddresses().add(address);
        }
        if (!primarySet && !c.getAddresses().isEmpty()) {
            c.getAddresses().get(0).setPrimaryAddress(true); // exactly one primary address
        }
        c.getContacts().clear();
        orEmpty(r.getContacts()).forEach(k -> c.getContacts().add(new CustomerContact(c, k.getType(), k.getName(), k.getPhone(), k.getRelationship())));
        c.getHouseholdMembers().clear();
        orEmpty(r.getHouseholdMembers()).forEach(h -> c.getHouseholdMembers().add(
                new HouseholdMember(c, h.getRelationship(), h.getAgeBand(), h.getMonthlyIncomeContribution())));

        EmploymentDto e = r.getEmployment();
        if (e == null) {
            c.setEmployment(null);
        } else if (c.getEmployment() == null) {
            c.setEmployment(new CustomerEmployment(c, e.getEmployerName(), e.getOccupation(), e.getMonthlyIncome(), Boolean.TRUE.equals(e.getVerified())));
        } else {
            c.getEmployment().setEmployerName(e.getEmployerName());
            c.getEmployment().setOccupation(e.getOccupation());
            c.getEmployment().setMonthlyIncome(e.getMonthlyIncome());
            c.getEmployment().setVerified(Boolean.TRUE.equals(e.getVerified()));
        }
        BusinessProfileDto b = r.getBusinessProfile();
        if (b == null) {
            c.setBusinessProfile(null);
        } else if (c.getBusinessProfile() == null) {
            c.setBusinessProfile(new CustomerBusinessProfile(c, b.getBusinessType(), b.getYearsInBusiness(), b.getMonthlyRevenue(),
                    b.getMonthlyExpenses(), b.getRegistrationNo()));
        } else {
            c.getBusinessProfile().setBusinessType(b.getBusinessType());
            c.getBusinessProfile().setYearsInBusiness(b.getYearsInBusiness());
            c.getBusinessProfile().setMonthlyRevenue(b.getMonthlyRevenue());
            c.getBusinessProfile().setMonthlyExpenses(b.getMonthlyExpenses());
            c.getBusinessProfile().setRegistrationNo(b.getRegistrationNo());
        }
    }
}
