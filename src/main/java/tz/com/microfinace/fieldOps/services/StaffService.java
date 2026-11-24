package tz.com.microfinace.fieldOps.services;

import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.dto.*;

import java.util.List;
import java.util.UUID;

/** Staff placement: which unit each user works at, transfers between units and portfolio handover (BP-03). */
public interface StaffService {

    List<StaffProfileResponse> getStaff(UUID orgUnitId, AuthContext ctx);

    /** Includes the transfer history. */
    StaffProfileResponse getStaffProfile(UUID profileId, AuthContext ctx);

    StaffProfileResponse createStaffProfile(StaffProfileRequest request, AuthContext ctx);

    /** Deactivation is refused while the officer still has customers; hand them over first. */
    StaffProfileResponse updateStaffProfile(UUID profileId, StaffUpdateRequest request, AuthContext ctx);

    /** Moves the staff member, hands their customers to the successor and ends their field assignments. */
    StaffProfileResponse transferStaff(UUID profileId, StaffTransferRequest request, AuthContext ctx);

    /** Moves every open customer of one officer to another; returns how many moved. */
    int transferPortfolio(PortfolioTransferRequest request, AuthContext ctx);
}
