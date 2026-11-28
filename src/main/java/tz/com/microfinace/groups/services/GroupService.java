package tz.com.microfinace.groups.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.DocumentManagement.services.FileService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.dto.CustomerProductView;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.groups.entities.*;
import tz.com.microfinace.groups.repositories.*;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Group and village bank formation (BP-10, FR-GRP-01/02): register the group, add onboarded customers within the
 * size rules, elect officials for a term, store the constitution, run pre-loan training, sign the social guarantee,
 * and have a branch manager other than the officer recognise it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GroupService {
    private final CustomerGroupRepository groupRepository;
    private final GroupMemberRepository memberRepository;
    private final GroupSettingsRepository settingsRepository;
    private final GroupMeetingRepository meetingRepository;
    private final GroupFundEntryRepository fundRepository;
    private final CustomerService customerService;
    private final OrgUnitDirectory orgUnits;
    private final FileService fileService;
    private final TenantService tenantService;
    private final LoanPortfolio loanPortfolio;
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    public record GroupRequest(String name, GroupType type, UUID branchId, UUID centreId, UUID officerId, String meetingPlace, BigDecimal latitude,
                               BigDecimal longitude, DayOfWeek meetingDay, MeetingFrequency meetingFrequency, String currency) {
    }

    public record Official(UUID customerId, MemberRole role, LocalDate termEndsOn) {
    }

    public record GroupView(CustomerGroup group, List<GroupMember> members, BigDecimal groupFund, BigDecimal socialFund, int trainingSessionsHeld,
                            List<String> recognitionChecks) {
    }

    // ---------------------------------------------------------------- settings

    @Transactional(readOnly = true)
    public GroupSettings settings(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            GroupSettings s = new GroupSettings();
            s.setTenantId(tenantId);
            return s;
        });
    }

    @Transactional
    public GroupSettings updateSettings(GroupSettings r, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        if (r.getMinMembers() < 2 || r.getMaxMembers() < r.getMinMembers()) throw new AfriException("Give a size range of at least 2 members", ResponseEnum.VALIDATION_ERROR);
        if (r.getMinAttendancePercent() < 0 || r.getMinAttendancePercent() > 100) throw new AfriException("Attendance is a percentage", ResponseEnum.VALIDATION_ERROR);
        for (BigDecimal v : List.of(nz(r.getAbsenceFine()), nz(r.getLateFine()), nz(r.getSavingsPerMeeting()), nz(r.getGroupFundPerMeeting()), nz(r.getSocialFundPerMeeting()))) {
            if (v.signum() < 0) throw new AfriException("Amounts cannot be negative", ResponseEnum.VALIDATION_ERROR);
        }
        GroupSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            GroupSettings fresh = new GroupSettings();
            fresh.setTenantId(tenantId);
            fresh.setCreatedBy(ctx.userId());
            return fresh;
        });
        s.setMinMembers(r.getMinMembers());
        s.setMaxMembers(r.getMaxMembers());
        s.setOneBorrowingGroup(r.isOneBorrowingGroup());
        s.setTrainingSessions(Math.max(0, r.getTrainingSessions()));
        s.setAbsenceFine(nz(r.getAbsenceFine()));
        s.setLateFine(nz(r.getLateFine()));
        s.setSavingsPerMeeting(nz(r.getSavingsPerMeeting()));
        s.setSavingsProductId(r.getSavingsProductId());
        s.setGroupFundPerMeeting(nz(r.getGroupFundPerMeeting()));
        s.setSocialFundPerMeeting(nz(r.getSocialFundPerMeeting()));
        s.setCoverFromGroupFund(r.isCoverFromGroupFund());
        s.setMinAttendancePercent(r.getMinAttendancePercent());
        s.setAttendanceMeetings(Math.max(1, r.getAttendanceMeetings()));
        s.setNextCycleIncreasePercent(Math.max(0, r.getNextCycleIncreasePercent()));
        if (r.getMaxCloseRelatives() != null && r.getMaxCloseRelatives() < 0) throw new AfriException("The relatives limit is 0 or more", ResponseEnum.VALIDATION_ERROR);
        s.setMaxCloseRelatives(r.getMaxCloseRelatives());
        s.setUpdatedBy(ctx.userId());
        return settingsRepository.save(s);
    }

    // ---------------------------------------------------------------- the group

    @Transactional
    public CustomerGroup create(GroupRequest r, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        if (r == null || r.name() == null || r.name().isBlank() || r.type() == null || r.branchId() == null || r.meetingFrequency() == null) {
            throw new AfriException("Give the name, type, branch and meeting frequency", ResponseEnum.VALIDATION_ERROR);
        }
        orgUnits.requireOperatingUnit(tenantId, r.branchId());
        if (r.centreId() != null) orgUnits.requireActiveUnit(tenantId, r.centreId());
        CustomerGroup g = new CustomerGroup();
        g.setTenantId(tenantId);
        g.setGroupNo(DocumentNumbers.next("GR", no -> groupRepository.existsByTenantIdAndGroupNo(tenantId, no)));
        g.setType(r.type());
        g.setCurrency(r.currency() != null ? r.currency().trim().toUpperCase(Locale.ROOT) : tenantService.getSettings(tenantId).getBaseCurrency());
        g.setOfficerId(r.officerId() != null ? r.officerId() : ctx.userId());
        g.setCreatedBy(ctx.userId());
        apply(g, r);
        g = groupRepository.save(g);
        log.info("Group {} ({}) registered by {}", g.getGroupNo(), g.getType(), ctx.userId());
        return g;
    }

    @Transactional
    public CustomerGroup update(UUID id, GroupRequest r, AuthContext ctx) {
        CustomerGroup g = find(id, ctx);
        if (g.getStatus() == GroupStatus.CLOSED) throw new AfriException("The group is closed", ResponseEnum.VALIDATION_ERROR);
        if (r.branchId() != null && !r.branchId().equals(g.getBranchId())) orgUnits.requireOperatingUnit(g.getTenantId(), r.branchId());
        if (r.officerId() != null) g.setOfficerId(r.officerId());
        apply(g, r);
        g.setUpdatedBy(ctx.userId());
        return groupRepository.save(g);
    }

    private static void apply(CustomerGroup g, GroupRequest r) {
        if (r.name() != null && !r.name().isBlank()) g.setName(r.name().trim());
        if (r.branchId() != null) g.setBranchId(r.branchId());
        g.setCentreId(r.centreId());
        g.setMeetingPlace(r.meetingPlace() == null ? null : r.meetingPlace().trim());
        g.setLatitude(r.latitude());
        g.setLongitude(r.longitude());
        g.setMeetingDay(r.meetingDay());
        if (r.meetingFrequency() != null) g.setMeetingFrequency(r.meetingFrequency());
    }

    @Transactional(readOnly = true)
    public GroupView view(UUID id, AuthContext ctx) {
        CustomerGroup g = find(id, ctx);
        return new GroupView(g, memberRepository.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(g.getId()), fundRepository.balance(g.getId(), GroupFundEntry.Fund.GROUP_SAVINGS),
                fundRepository.balance(g.getId(), GroupFundEntry.Fund.SOCIAL), trainingHeld(g), g.getStatus() == GroupStatus.FORMING ? recognitionChecks(g) : List.of());
    }

    @Transactional(readOnly = true)
    public List<CustomerGroup> list(GroupStatus status, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        return status == null ? groupRepository.findByTenantIdOrderByName(tenantId) : groupRepository.findByTenantIdAndStatusOrderByName(tenantId, status);
    }

    /** The active groups a customer belongs to (Customer 360, W-12). */
    @Transactional(readOnly = true)
    public List<CustomerGroup> groupsOf(UUID customerId, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        return memberRepository.findByTenantIdAndCustomerIdAndLeftOnIsNull(tenantId, customerId).stream()
                .map(m -> groupRepository.findById(m.getGroupId()).orElse(null)).filter(Objects::nonNull).toList();
    }

    /** The active groups an officer runs (the field app's portfolio, BP-31). */
    @Transactional(readOnly = true)
    public List<CustomerGroup> officerGroups(UUID tenantId, UUID officerId) {
        return groupRepository.findByTenantIdAndOfficerIdAndStatus(tenantId, officerId, GroupStatus.ACTIVE);
    }

    @Transactional(readOnly = true)
    public List<GroupMember> members(UUID groupId) {
        return memberRepository.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(groupId);
    }

    // ---------------------------------------------------------------- members

    @Transactional
    public GroupMember addMember(UUID groupId, UUID customerId, AuthContext ctx) {
        CustomerGroup g = find(groupId, ctx);
        if (g.getStatus() == GroupStatus.CLOSED || g.getStatus() == GroupStatus.SUSPENDED) throw new AfriException("The group is " + g.getStatus(), ResponseEnum.VALIDATION_ERROR);
        CustomerProductView c = customerService.getForProducts(g.getTenantId(), customerId);
        if (c == null || !c.isActive()) throw new AfriException("Only active, onboarded customers join a group (BP-07/BP-08)", ResponseEnum.VALIDATION_ERROR);
        if (c.type() != CustomerType.INDIVIDUAL) throw new AfriException("Group members are individual customers", ResponseEnum.VALIDATION_ERROR);
        List<GroupMember> current = memberRepository.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(g.getId());
        if (current.stream().anyMatch(m -> m.getCustomerId().equals(customerId))) throw new AfriException(c.displayName() + " is already a member", ResponseEnum.VALIDATION_ERROR);
        GroupSettings s = settings(g.getTenantId());
        if (current.size() >= s.getMaxMembers()) throw new AfriException("The group has the most members allowed (" + s.getMaxMembers() + ")", ResponseEnum.VALIDATION_ERROR);
        if (s.isOneBorrowingGroup() && g.getType() != GroupType.VSLA) {
            for (GroupMember other : memberRepository.findByTenantIdAndCustomerIdAndLeftOnIsNull(g.getTenantId(), customerId)) {
                CustomerGroup og = groupRepository.findById(other.getGroupId()).orElse(null);
                if (og != null && og.getType() != GroupType.VSLA && og.getStatus() != GroupStatus.CLOSED) {
                    throw new AfriException(c.displayName() + " already borrows through group " + og.getName() + " (one borrowing group at a time)", ResponseEnum.VALIDATION_ERROR);
                }
            }
        }
        if (s.getMaxCloseRelatives() != null && !current.isEmpty()) { // BP-10: members must not be close relatives beyond the limit
            List<String> relatives = closeRelatives(g.getTenantId(), customerId, current);
            if (relatives.size() > s.getMaxCloseRelatives()) {
                throw new AfriException(c.displayName() + " is a close relative of " + String.join(", ", relatives) + " in this group; at most "
                        + s.getMaxCloseRelatives() + " allowed", ResponseEnum.VALIDATION_ERROR);
            }
        }
        GroupMember m = new GroupMember();
        m.setTenantId(g.getTenantId());
        m.setGroupId(g.getId());
        m.setCustomerId(customerId);
        m.setCustomerNo(c.customerNo());
        m.setDisplayName(c.displayName());
        m.setJoinedOn(LocalDate.now());
        m.setCreatedBy(ctx.userId());
        return memberRepository.save(m);
    }

    static final java.util.Set<String> CLOSE = java.util.Set.of("SPOUSE", "HUSBAND", "WIFE", "PARENT", "FATHER", "MOTHER", "CHILD", "SON", "DAUGHTER",
            "SIBLING", "BROTHER", "SISTER", "MUME", "MKE", "BABA", "MAMA", "MTOTO", "KAKA", "DADA");

    /** Members linked to the new one as close relatives, in either direction, through next-of-kin phone numbers. */
    List<String> closeRelatives(UUID tenantId, UUID newCustomer, List<GroupMember> members) {
        java.util.Map<String, GroupMember> byPhone = new java.util.HashMap<>();
        for (GroupMember m : members) {
            String p = digits(customerService.getContact(tenantId, m.getCustomerId()).phone());
            if (p != null) byPhone.put(p, m);
        }
        String newPhone = digits(customerService.getContact(tenantId, newCustomer).phone());
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (Object[] k : entityManager.createQuery("select k.customer.id, k from CustomerContact k where k.customer.tenantId = :t and k.customer.id in :ids",
                        Object[].class).setParameter("t", tenantId)
                .setParameter("ids", java.util.stream.Stream.concat(members.stream().map(GroupMember::getCustomerId), java.util.stream.Stream.of(newCustomer)).toList())
                .getResultList()) {
            tz.com.microfinace.customer.entities.CustomerContact contact = (tz.com.microfinace.customer.entities.CustomerContact) k[1];
            if (contact.getRelationship() == null || !CLOSE.contains(contact.getRelationship().trim().toUpperCase(java.util.Locale.ROOT))) continue;
            String phone = digits(contact.getPhone());
            if (phone == null) continue;
            if (newCustomer.equals(k[0]) && byPhone.containsKey(phone)) out.add(byPhone.get(phone).getDisplayName()); // a member is the new one's relative
            else if (!newCustomer.equals(k[0]) && phone.equals(newPhone)) { // the new one is a member's relative
                members.stream().filter(m -> m.getCustomerId().equals(k[0])).findFirst().ifPresent(m -> out.add(m.getDisplayName()));
            }
        }
        return new java.util.ArrayList<>(out);
    }

    private static String digits(String phone) {
        if (phone == null) return null;
        String d = phone.replaceAll("[^0-9]", "");
        return d.length() < 9 ? null : d.substring(d.length() - 9); // the national number, whatever the prefix
    }

    @Transactional
    public GroupMember removeMember(UUID groupId, UUID customerId, String reason, AuthContext ctx) {
        CustomerGroup g = find(groupId, ctx);
        GroupMember m = member(g, customerId);
        if (reason == null || reason.isBlank()) throw new AfriException("Say why the member leaves", ResponseEnum.VALIDATION_ERROR);
        boolean owes = loanPortfolio.groupLoans(g.getTenantId(), g.getId(), LocalDate.now()).stream()
                .anyMatch(l -> l.customerId().equals(customerId) && "ACTIVE".equals(l.status()));
        if (owes) throw new AfriException(m.getDisplayName() + " has a group loan running; it is repaid or moved first", ResponseEnum.VALIDATION_ERROR);
        m.setLeftOn(LocalDate.now());
        m.setLeftReason(reason.trim());
        m.setRole(MemberRole.MEMBER);
        m.setUpdatedBy(ctx.userId());
        return memberRepository.save(m);
    }

    /** Officials elected by the members, each for a term (BP-10 step 3); one person per office, offices rotate. */
    @Transactional
    public List<GroupMember> officials(UUID groupId, List<Official> officials, AuthContext ctx) {
        CustomerGroup g = find(groupId, ctx);
        if (officials == null || officials.isEmpty()) throw new AfriException("Give the officials", ResponseEnum.VALIDATION_ERROR);
        Set<MemberRole> seen = EnumSet.noneOf(MemberRole.class);
        Set<UUID> people = new HashSet<>();
        for (Official o : officials) {
            if (o.role() == null || o.role() == MemberRole.MEMBER) throw new AfriException("Offices are CHAIR, TREASURER and SECRETARY", ResponseEnum.VALIDATION_ERROR);
            if (!seen.add(o.role())) throw new AfriException("One person per office: " + o.role(), ResponseEnum.VALIDATION_ERROR);
            if (!people.add(o.customerId())) throw new AfriException("A member holds one office at a time", ResponseEnum.VALIDATION_ERROR);
            if (o.termEndsOn() == null || !o.termEndsOn().isAfter(LocalDate.now())) throw new AfriException("Give each official's term end date", ResponseEnum.VALIDATION_ERROR);
        }
        List<GroupMember> members = memberRepository.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(g.getId());
        for (GroupMember m : members) {
            Official o = officials.stream().filter(x -> x.customerId().equals(m.getCustomerId())).findFirst().orElse(null);
            if (o == null && seen.contains(m.getRole())) { // replaced in that office
                m.setRole(MemberRole.MEMBER);
                m.setTermEndsOn(null);
            } else if (o != null) {
                m.setRole(o.role());
                m.setTermEndsOn(o.termEndsOn());
            }
        }
        for (Official o : officials) member(g, o.customerId()); // all must be members
        memberRepository.saveAll(members);
        log.info("Group {} officials: {}", g.getGroupNo(), officials);
        return members;
    }

    @Transactional
    public CustomerGroup constitution(UUID groupId, UUID fileId, AuthContext ctx) {
        CustomerGroup g = find(groupId, ctx);
        Object file;
        try {
            file = fileId == null ? null : fileService.getFileById(fileId.toString(), ctx);
        } catch (RuntimeException e) {
            file = null;
        }
        if (file == null) throw new AfriException("Upload the constitution and by-laws and give the file id", ResponseEnum.VALIDATION_ERROR);
        g.setConstitutionFileId(fileId);
        g.setUpdatedBy(ctx.userId());
        return groupRepository.save(g);
    }

    /** Members sign the social guarantee matrix: each guarantees the others (BP-10 step 7). */
    @Transactional
    public List<GroupMember> signGuarantee(UUID groupId, List<UUID> customerIds, AuthContext ctx) {
        CustomerGroup g = find(groupId, ctx);
        if (g.getType() == GroupType.VSLA) throw new AfriException("A VSLA does not borrow from the institution under a social guarantee", ResponseEnum.VALIDATION_ERROR);
        List<GroupMember> members = memberRepository.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(g.getId());
        Set<UUID> who = customerIds == null || customerIds.isEmpty() ? null : new HashSet<>(customerIds);
        for (GroupMember m : members) {
            if ((who == null || who.contains(m.getCustomerId())) && m.getGuaranteeSignedAt() == null) m.setGuaranteeSignedAt(LocalDateTime.now());
        }
        return memberRepository.saveAll(members);
    }

    // ---------------------------------------------------------------- recognition

    /** What still stands between a forming group and recognition. */
    List<String> recognitionChecks(CustomerGroup g) {
        GroupSettings s = settings(g.getTenantId());
        List<GroupMember> members = memberRepository.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(g.getId());
        List<String> out = new ArrayList<>();
        if (members.size() < s.getMinMembers() || members.size() > s.getMaxMembers()) {
            out.add(members.size() + " member(s); a group has " + s.getMinMembers() + " to " + s.getMaxMembers());
        }
        for (MemberRole r : List.of(MemberRole.CHAIR, MemberRole.TREASURER, MemberRole.SECRETARY)) {
            if (members.stream().noneMatch(m -> m.getRole() == r)) out.add("no " + r.name().toLowerCase(Locale.ROOT) + " elected");
        }
        if (g.getConstitutionFileId() == null) out.add("the constitution is not uploaded");
        List<GroupMeeting> trainings = meetingRepository.findByGroupIdAndKindOrderByMeetingDateDesc(g.getId(), GroupMeeting.Kind.TRAINING).stream()
                .filter(t -> t.getStatus() != GroupMeeting.Status.OPEN).toList();
        if (trainings.size() < s.getTrainingSessions()) out.add(trainings.size() + " of " + s.getTrainingSessions() + " training session(s) held");
        for (GroupMember m : members) {
            long attended = trainings.stream().filter(t -> t.getLines().stream().anyMatch(l -> l.getCustomerId().equals(m.getCustomerId()) && l.isPresent())).count();
            if (attended < s.getTrainingSessions()) out.add(m.getDisplayName() + " attended " + attended + " of " + s.getTrainingSessions() + " training session(s)");
        }
        if (g.getType() != GroupType.VSLA) {
            List<String> unsigned = members.stream().filter(m -> m.getGuaranteeSignedAt() == null).map(GroupMember::getDisplayName).toList();
            if (!unsigned.isEmpty()) out.add("social guarantee not signed by " + String.join(", ", unsigned));
        }
        return out;
    }

    @Transactional
    public CustomerGroup recognise(UUID groupId, String comment, AuthContext ctx) {
        CustomerGroup g = find(groupId, ctx);
        if (g.getStatus() != GroupStatus.FORMING) throw new AfriException("The group is " + g.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(g.getOfficerId(), ctx.userId());
        AccessChangeRequest.requireDifferent(g.getCreatedBy(), ctx.userId());
        List<String> open = recognitionChecks(g);
        if (!open.isEmpty()) throw new AfriException("The group cannot be recognised yet: " + String.join("; ", open), ResponseEnum.VALIDATION_ERROR);
        g.setStatus(GroupStatus.ACTIVE);
        g.setFormedOn(LocalDate.now());
        g.setApprovedBy(ctx.userId());
        g.setApprovedAt(LocalDateTime.now());
        log.info("GROUP_RECOGNISED {} {} by {}{}", g.getGroupNo(), g.getName(), ctx.userId(), comment == null ? "" : ": " + comment);
        return groupRepository.save(g);
    }

    @Transactional
    public CustomerGroup changeStatus(UUID groupId, GroupStatus status, String reason, AuthContext ctx) {
        CustomerGroup g = find(groupId, ctx);
        if (status == null || status == GroupStatus.FORMING || status == GroupStatus.ACTIVE && g.getStatus() != GroupStatus.SUSPENDED) {
            throw new AfriException("A group is suspended, re-activated after a suspension, or closed", ResponseEnum.VALIDATION_ERROR);
        }
        if (reason == null || reason.isBlank()) throw new AfriException("Say why", ResponseEnum.VALIDATION_ERROR);
        if (status == GroupStatus.CLOSED) {
            boolean running = loanPortfolio.groupLoans(g.getTenantId(), g.getId(), LocalDate.now()).stream().anyMatch(l -> "ACTIVE".equals(l.status()));
            if (running) throw new AfriException("Group loans are still running", ResponseEnum.VALIDATION_ERROR);
            if (fundRepository.balance(g.getId(), GroupFundEntry.Fund.GROUP_SAVINGS).signum() != 0 || fundRepository.balance(g.getId(), GroupFundEntry.Fund.SOCIAL).signum() != 0) {
                throw new AfriException("Pay out the group and social funds first", ResponseEnum.VALIDATION_ERROR);
            }
        }
        g.setStatus(status);
        g.setUpdatedBy(ctx.userId());
        log.info("Group {} {}: {}", g.getGroupNo(), status, reason.trim());
        return groupRepository.save(g);
    }

    // ---------------------------------------------------------------- helpers

    int trainingHeld(CustomerGroup g) {
        return (int) meetingRepository.findByGroupIdAndKindOrderByMeetingDateDesc(g.getId(), GroupMeeting.Kind.TRAINING).stream()
                .filter(t -> t.getStatus() != GroupMeeting.Status.OPEN).count();
    }

    GroupMember member(CustomerGroup g, UUID customerId) {
        return memberRepository.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(g.getId()).stream().filter(m -> m.getCustomerId().equals(customerId)).findFirst()
                .orElseThrow(() -> new AfriException("Not a member of " + g.getName(), ResponseEnum.VALIDATION_ERROR));
    }

    public CustomerGroup find(UUID id, AuthContext ctx) {
        return groupRepository.findByIdAndTenantId(id, tenant(ctx)).orElseThrow(() -> new AfriException("Group not found", ResponseEnum.NOT_FOUND));
    }

    static UUID tenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }

    static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
