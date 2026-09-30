package com.careerguidance.backend.account;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * FR-10 (UC-10): the administrator's deletion of personal data, behind the administrator role (NFR-05). The
 * address is sent in a request body and the student is then named by id, because a URL carrying an address
 * would put personal data in the proxy's access log (Decision 55, A8).
 */
@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMINISTRATOR')")
public class AdminPersonalDataController {

    private final AdminPersonalDataService personalData;

    public AdminPersonalDataController(AdminPersonalDataService personalData) {
        this.personalData = personalData;
    }

    public record LookupRequest(@NotBlank @Email @Size(max = 254) String email) {

        public LookupRequest {
            email = email == null ? null : email.strip();
        }
    }

    /** {@code expectedCount} is the number of student accounts the administrator was shown (A9). */
    public record PurgeRequest(@NotNull @Min(0) Long expectedCount) {
    }

    @PostMapping("/personal-data/lookup")
    public AdminPersonalDataService.LookupView lookup(@Valid @RequestBody LookupRequest request) {
        return personalData.lookup(request.email());
    }

    @DeleteMapping("/students/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteStudent(@PathVariable long id) {
        personalData.deleteStudent(id);
    }

    @PostMapping("/students/purge")
    public AdminPersonalDataService.PurgeResult purge(@Valid @RequestBody PurgeRequest request) {
        return personalData.purgeStudents(request.expectedCount());
    }
}
