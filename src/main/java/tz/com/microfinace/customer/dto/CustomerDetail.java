package tz.com.microfinace.customer.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.customer.entities.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Customer 360 (MF-DEV-04 section 2.3): profile, addresses, contacts, household, income, history, pending changes. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class CustomerDetail {
    private UUID id;
    private String customerNo;
    private CustomerType type;
    private CustomerStatus status;
    private String statusReason;
    private LocalDate statusExpiresAt;
    private String kycStatus;
    private String displayName;
    private String firstName;
    private String middleName;
    private String lastName;
    private Gender gender;
    private LocalDate dateOfBirth;
    private MaritalStatus maritalStatus;
    private Integer dependants;
    private String businessName;
    private String tin;
    private IdType idType;
    private String idNumberMasked;
    private String phoneMasked;
    private String email;
    private String preferredLanguage;
    private CustomerSegment segment;
    private UUID branchId;
    private UUID officerId;
    private OnboardingChannel createdChannel;
    private BigDecimal monthlyHouseholdExpenses;
    private String currency;
    private UUID mergedIntoId;
    private List<CustomerSummary> jointHolders;
    private List<AddressDto> addresses;
    private List<ContactDto> contacts;
    private List<HouseholdMemberDto> householdMembers;
    private EmploymentDto employment;
    private BusinessProfileDto businessProfile;
    private List<StatusHistoryResponse> statusHistory;
    private List<ChangeRequestResponse> pendingChanges;
    private UUID createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime activatedAt;
}
