package tz.com.microfinace.accounting.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.entities.Book;
import tz.com.microfinace.accounting.entities.BookSettings;
import tz.com.microfinace.accounting.repositories.BookSettingsRepository;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

import static tz.com.microfinace.accounting.services.ChartServiceImpl.requireTenant;

/** The local GAAP basis (BP-56 step 1): read by every local GAAP report, changed by one person and approved by another. */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookSettingsService {
    private final BookSettingsRepository repository;

    public record Change(Book localGaapBasis, String localGaapName, String reason) {
    }

    /** The journals a report in the book reads, with local GAAP on this institution's basis. */
    @Transactional(readOnly = true)
    public Set<Book> view(UUID tenantId, Book book) {
        return Book.view(book, book == Book.LOCAL_GAAP ? basis(tenantId) : Book.IFRS);
    }

    @Transactional(readOnly = true)
    public Book basis(UUID tenantId) {
        return repository.findByTenantId(tenantId).map(BookSettings::getLocalGaapBasis).orElse(Book.IFRS);
    }

    @Transactional(readOnly = true)
    public BookSettings get(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return repository.findByTenantId(tenantId).orElseGet(() -> defaults(tenantId));
    }

    @Transactional
    public BookSettings request(Change c, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (c == null || c.localGaapBasis() == null || c.reason() == null || c.reason().isBlank()) {
            throw new AfriException("Give the basis (IFRS or REGULATORY) and the reason", ResponseEnum.VALIDATION_ERROR);
        }
        if (c.localGaapBasis() != Book.IFRS && c.localGaapBasis() != Book.REGULATORY) {
            throw new AfriException("Local GAAP is built on IFRS or on the regulatory book", ResponseEnum.VALIDATION_ERROR);
        }
        BookSettings s = repository.findByTenantId(tenantId).orElseGet(() -> defaults(tenantId));
        if (s.getPendingBasis() != null) throw new AfriException("A change is already waiting for approval", ResponseEnum.VALIDATION_ERROR);
        s.setPendingBasis(c.localGaapBasis());
        s.setPendingName(c.localGaapName() == null || c.localGaapName().isBlank() ? s.getLocalGaapName() : c.localGaapName().trim());
        s.setPendingReason(c.reason().trim());
        s.setRequestedBy(ctx.userId());
        s.setRequestedAt(LocalDateTime.now());
        return repository.save(s);
    }

    @Transactional
    public BookSettings decide(boolean approve, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        BookSettings s = repository.findByTenantId(tenantId).filter(x -> x.getPendingBasis() != null)
                .orElseThrow(() -> new AfriException("No change is waiting", ResponseEnum.NOT_FOUND));
        AccessChangeRequest.requireDifferent(s.getRequestedBy(), ctx.userId());
        if (approve) {
            log.info("Local GAAP of tenant {}: {} ({}) -> {} ({}), requested by {} approved by {}: {}", tenantId, s.getLocalGaapBasis(), s.getLocalGaapName(),
                    s.getPendingBasis(), s.getPendingName(), s.getRequestedBy(), ctx.userId(), s.getPendingReason());
            s.setLocalGaapBasis(s.getPendingBasis());
            s.setLocalGaapName(s.getPendingName());
            s.setApprovedBy(ctx.userId());
            s.setApprovedAt(LocalDateTime.now());
        }
        s.setPendingBasis(null);
        s.setPendingName(null);
        s.setPendingReason(null);
        return repository.save(s);
    }

    private static BookSettings defaults(UUID tenantId) {
        BookSettings s = new BookSettings();
        s.setTenantId(tenantId);
        return s;
    }
}
