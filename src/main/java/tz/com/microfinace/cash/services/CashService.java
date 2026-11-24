package tz.com.microfinace.cash.services;

import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cash.dto.*;
import tz.com.microfinace.cash.entities.SessionStatus;

import java.util.List;
import java.util.UUID;

/** Tills and vaults (BP-33, FR-FIN-01). Every vault movement is confirmed by a second person. */
public interface CashService {

    CashSettingsDto getSettings(AuthContext ctx);

    CashSettingsDto updateSettings(CashSettingsDto request, AuthContext ctx);

    List<VaultResponse> getVaults(AuthContext ctx);

    VaultResponse createVault(VaultRequest request, AuthContext ctx);

    /** Maker step: cash from the vault to the bank (BANK_DEPOSIT) or from the bank to the vault (BANK_WITHDRAWAL). */
    MovementResponse requestBankMovement(UUID vaultId, boolean toBank, AmountRequest request, AuthContext ctx);

    /** Maker step: cash to another branch's vault. */
    MovementResponse requestTransfer(UUID vaultId, TransferRequest request, AuthContext ctx);

    List<MovementResponse> getPendingMovements(AuthContext ctx);

    /** Second person confirms a float, return, bank movement or transfer dispatch; balances and ledger change now. */
    MovementResponse confirmMovement(UUID movementId, AuthContext ctx);

    /** The receiving branch confirms a transfer arrived. */
    MovementResponse receiveTransfer(UUID movementId, AuthContext ctx);

    MovementResponse rejectMovement(UUID movementId, String comment, AuthContext ctx);

    CountResponse countVault(UUID vaultId, CountRequest request, AuthContext ctx);

    List<TillResponse> getTills(AuthContext ctx);

    TillResponse createTill(TillRequest request, AuthContext ctx);

    TillResponse updateTill(UUID tillId, TillUpdateRequest request, AuthContext ctx);

    TillResponse deactivateTill(UUID tillId, AuthContext ctx);

    /** The till's teller starts the day; the till starts empty and takes float from the vault. */
    SessionResponse openSession(UUID tillId, AuthContext ctx);

    List<SessionResponse> getSessions(SessionStatus status, AuthContext ctx);

    SessionResponse getSession(UUID sessionId, AuthContext ctx);

    MovementResponse requestFloat(UUID sessionId, AmountRequest request, AuthContext ctx);

    MovementResponse returnCash(UUID sessionId, AmountRequest request, AuthContext ctx);

    /** The teller's closing count by denomination; the session waits for a supervisor. */
    SessionResponse submitCount(UUID sessionId, CountRequest request, AuthContext ctx);

    /** Supervisor: shortage to the teller receivable, overage to suspense, counted cash back to the vault. */
    SessionResponse approveClose(UUID sessionId, String comment, AuthContext ctx);

    /** Supervisor sends the count back; the session reopens for a recount. */
    SessionResponse rejectCount(UUID sessionId, String comment, AuthContext ctx);

    /** A count by someone other than the teller at any time; recorded with its variance, nothing posted. */
    CountResponse surpriseCount(UUID sessionId, CountRequest request, AuthContext ctx);

    List<CountResponse> investigations(AuthContext ctx);

    CountResponse resolveInvestigation(UUID countId, String finding, AuthContext ctx);

    CashPosition position(UUID branchId, AuthContext ctx);
}
