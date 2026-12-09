package com.fiscalaudit.api.access;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.time.YearMonth;
import java.time.ZoneId;

import com.fiscalaudit.shared.Cnpj;
import com.fiscalaudit.shared.DomainValidationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MultipartFile;

@Profile("identity")
@RestController
@RequestMapping("/api/v1/access")
class AccessController {
    private final AccessStore store;
    private final PasswordEncoder passwords;
    private final CompanyAudits audits;
    private static final org.slf4j.Logger CERT_LOG = org.slf4j.LoggerFactory.getLogger("fiscal-audit.certificados");
    private final CompanyCertificates certificates;

    AccessController(AccessStore store, PasswordEncoder passwords, CompanyAudits audits, CompanyCertificates certificates) {
        this.store = store;
        this.passwords = passwords;
        this.audits = audits;
        this.certificates = certificates;
    }

    @GetMapping("/session")
    Session session(Authentication principal, CsrfToken csrf) {
        UUID id = subject(principal);
        boolean active = store.hasUser(id);
        String userName = switch (principal.getPrincipal()) {
            case OidcUser user -> user.getPreferredUsername();
            case LocalAccount user -> user.loginName();
            default -> null;
        };
        return new Session(id, active, active && store.isAdministrator(id),
                userName == null ? "Usuário" : userName, csrf.getHeaderName(), csrf.getParameterName(), csrf.getToken());
    }

    @GetMapping("/login")
    LoginForm loginForm(CsrfToken csrf) {
        return new LoginForm(csrf.getParameterName(), csrf.getToken());
    }

    @GetMapping("/companies")
    List<AccessStore.Company> companies(Authentication principal) {
        return store.companies(activeUser(principal));
    }

    /** Certificados A1 do escritório (PJ e PF), usados por procuração em todas as empresas. */
    @GetMapping("/admin/certificates")
    CompanyCertificates.OfficeState officeCertificates(Authentication principal) {
        requireAdministrator(principal);
        return certificates.office();
    }

    @PutMapping(value = "/admin/certificates/{slot}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    org.springframework.http.ResponseEntity<?> saveOfficeCertificate(Authentication principal, @PathVariable String slot,
            @RequestParam("file") MultipartFile file, @RequestParam("password") String password,
            @RequestParam(value = "renewal", required = false) MultipartFile renewal) {
        requireAdministrator(principal);
        try {
            return org.springframework.http.ResponseEntity.ok(certificates.save(CompanyCertificates.slot(slot), file, password, renewal));
        } catch (ResponseStatusException error) {
            // Motivo da recusa do arquivo (vencido, senha, sem chave). Nunca contém a senha nem o conteúdo.
            if (error.getStatusCode().value() != 400 || error.getReason() == null) throw error;
            CERT_LOG.info("Certificado do escritório ({}) recusado: {}", slot, error.getReason());
            return org.springframework.http.ResponseEntity.badRequest().body(java.util.Map.of("motivo", error.getReason()));
        }
    }

    @GetMapping("/companies/{id}/audit")
    CompanyAudits.State companyAudit(Authentication principal, @PathVariable UUID id) {
        company(principal, id);
        return audits.state(id);
    }

    @GetMapping("/companies/{id}/audits")
    List<CompanyAudits.Run> companyAuditHistory(Authentication principal, @PathVariable UUID id) {
        company(principal, id);
        return audits.history(id);
    }

    @GetMapping("/companies/{id}/audits/{run}")
    tools.jackson.databind.JsonNode companyAuditDetail(Authentication principal, @PathVariable UUID id, @PathVariable UUID run) {
        company(principal, id);
        return audits.detail(id, run);
    }

    @GetMapping(value = "/companies/{id}/audits/{run}/relatorio.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    org.springframework.http.ResponseEntity<byte[]> companyAuditPdf(Authentication principal, @PathVariable UUID id, @PathVariable UUID run) {
        var company = company(principal, id);
        byte[] pdf = audits.pdf(company, run);
        String file = "auditoria-nfse-" + company.cnpj() + "-" + run.toString().substring(0, 8) + ".pdf";
        return org.springframework.http.ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        org.springframework.http.ContentDisposition.attachment().filename(file).build().toString())
                .header(org.springframework.http.HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.APPLICATION_PDF).body(pdf);
    }

    @PostMapping("/companies/{id}/audit")
    @ResponseStatus(HttpStatus.ACCEPTED)
    CompanyAudits.Run startCompanyAudit(Authentication principal, @PathVariable UUID id, @Valid @RequestBody AuditRequest request) {
        var company = company(principal, id);
        var month = YearMonth.parse(request.month());
        if (month.isAfter(YearMonth.now(ZoneId.of("America/Sao_Paulo")))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return audits.start(company, month);
    }

    private AccessStore.Company company(Authentication principal, UUID id) {
        return companies(principal).stream().filter(item -> item.id().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping("/admin")
    Directory directory(Authentication principal) {
        UUID admin = requireAdministrator(principal);
        return new Directory(store.users(), store.companies(admin), store.grants());
    }

    @PostMapping("/admin/users")
    @ResponseStatus(HttpStatus.CREATED)
    void addUser(Authentication principal, @Valid @RequestBody NewUser user) {
        requireAdministrator(principal);
        if (!store.addUser(user.subject(), user.name().strip())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    @PostMapping("/admin/credentials")
    @ResponseStatus(HttpStatus.CREATED)
    void createCredential(Authentication principal, @Valid @RequestBody NewCredential credential) {
        requireAdministrator(principal);
        try {
            store.addCredential(credential.name().strip(), credential.username().toLowerCase(Locale.ROOT),
                    passwords.encode(credential.password()));
        } catch (org.springframework.dao.DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    @DeleteMapping("/admin/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteUser(Authentication principal, @PathVariable UUID id) {
        requireAdministrator(principal);
        if (store.isAdministrator(id)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (!store.deleteUser(id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    @PostMapping("/admin/companies")
    @ResponseStatus(HttpStatus.CREATED)
    void addCompany(Authentication principal, @Valid @RequestBody NewCompany company) {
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
    void grant(Authentication principal, @PathVariable UUID user, @PathVariable UUID company) {
        requireAdministrator(principal);
        try {
            store.grant(user, company);
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @DeleteMapping("/admin/users/{user}/companies/{company}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(Authentication principal, @PathVariable UUID user, @PathVariable UUID company) {
        requireAdministrator(principal);
        store.revoke(user, company);
    }

    private UUID activeUser(Authentication principal) {
        UUID id = subject(principal);
        if (!store.hasUser(id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return id;
    }

    private static UUID subject(Authentication principal) {
        if (principal == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        UUID subject;
        try {
            String value = principal.getPrincipal() instanceof OidcUser user ? user.getSubject() : principal.getName();
            subject = UUID.fromString(value);
            if (!subject.toString().equals(value)) throw new IllegalArgumentException();
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return subject;
    }

    private UUID requireAdministrator(Authentication principal) {
        UUID subject = activeUser(principal);
        if (!store.isAdministrator(subject)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return subject;
    }

    record Session(UUID id, boolean active, boolean administrator, String userName, String csrfHeader, String csrfParameter, String csrfToken) {}
    record LoginForm(String csrfParameter, String csrfToken) {}
    record AuditRequest(@NotBlank @Pattern(regexp = "[1-9][0-9]{3}-(0[1-9]|1[0-2])") String month) {}
    record Directory(List<AccessStore.User> users, List<AccessStore.Company> companies, List<AccessStore.Grant> grants) {}
    record NewUser(@NotNull UUID subject, @NotBlank @Size(max = 120) String name) {}
    record NewCredential(@NotBlank @Pattern(regexp = "[a-zA-Z0-9._-]{3,64}") String username,
                         @NotBlank @Size(max = 120) String name,
                         @NotBlank @Size(min = 12, max = 128) String password) {}
    record NewCompany(@NotBlank @Size(max = 32) String cnpj, @NotBlank @Size(max = 160) String name) {}
}
