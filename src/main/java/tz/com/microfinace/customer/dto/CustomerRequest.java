package tz.com.microfinace.customer.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.customer.entities.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Create or update a customer. Required fields depend on the type (FR-CUS-02): INDIVIDUAL needs names, gender, date of
 * birth, ID and phone; BUSINESS needs business name, registration number and phone; JOINT needs a name and at least two
 * existing individual customers as holders. On update the type cannot change, and identity fields (names, date of birth,
 * ID, phone) of an active customer only change after approval.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class CustomerRequest {
    @NotNull(message = "Customer type must be provided")
    private CustomerType type;

    @Size(max = 100)
    private String firstName;
    @Size(max = 100)
    private String middleName;
    @Size(max = 100)
    private String lastName;
    private Gender gender;
    @Past
    private LocalDate dateOfBirth;
    private MaritalStatus maritalStatus;
    @PositiveOrZero
    private Integer dependants;

    /** Business name (BUSINESS) or account name (JOINT). */
    @Size(max = 200)
    private String businessName;
    @Size(max = 40)
    private String tin;
    /** JOINT only: customer ids of the holders. */
    private Set<UUID> jointHolderIds;

    private IdType idType;
    @Size(max = 60)
    private String idNumber;
    @Size(max = 20)
    private String phone;
    @Email
    private String email;
    @Pattern(regexp = "[a-z]{2}", message = "Use a language code, e.g. sw or en")
    private String preferredLanguage;
    private CustomerSegment segment;
    private UUID branchId;
    private UUID officerId;
    private OnboardingChannel createdChannel;
    @PositiveOrZero
    private BigDecimal monthlyHouseholdExpenses;
    @Pattern(regexp = "[A-Z]{3}", message = "Use an ISO 4217 code, e.g. TZS")
    private String currency;

    private List<@Valid AddressDto> addresses = new ArrayList<>();
    private List<@Valid ContactDto> contacts = new ArrayList<>();
    private List<@Valid HouseholdMemberDto> householdMembers = new ArrayList<>();
    @Valid
    private EmploymentDto employment;
    @Valid
    private BusinessProfileDto businessProfile;

    /** Required when the phone or email matches an existing customer (US-07-03). */
    @Size(max = 500)
    private String duplicateJustification;
}
