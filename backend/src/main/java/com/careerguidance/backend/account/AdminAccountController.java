package com.careerguidance.backend.account;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * FR-09 (UC-09): the administrator's account management, behind the administrator role (NFR-05). A student
 * token gets 403 and no token gets 401 from the same rules as every other role-specific endpoint.
 */
@RestController
@RequestMapping("/api/admin/accounts")
@PreAuthorize("hasRole('ADMINISTRATOR')")
public class AdminAccountController {

    private final AdminAccountService accounts;

    public AdminAccountController(AdminAccountService accounts) {
        this.accounts = accounts;
    }

    /**
     * FR-09 inputs for create. There is deliberately no role and no password here: the account is a student, and
     * the student chooses the password through the emailed link. An unrecognised field is ignored, never read.
     */
    public record CreateAccountRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotNull(message = "must be confirmed") @AssertTrue(message = "must be confirmed") Boolean consentConfirmed) {

        public CreateAccountRequest {
            email = email == null ? null : email.strip();
        }
    }

    @GetMapping
    public AdminAccountService.AccountList list() {
        return accounts.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AdminAccountService.AccountView create(@Valid @RequestBody CreateAccountRequest request) {
        return accounts.create(request.email());
    }

    @PostMapping("/{id}/deactivate")
    public AdminAccountService.AccountView deactivate(@PathVariable long id) {
        return accounts.deactivate(id);
    }

    @PostMapping("/{id}/reactivate")
    public AdminAccountService.AccountView reactivate(@PathVariable long id) {
        return accounts.reactivate(id);
    }
}
