package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

@EnabledIfEnvironmentVariable(named = "FA_ACCESS_TEST_DB_URL", matches = ".+")
class AccessStorePostgresTest {
    @Test
    void isolatesCompaniesAndPreservesThemWhenAnAccountIsDeleted() {
        UUID administrator = UUID.randomUUID();
        var store = new IdentityConfiguration().accessStore(
                System.getenv("FA_ACCESS_TEST_DB_URL"),
                System.getenv("FA_ACCESS_TEST_DB_USER"),
                System.getenv("FA_ACCESS_TEST_DB_PASSWORD"),
                administrator, Optional.empty());
        var controller = new AccessController(store, mock(PasswordEncoder.class), mock(CompanyAudits.class),
                mock(CompanyCertificates.class), mock(AuditAutomation.class));
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        Authentication admin = principal(administrator);
        controller.addUser(admin, new AccessController.NewUser(first, "Operador A"));
        controller.addUser(admin, new AccessController.NewUser(second, "Operador B"));
        controller.addCompany(admin, new AccessController.NewCompany("11.222.333/0001-81", "Empresa A"));
        controller.addCompany(admin, new AccessController.NewCompany("04.252.011/0001-10", "Empresa B"));
        var companies = controller.companies(admin);
        UUID companyA = companies.getFirst().id();
        UUID companyB = companies.getLast().id();
        controller.grant(admin, first, companyA);
        controller.grant(admin, second, companyB);

        assertThat(controller.companies(principal(first))).extracting(AccessStore.Company::id).containsExactly(companyA);
        assertThat(controller.companies(principal(second))).extracting(AccessStore.Company::id).containsExactly(companyB);
        assertThatThrownBy(() -> controller.grant(principal(first), first, companyB))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> controller.deleteUser(admin, administrator))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        controller.deleteUser(admin, first);
        assertThatThrownBy(() -> controller.companies(principal(first)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThat(controller.companies(admin)).containsExactlyElementsOf(companies);
        assertThat(controller.directory(admin).grants()).containsExactly(new AccessStore.Grant(second, companyB));

        controller.grant(admin, second, companyA);
        assertThat(controller.companies(principal(second))).extracting(AccessStore.Company::id).containsExactly(companyA, companyB);
        controller.revoke(admin, second, companyA);
        assertThat(controller.companies(principal(second))).extracting(AccessStore.Company::id).containsExactly(companyB);
    }

    private static Authentication principal(UUID subject) {
        Authentication user = mock(Authentication.class);
        when(user.getName()).thenReturn(subject.toString());
        return user;
    }
}
