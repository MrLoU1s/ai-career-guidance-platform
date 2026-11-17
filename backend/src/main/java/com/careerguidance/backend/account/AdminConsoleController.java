package com.careerguidance.backend.account;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The administrator's console (Decision 154): the numbers for today, the switch for sign-up, the record of what administrators did, what
 * students needed that the platform lacked, and each account's token use. Administrator only (NFR-05). Everything but the switch is
 * read-only, and nothing returns anything a student wrote.
 */
@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMINISTRATOR')")
public class AdminConsoleController {

    private final AdminConsoleService console;
    private final AdminSettings settings;
    private final AdminAudit audit;

    public AdminConsoleController(AdminConsoleService console, AdminSettings settings, AdminAudit audit) {
        this.console = console;
        this.settings = settings;
        this.audit = audit;
    }

    public record SignUpRequest(@NotNull Boolean open) {
    }

    @GetMapping("/overview")
    public AdminConsoleService.Overview overview() {
        return console.overview();
    }

    /** Opens or closes sign-up now, without a restart. Recorded once when it changes, and not at all when it already was so. */
    @PutMapping("/settings/sign-up")
    @Transactional
    public AdminConsoleService.SignUp signUp(@Valid @RequestBody SignUpRequest request) {
        boolean wasOpen = settings.signUpOpen();
        settings.setSignUpOpen(request.open());
        if (wasOpen != request.open()) {
            audit.record(request.open() ? AdminAudit.SIGN_UP_RESUMED : AdminAudit.SIGN_UP_PAUSED, null, null);
        }
        return new AdminConsoleService.SignUp(settings.signUpOpen(), settings.signUpSetHere());
    }

    @GetMapping("/actions")
    public AdminConsoleService.ActionPage actions(@RequestParam(required = false) String action,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return console.actions(action, page, size);
    }

    @GetMapping("/gaps")
    public AdminConsoleService.Gaps gaps(@RequestParam(defaultValue = "7") int days) {
        return console.gaps(days);
    }

    @GetMapping("/usage")
    public AdminConsoleService.UsagePage usage(@RequestParam(defaultValue = "7") int days,
            @RequestParam(required = false) String use, @RequestParam(defaultValue = "all") String filter,
            @RequestParam(required = false) String q, @RequestParam(defaultValue = "today") String sort,
            @RequestParam(defaultValue = "desc") String dir, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return console.usage(days, use, filter, q, sort, "asc".equalsIgnoreCase(dir), page, size);
    }
}
