package tz.com.microfinace.groups.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/** One member at one meeting: what was due, what came in, the waterfall cover and the VSLA ledger moves. */
@Embeddable
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class MeetingLine {
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "display_name", length = 200)
    private String displayName;
    @Column(nullable = false)
    private boolean present;
    @Column(nullable = false)
    private boolean late;
    @Column(name = "repayment_due", precision = 19, scale = 2)
    private BigDecimal repaymentDue = BigDecimal.ZERO;
    /** Paid towards the member's loans by the member. */
    @Column(precision = 19, scale = 2)
    private BigDecimal repaid = BigDecimal.ZERO;
    /** Paid towards the member's loans by co-members (social guarantee). */
    @Column(name = "co_member_cover", precision = 19, scale = 2)
    private BigDecimal coMemberCover = BigDecimal.ZERO;
    /** Taken from the group fund to cover the rest of the shortfall (waterfall step 2). */
    @Column(name = "group_fund_cover", precision = 19, scale = 2)
    private BigDecimal groupFundCover = BigDecimal.ZERO;
    /** What stays unpaid after the waterfall: arrears on the member's loan. */
    @Column(precision = 19, scale = 2)
    private BigDecimal uncovered = BigDecimal.ZERO;
    @Column(name = "savings_due", precision = 19, scale = 2)
    private BigDecimal savingsDue = BigDecimal.ZERO;
    @Column(precision = 19, scale = 2)
    private BigDecimal saved = BigDecimal.ZERO;
    @Column(name = "group_fund", precision = 19, scale = 2)
    private BigDecimal groupFund = BigDecimal.ZERO;
    @Column(name = "social_fund", precision = 19, scale = 2)
    private BigDecimal socialFund = BigDecimal.ZERO;
    @Column(name = "social_payout", precision = 19, scale = 2)
    private BigDecimal socialPayout = BigDecimal.ZERO;
    @Column(precision = 19, scale = 2)
    private BigDecimal fine = BigDecimal.ZERO;
    /** VSLA: shares bought at this meeting. */
    @Column(name = "shares_bought")
    private Integer sharesBought = 0;
    /** VSLA: internal loan taken from and repaid to the group's box. */
    @Column(name = "vsla_loan_taken", precision = 19, scale = 2)
    private BigDecimal vslaLoanTaken = BigDecimal.ZERO;
    @Column(name = "vsla_loan_repaid", precision = 19, scale = 2)
    private BigDecimal vslaLoanRepaid = BigDecimal.ZERO;
}
