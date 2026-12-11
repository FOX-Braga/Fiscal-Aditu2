package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.OidcLoginRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Segurança HTTP do perfil {@code identity}, sem Keycloak nem banco: o provedor OIDC usa endpoints
 * fictícios e o repositório de acesso é substituído por um mock. Cobre login com PKCE, 401 sem
 * sessão, CSRF, separação entre administrador e operador e isolamento por empresa.
 */
@SpringBootTest(properties = {
        "FA_ACCESS_ORIGIN=http://127.0.0.1:5174",
        "FA_OIDC_CLIENT_SECRET=segredo-de-teste",
        "FA_OIDC_ISSUER=http://idp.test/realms/fiscal-audit",
})
@AutoConfigureMockMvc
@ActiveProfiles("identity")
class IdentitySecurityTest {

    private static final UUID ADMIN = UUID.fromString("5db0ef08-597a-4063-9a58-1c4dc44b023c");
    private static final UUID OPERATOR = UUID.fromString("ae3b40fb-b096-49be-9b1b-bdc106ae8e55");
    private static final UUID STRANGER = UUID.fromString("0f0f0f0f-0000-4000-8000-000000000001");
    private static final AccessStore.Company COMPANY_A =
            new AccessStore.Company(UUID.fromString("65443e9b-1de7-44f9-9e3f-64af5d60edd1"), "11222333000181", "Empresa A (teste)");

    /**
     * Registro do cliente equivalente ao que a descoberta OIDC do Keycloak produziria. Com este bean,
     * a autoconfiguração não consulta o emissor, e o teste não depende de rede.
     */
    @TestConfiguration
    static class OfflineProvider {
        @Bean
        ClientRegistrationRepository clientRegistrationRepository() {
            return new InMemoryClientRegistrationRepository(ClientRegistration.withRegistrationId("keycloak")
                    .clientId("fiscal-audit-bff")
                    .clientSecret("segredo-de-teste")
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("http://127.0.0.1:5174/login/oauth2/code/keycloak")
                    .scope("openid", "profile")
                    .issuerUri("http://idp.test/realms/fiscal-audit")
                    .authorizationUri("http://idp.test/auth")
                    .tokenUri("http://idp.test/token")
                    .jwkSetUri("http://idp.test/certs")
                    .userNameAttributeName("sub")
                    .build());
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private PasswordEncoder passwords;

    @MockitoBean
    private AccessStore store;

    @MockitoBean
    private CompanyAudits audits;

    @MockitoBean
    private CompanyCertificates certificates;

    @MockitoBean
    private AuditAutomation automation;

    @BeforeEach
    void cadastro() {
        when(store.hasUser(ADMIN)).thenReturn(true);
        when(store.hasUser(OPERATOR)).thenReturn(true);
        when(store.hasUser(STRANGER)).thenReturn(false);
        when(store.isAdministrator(ADMIN)).thenReturn(true);
        when(store.companies(OPERATOR)).thenReturn(List.of(COMPANY_A));
        when(store.addCompany(anyString(), anyString())).thenReturn(true);
    }

    @Test
    void automacaoDaCarteiraESomenteDoAdministradorEExigeCsrf() throws Exception {
        String agenda = """
                {"enabled":true,"intervalDays":7,"runTime":"06:00","startDate":null,"monthOffset":1,"papel":"AMBAS","base":"COMPETENCIA"}""";
        UUID batch = UUID.randomUUID();
        when(automation.state()).thenReturn(new AuditAutomation.State(false, AutomationSchedule.defaults(), null, null, false,
                null, List.of(), List.of()));
        when(automation.saveSchedule(any(), any())).thenReturn(AutomationSchedule.defaults());
        when(automation.runNow(any(), anyString(), anyString(), any())).thenReturn(batch);

        mvc.perform(get("/api/v1/access/admin/automation")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/access/admin/automation").with(as(OPERATOR))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/access/admin/automation").with(as(STRANGER))).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/access/admin/automation/schedule").with(as(OPERATOR)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(agenda)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/access/admin/automation/run").with(as(OPERATOR)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"month\":\"2026-11\"}")).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/access/admin/automation/schedule").with(as(ADMIN))
                .contentType(MediaType.APPLICATION_JSON).content(agenda)).andExpect(status().isForbidden());
        verify(automation, never()).saveSchedule(any(), any());
        verify(automation, never()).runNow(any(), anyString(), anyString(), any());

        mvc.perform(get("/api/v1/access/admin/automation").with(as(ADMIN)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.schedule.intervalDays").value(7));
        mvc.perform(put("/api/v1/access/admin/automation/schedule").with(as(ADMIN)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(agenda)).andExpect(status().isOk());
        verify(automation).saveSchedule(argThat(r -> r.enabled() && r.intervalDays() == 7 && "06:00".equals(r.runTime())), eq(ADMIN));
        mvc.perform(put("/api/v1/access/admin/automation/schedule").with(as(ADMIN)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(agenda.replace("\"intervalDays\":7", "\"intervalDays\":0")))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/access/admin/automation/schedule").with(as(ADMIN)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(agenda.replace("06:00", "25:00")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/access/admin/automation/run").with(as(ADMIN)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"month\":\"2026-11\"}"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.id").value(batch.toString()));
        verify(automation).runNow(YearMonth.of(2026, 11), "AMBAS", "COMPETENCIA", ADMIN);
        mvc.perform(post("/api/v1/access/admin/automation/batches/" + batch + "/cancel").with(as(ADMIN)).with(csrf()))
                .andExpect(status().isConflict());
    }

    private static OidcLoginRequestPostProcessor as(UUID subject) {
        return oidcLogin().idToken(token -> token.subject(subject.toString()));
    }

    @Test
    void semSessaoAApiRespondeNaoAutenticadoEmVezDeRedirecionar() throws Exception {
        mvc.perform(get("/api/v1/access/session")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/access/companies")).andExpect(status().isUnauthorized());
    }

    @Test
    void loginLocalAbreSessaoDeOperadorComCsrf() throws Exception {
        String password = "senha-sintetica-de-teste";
        when(store.credential("operador")).thenReturn(Optional.of(
                new AccessStore.Credential(OPERATOR, "operador", passwords.encode(password))));
        mvc.perform(get("/api/v1/access/login")).andExpect(status().isOk())
                .andExpect(jsonPath("$.csrfToken").isNotEmpty());
        mvc.perform(post("/api/v1/access/login").param("username", "operador").param("password", password))
                .andExpect(status().isForbidden());
        var login = mvc.perform(post("/api/v1/access/login").with(csrf())
                        .param("username", "Operador").param("password", password))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(login.getResponse().getRedirectedUrl()).isEqualTo("http://127.0.0.1:5174/");
        mvc.perform(get("/api/v1/access/session").session((MockHttpSession) login.getRequest().getSession(false)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(OPERATOR.toString()))
                .andExpect(jsonPath("$.userName").value("operador"))
                .andExpect(jsonPath("$.administrator").value(false));
    }

    @Test
    void inicioDoLoginRedirecionaAoKeycloakComPkceS256EState() throws Exception {
        String location = mvc.perform(get("/oauth2/authorization/keycloak"))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        assertThat(location).startsWith("http://idp.test/auth");
        var query = UriComponentsBuilder.fromUri(URI.create(location)).build().getQueryParams();
        assertThat(query.getFirst("code_challenge_method")).isEqualTo("S256");
        assertThat(query.getFirst("code_challenge")).isNotBlank();
        assertThat(query.getFirst("state")).isNotBlank();
        assertThat(query.getFirst("response_type")).isEqualTo("code");
        assertThat(query.getFirst("redirect_uri")).isEqualTo("http://127.0.0.1:5174/login/oauth2/code/keycloak");
        assertThat(query.getFirst("scope")).contains("openid");
    }

    @Test
    void sessaoDoAdministradorTrazPapelETokenCsrf() throws Exception {
        mvc.perform(get("/api/v1/access/session").with(as(ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ADMIN.toString()))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.administrator").value(true))
                .andExpect(jsonPath("$.csrfToken").isNotEmpty());
    }

    @Test
    void usuarioSemCadastroNoFiscalAuditFicaInativoENaoVeEmpresas() throws Exception {
        mvc.perform(get("/api/v1/access/session").with(as(STRANGER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.administrator").value(false));
        mvc.perform(get("/api/v1/access/companies").with(as(STRANGER))).andExpect(status().isForbidden());
        verify(store, never()).companies(STRANGER);
    }

    @Test
    void identificadorQueNaoEUuidCanonicoERecusado() throws Exception {
        mvc.perform(get("/api/v1/access/session").with(oidcLogin().idToken(t -> t.subject("admin"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void visaoGeralTrazSomenteEmpresasVinculadasComAUltimaAuditoria() throws Exception {
        UUID older = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
        UUID newer = UUID.fromString("00000000-0000-4000-8000-0000000000a2");
        when(audits.history(COMPANY_A.id())).thenReturn(List.of(
                new CompanyAudits.Run(newer, "2026-10", "CONCLUIDA", null, "2026-12-10T12:00:00Z", "2026-12-10T12:02:00Z", null),
                new CompanyAudits.Run(older, "2026-09", "INCONCLUSIVA", null, "2026-12-09T12:00:00Z", "2026-12-09T12:02:00Z", "ADN")));

        mvc.perform(get("/api/v1/access/overview").with(as(OPERATOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.companies.length()").value(1))
                .andExpect(jsonPath("$.companies[0].cnpj").value("11222333000181"))
                .andExpect(jsonPath("$.companies[0].latest.id").value(newer.toString()))
                .andExpect(jsonPath("$.companies[0].audits").value(2))
                .andExpect(jsonPath("$.recent[0].run.id").value(newer.toString()))
                .andExpect(jsonPath("$.recent[1].companyId").value(COMPANY_A.id().toString()));
        mvc.perform(get("/api/v1/access/overview").with(as(STRANGER))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/access/overview")).andExpect(status().isUnauthorized());
        verify(audits, never()).history(argThat(id -> !id.equals(COMPANY_A.id())));
    }

    @Test
    void operadorVeSomenteAsEmpresasVinculadas() throws Exception {
        mvc.perform(get("/api/v1/access/companies").with(as(OPERATOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].cnpj").value("11222333000181"));
    }

    @Test
    void auditoriaExigeVinculoComEmpresaETokenCsrf() throws Exception {
        String url = "/api/v1/access/companies/" + COMPANY_A.id() + "/audit";
        String body = "{\"month\":\"2025-10\"}";
        mvc.perform(post(url).with(as(OPERATOR)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/access/companies/" + UUID.randomUUID() + "/audit")
                        .with(as(OPERATOR)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
        verify(audits, never()).start(any(), any(), any(), any());
        mvc.perform(post(url).with(as(OPERATOR)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"month\":\"2025-10\",\"papel\":\"VENDAS\"}"))
                .andExpect(status().isBadRequest());
        when(audits.start(COMPANY_A, YearMonth.of(2025, 10), java.util.List.of("EMITIDAS", "RECEBIDAS"), "EMISSAO"))
                .thenReturn(new CompanyAudits.Run(UUID.randomUUID(), "2025-10", "EM_EXECUCAO", null, "2025-11-01T00:00:00Z",
                        null, null, "EMITIDAS", "EMISSAO"));
        mvc.perform(post(url).with(as(OPERATOR)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"month\":\"2025-10\",\"papel\":\"AMBAS\",\"base\":\"EMISSAO\"}"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.papel").value("EMITIDAS"));
        when(audits.start(COMPANY_A, YearMonth.of(2025, 10), java.util.List.of("EMITIDAS"), "COMPETENCIA"))
                .thenReturn(new CompanyAudits.Run(UUID.randomUUID(), "2025-10", "EM_EXECUCAO", null, "2025-11-01T00:00:00Z", null, null));
        mvc.perform(post(url).with(as(OPERATOR)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("EM_EXECUCAO"));
    }

    @Test
    void auditoriaCombinadaSemWorkerDeNfeNaoIniciaANfseSozinha() throws Exception {
        String url = "/api/v1/access/companies/" + COMPANY_A.id() + "/audit";
        mvc.perform(post(url).with(as(OPERATOR)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"month\":\"2025-10\",\"modelos\":\"AMBOS\"}"))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(post(url).with(as(OPERATOR)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"month\":\"2025-10\",\"modelos\":\"NFCE\"}"))
                .andExpect(status().isBadRequest());
        verify(audits, never()).start(any(), any(), any(), any());
    }

    @Test
    void pesquisaDeNfeExigeVinculoComEmpresaETokenCsrf() throws Exception {
        String url = "/api/v1/access/companies/" + COMPANY_A.id() + "/nfe";
        String body = "{\"month\":\"2025-10\",\"papel\":\"AMBAS\"}";
        mvc.perform(post(url).with(as(OPERATOR)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        String other = "/api/v1/access/companies/" + UUID.randomUUID();
        mvc.perform(post(other + "/nfe").with(as(OPERATOR)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
        mvc.perform(get(other + "/nfe").with(as(OPERATOR))).andExpect(status().isNotFound());
        mvc.perform(get(other + "/nfe/execucoes").with(as(OPERATOR))).andExpect(status().isNotFound());
        mvc.perform(get(other + "/nfe/execucoes/" + UUID.randomUUID()).with(as(OPERATOR))).andExpect(status().isNotFound());
        mvc.perform(get(url).with(as(STRANGER))).andExpect(status().isForbidden());
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(post(url).with(as(OPERATOR)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"month\":\"2025-10\",\"papel\":\"VENDAS\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url).with(as(OPERATOR)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"month\":\"2999-01\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void somenteAdministradorComCsrfPodeCadastrarCertificado() throws Exception {
        String url = "/api/v1/access/admin/certificates/pj";
        mvc.perform(get("/api/v1/access/admin/certificates").with(as(OPERATOR))).andExpect(status().isForbidden());
        var file = new MockMultipartFile("file", "fixture.pfx", "application/x-pkcs12", new byte[] { 1 });
        mvc.perform(multipart(HttpMethod.PUT, url).file(file).param("password", "synthetic").with(as(OPERATOR)).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(multipart(HttpMethod.PUT, url).file(file).param("password", "synthetic").with(as(ADMIN)))
                .andExpect(status().isForbidden());
        verify(certificates, never()).save(anyString(), any(), any());
    }

    @Test
    void operadorNaoAcessaNenhumaOperacaoAdministrativa() throws Exception {
        mvc.perform(get("/api/v1/access/admin").with(as(OPERATOR))).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/access/admin/users/{u}/companies/{c}", OPERATOR, COMPANY_A.id()).with(as(OPERATOR)).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/access/admin/companies").with(as(OPERATOR)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"cnpj\":\"11222333000181\",\"name\":\"X\"}"))
                .andExpect(status().isForbidden());
        verify(store, never()).grant(any(), any());
        verify(store, never()).addCompany(anyString(), anyString());
    }

    @Test
    void escritaSemTokenCsrfERecusadaMesmoParaOAdministrador() throws Exception {
        mvc.perform(post("/api/v1/access/admin/companies").with(as(ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"cnpj\":\"11222333000181\",\"name\":\"Empresa\"}"))
                .andExpect(status().isForbidden());
        verify(store, never()).addCompany(anyString(), anyString());
    }

    @Test
    void administradorCadastraEmpresaComCnpjNormalizado() throws Exception {
        mvc.perform(post("/api/v1/access/admin/companies").with(as(ADMIN)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"cnpj\":\"11.222.333/0001-81\",\"name\":\"  Empresa A  \"}"))
                .andExpect(status().isCreated());
        verify(store).addCompany("11222333000181", "Empresa A");
    }

    @Test
    void cnpjComDigitoVerificadorErradoERecusado() throws Exception {
        mvc.perform(post("/api/v1/access/admin/companies").with(as(ADMIN)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"cnpj\":\"11.222.333/0001-82\",\"name\":\"Empresa\"}"))
                .andExpect(status().isBadRequest());
        verify(store, never()).addCompany(anyString(), anyString());
    }

    @Test
    void administradorNaoPodeRemoverASiMesmo() throws Exception {
        mvc.perform(delete("/api/v1/access/admin/users/{id}", ADMIN).with(as(ADMIN)).with(csrf()))
                .andExpect(status().isConflict());
        verify(store, never()).deleteUser(any());
    }

    @Test
    void rotasForaDoModuloDeAcessoContinuamNegadasMesmoAutenticado() throws Exception {
        mvc.perform(get("/api/v1/companies").with(as(ADMIN))).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/env").with(as(ADMIN))).andExpect(status().isForbidden());
    }

    @Test
    void sondasDeSaudeContinuamAbertas() throws Exception {
        mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
    }
}
