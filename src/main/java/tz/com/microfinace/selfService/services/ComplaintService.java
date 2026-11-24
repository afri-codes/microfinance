package tz.com.microfinace.selfService.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.selfService.entities.Complaint;
import tz.com.microfinace.selfService.repositories.ComplaintRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Staff side of customers' complaints and service requests (BP-42; SLA escalation and root cause come with BP-43). */
@Service
@RequiredArgsConstructor
public class ComplaintService {
    private final ComplaintRepository complaintRepository;

    @Transactional(readOnly = true)
    public List<Complaint> open(AuthContext ctx) {
        return complaintRepository.findByTenantIdAndStatusOrderByDueAt(tenant(ctx), Complaint.Status.OPEN);
    }

    @Transactional
    public Complaint resolve(UUID id, String response, AuthContext ctx) {
        Complaint c = complaintRepository.findByIdAndTenantId(id, tenant(ctx)).orElseThrow(() -> new AfriException("Complaint not found", ResponseEnum.NOT_FOUND));
        if (c.getStatus() == Complaint.Status.RESOLVED) throw new AfriException("The complaint is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (response == null || response.isBlank()) throw new AfriException("Record the response given to the customer", ResponseEnum.VALIDATION_ERROR);
        c.setStatus(Complaint.Status.RESOLVED);
        c.setResponse(response.trim());
        c.setResolvedBy(ctx.userId());
        c.setResolvedAt(LocalDateTime.now());
        return complaintRepository.save(c);
    }

    private static UUID tenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
