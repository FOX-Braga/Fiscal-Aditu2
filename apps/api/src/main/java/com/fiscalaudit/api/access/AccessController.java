package com.fiscalaudit.api.access;

import java.util.List;
import java.util.UUID;

import com.fiscalaudit.shared.Cnpj;
import com.fiscalaudit.shared.DomainValidationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@Profile("identity")
@RestController
@RequestMapping("/api/v1/access")
class AccessController {
    private final AccessStore store;

    AccessController(AccessStore store) {
        this.store = store;
    }

    @GetMapping("/session")
    Session session(@AuthenticationPrincipal OidcUser principal, CsrfToken csrf) {
        UUID id = subject(principal);
        boolean active = store.hasUser(id);
        return new Session(id, active, active && store.isAdministrator(id), csrf.getHeaderName(), csrf.getParameterName(), csrf.getToken());
    }

    @GetMapping("/companies")
    List<AccessStore.Company> companies(@AuthenticationPrincipal OidcUser principal) {
        return store.companies(activeUser(principal));
    }

    @GetMapping("/admin")
    Directory directory(@AuthenticationPrincipal OidcUser principal) {
        UUID admin = requireAdministrator(principal);
        return new Directory(store.users(), store.companies(admin), store.grants());
    }

    @PostMapping("/admin/users")
    @ResponseStatus(HttpStatus.CREATED)
    void addUser(@AuthenticationPrincipal OidcUser principal, @Valid @RequestBody NewUser user) {
        requireAdministrator(principal);
        if (!store.addUser(user.subject(), user.name().strip())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    @DeleteMapping("/admin/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteUser(@AuthenticationPrincipal OidcUser principal, @PathVariable UUID id) {
        requireAdministrator(principal);
        if (store.isAdministrator(id)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (!store.deleteUser(id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    @PostMapping("/admin/companies")
    @ResponseStatus(HttpStatus.CREATED)
    void addCompany(@AuthenticationPrincipal OidcUser principal, @Valid @RequestBody NewCompany company) {
        requireAdministrator(principal);
        String cnpj;
        try {
            cnpj = Cnpj.of(company.cnpj()).value();
        } catch (DomainValidationException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (!store.addCompany(cnpj, company.name().strip())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    @PutMapping("/admin/users/{user}/companies/{company}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void grant(@AuthenticationPrincipal OidcUser principal, @PathVariable UUID user, @PathVariable UUID company) {
        requireAdministrator(principal);
        try {
            store.grant(user, company);
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @DeleteMapping("/admin/users/{user}/companies/{company}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(@AuthenticationPrincipal OidcUser principal, @PathVariable UUID user, @PathVariable UUID company) {
        requireAdministrator(principal);
        store.revoke(user, company);
    }

    private UUID activeUser(OidcUser principal) {
        UUID id = subject(principal);
        if (!store.hasUser(id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return id;
    }

    private static UUID subject(OidcUser principal) {
        if (principal == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        UUID subject;
        try {
            subject = UUID.fromString(principal.getSubject());
            if (!subject.toString().equals(principal.getSubject())) throw new IllegalArgumentException();
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return subject;
    }

    private UUID requireAdministrator(OidcUser principal) {
        UUID subject = activeUser(principal);
        if (!store.isAdministrator(subject)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return subject;
    }

    record Session(UUID id, boolean active, boolean administrator, String csrfHeader, String csrfParameter, String csrfToken) {}
    record Directory(List<AccessStore.User> users, List<AccessStore.Company> companies, List<AccessStore.Grant> grants) {}
    record NewUser(@NotNull UUID subject, @NotBlank @Size(max = 120) String name) {}
    record NewCompany(@NotBlank @Size(max = 32) String cnpj, @NotBlank @Size(max = 160) String name) {}
}
