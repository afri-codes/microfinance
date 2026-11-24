package tz.com.microfinace.fieldOps.services;

import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.dto.CommitteeRequest;
import tz.com.microfinace.fieldOps.dto.CommitteeResponse;

import java.util.List;
import java.util.UUID;

/** Credit committees that approve loans above an officer's limit (BP-03: committee set up per branch or region). */
public interface CommitteeService {

    List<CommitteeResponse> getCommittees(AuthContext ctx);

    CommitteeResponse getCommittee(UUID committeeId, AuthContext ctx);

    CommitteeResponse createCommittee(CommitteeRequest request, AuthContext ctx);

    /** Replaces name, type, quorum and members. */
    CommitteeResponse updateCommittee(UUID committeeId, CommitteeRequest request, AuthContext ctx);

    CommitteeResponse deactivateCommittee(UUID committeeId, AuthContext ctx);
}
