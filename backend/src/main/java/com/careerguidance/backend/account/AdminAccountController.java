package com.careerguidance.backend.account;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * FR-09 (UC-09): the administrator's account management, behind the administrator role (NFR-05). A student
 * token gets 403 and no token gets 401 from the same rules as every other role-specific endpoint.
 *
 * <p>There is no endpoint that creates an account (Decision 154): a student makes their own, and agrees to the consent statement
 * themselves, which an account made on an administrator's say-so could not honestly record.
 */
@RestController
@RequestMapping("/api/admin/accounts")
@PreAuthorize("hasRole('ADMINISTRATOR')")
public class AdminAccountController {

    private final AdminAccountService accounts;

    public AdminAccountController(AdminAccountService accounts) {
        this.accounts = accounts;
    }

    /** The reason for a deactivation, one of {@link AdminAudit#REASONS}; it is kept in the administrator's record. */
    public record DeactivateRequest(String reason) {
    }

    /**
     * @param q part of an address to find, or empty for everyone
     * @param state {@code all}, {@code active}, {@code deactivated} or {@code waiting} (no password chosen yet)
     * @param page from 0
     */
    @GetMapping
    public AdminAccountService.AccountList list(@RequestParam(required = false) String q,
            @RequestParam(defaultValue = "all") String state, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return accounts.list(q, state, page, size);
    }

    @PostMapping("/{id}/deactivate")
    public AdminAccountService.AccountView deactivate(@PathVariable long id,
            @RequestBody(required = false) DeactivateRequest request) {
        return accounts.deactivate(id, request == null ? null : request.reason());
    }

    @PostMapping("/{id}/reactivate")
    public AdminAccountService.AccountView reactivate(@PathVariable long id) {
        return accounts.reactivate(id);
    }
}
