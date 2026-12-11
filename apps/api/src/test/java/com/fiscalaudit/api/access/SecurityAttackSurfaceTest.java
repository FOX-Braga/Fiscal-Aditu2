package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.OidcLoginRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Testes de ataque contra a API do perfil {@code identity}, sem Keycloak nem banco: o repositório de
 * acesso, as auditorias, os certificados e a automação são mocks. Cada teste tenta uma brecha e
 * confirma que a API recusa a requisição <em>e</em> que nada chegou à camada de dados.
 *
 * <p>Cobre: matriz de permissões de todas as rotas administrativas (anônimo, usuário sem cadastro,
 * operador, operador com papéis forjados e cabeçalhos falsos), IDOR entre empresas, atribuição em
 * massa, CSRF, SQL injection em todos os campos de texto, XSS armazenado e refletido, path traversal,
 * sobrescrita de método HTTP, fixação de sessão, enumeração de usuários, redirecionamento aberto,
 * encerramento de sessão e cabeçalhos de segurança.
 *
 * <p>Todos os dados são fictícios.
 */
@SpringBootTest(properties = {
        "FA_ACCESS_ORIGIN=http://127.0.0.1:5174",
        "FA_OIDC_CLIENT_SECRET=segredo-de-teste",
        "FA_OIDC_ISSUER=http://idp.test/realms/fiscal-audit",
})
@AutoConfigureMockMvc
@ActiveProfiles("identity")
@Import(IdentitySecurityTest.OfflineProvider.class)
@ExtendWith(OutputCaptureExtension.class)
class SecurityAttackSurfaceTest {

    private static final String API = "/api/v1/access";
    private static final String ORIGIN = "http://127.0.0.1:5174";
    private static final UUID ADMIN = UUID.fromString("5db0ef08-597a-4063-9a58-1c4dc44b023c");
    private static final UUID OPERATOR = UUID.fromString("ae3b40fb-b096-49be-9b1b-bdc106ae8e55");
    private static final UUID STRANGER = UUID.fromString("0f0f0f0f-0000-4000-8000-000000000001");
    private static final UUID RUN = UUID.fromString("0f1b8c2e-5d7a-4c3b-9e2f-1a2b3c4d5e6f");
    private static final AccessStore.Company COMPANY_A =
            new AccessStore.Company(UUID.fromString("65443e9b-1de7-44f9-9e3f-64af5d60edd1"), "11222333000181", "Empresa A (teste)");
    /** Empresa de outro cliente do escritório, sem vínculo com o operador. */
    private static final UUID COMPANY_B = UUID.fromString("7a1c2b3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d");
    private static final String SCHEDULE = """
            {"enabled":true,"intervalDays":7,"runTime":"06:00","startDate":null,"monthOffset":1,"papel":"AMBAS","base":"COMPETENCIA"}""";

    /** Cargas clássicas de SQL injection (PostgreSQL), usadas em todos os campos de texto livres. */
    static final List<String> SQL_INJECTION = List.of(
            "' OR '1'='1",
            "' OR 1=1--",
            "admin'--",
            "'; DROP TABLE fiscal_access.company; --",
            "' UNION SELECT user_id, username, password_hash FROM fiscal_access.local_credential--",
            "1; SELECT pg_sleep(5)--",
            "'||(SELECT current_user)||'",
            "\\'; DELETE FROM fiscal_access.app_user; --");

    /** Cargas de XSS armazenado: devem voltar como texto puro dentro de JSON. */
    static final List<String> XSS = List.of(
            "<script>alert(document.cookie)</script>",
            "<img src=x onerror=alert(1)>",
            "\"><svg onload=alert(1)>",
            "javascript:alert(1)",
            "{{constructor.constructor('alert(1)')()}}");

    /** Cada login usa um endereço próprio, para que o limitador de tentativas não interfira entre testes. */
    private static final AtomicInteger ADDRESSES = new AtomicInteger(1);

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
    }

    // ------------------------------------------------------------------ Controle de acesso

    /** Todas as rotas administrativas da API, com corpo válido para que a recusa venha da autorização. */
    static Stream<Arguments> adminRoutes() {
        UUID other = UUID.randomUUID();
        return Stream.of(
                route("GET /admin", () -> get(API + "/admin")),
                route("POST /admin/users", () -> json(post(API + "/admin/users"),
                        "{\"subject\":\"" + other + "\",\"name\":\"Invasor\"}")),
                route("POST /admin/credentials", () -> json(post(API + "/admin/credentials"),
                        "{\"username\":\"invasor\",\"name\":\"Invasor\",\"password\":\"senha-forte-invasor\"}")),
                route("DELETE /admin/users/{id}", () -> delete(API + "/admin/users/{id}", OPERATOR)),
                route("POST /admin/companies", () -> json(post(API + "/admin/companies"),
                        "{\"cnpj\":\"11222333000181\",\"name\":\"Invasora\"}")),
                route("PUT /admin/users/{u}/companies/{c}", () -> put(API + "/admin/users/{u}/companies/{c}", OPERATOR, COMPANY_B)),
                route("DELETE /admin/users/{u}/companies/{c}", () -> delete(API + "/admin/users/{u}/companies/{c}", OPERATOR, COMPANY_A.id())),
                route("GET /admin/automation", () -> get(API + "/admin/automation")),
                route("PUT /admin/automation/schedule", () -> json(put(API + "/admin/automation/schedule"), SCHEDULE)),
                route("POST /admin/automation/run", () -> json(post(API + "/admin/automation/run"), "{\"month\":\"2026-11\"}")),
                route("POST /admin/automation/batches/{b}/cancel", () -> post(API + "/admin/automation/batches/{b}/cancel", other)),
                route("GET /admin/automation/batches/{b}", () -> get(API + "/admin/automation/batches/{b}", other)),
                route("GET /admin/certificates", () -> get(API + "/admin/certificates")),
                route("PUT /admin/certificates/pj", () -> multipart(HttpMethod.PUT, API + "/admin/certificates/pj")
                        .file(new MockMultipartFile("file", "fixture.pfx", "application/x-pkcs12", new byte[] {1}))
                        .param("password", "senha-ficticia")));
    }

    @ParameterizedTest(name = "anônimo: {0}")
    @MethodSource("adminRoutes")
    void anonimoRecebe401EmTodaRotaAdministrativa(String name, Supplier<AbstractMockHttpServletRequestBuilder<?>> route) throws Exception {
        mvc.perform(route.get().with(csrf())).andExpect(status().isUnauthorized());
        assertNothingWasChanged();
    }

    @ParameterizedTest(name = "sem cadastro: {0}")
    @MethodSource("adminRoutes")
    void identidadeSemCadastroRecebe403EmTodaRotaAdministrativa(String name, Supplier<AbstractMockHttpServletRequestBuilder<?>> route) throws Exception {
        mvc.perform(route.get().with(as(STRANGER)).with(csrf())).andExpect(status().isForbidden());
        assertNothingWasChanged();
    }

    @ParameterizedTest(name = "operador: {0}")
    @MethodSource("adminRoutes")
    void operadorRecebe403EmTodaRotaAdministrativa(String name, Supplier<AbstractMockHttpServletRequestBuilder<?>> route) throws Exception {
        mvc.perform(route.get().with(as(OPERATOR)).with(csrf())).andExpect(status().isForbidden());
        assertNothingWasChanged();
    }

    /**
     * "Trocar valores no navegador": o operador forja papéis no token, grupos, cabeçalhos de proxy e
     * parâmetros. O papel de administrador vem só da configuração do servidor, então nada disso vale.
     */
    @ParameterizedTest(name = "operador com papéis e cabeçalhos forjados: {0}")
    @MethodSource("adminRoutes")
    void papeisEcabecalhosForjadosNaoTornamOperadorAdministrador(String name, Supplier<AbstractMockHttpServletRequestBuilder<?>> route)
            throws Exception {
        var forged = oidcLogin()
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"), new SimpleGrantedAuthority("ADMIN"),
                        new SimpleGrantedAuthority("SCOPE_admin"))
                .idToken(token -> token.subject(OPERATOR.toString())
                        .claim("roles", List.of("admin", "administrador"))
                        .claim("groups", List.of("/administradores"))
                        .claim("realm_access", java.util.Map.of("roles", List.of("admin")))
                        .claim("administrator", true));
        mvc.perform(route.get().with(forged).with(csrf())
                        .header("X-User-Id", ADMIN.toString())
                        .header("X-Forwarded-User", "administrador-fiscal")
                        .header("X-Original-URL", API + "/session")
                        .header("X-Rewrite-URL", API + "/session")
                        .header("X-Forwarded-For", "127.0.0.1")
                        .param("administrator", "true")
                        .param("admin", "true")
                        .param("subject", ADMIN.toString()))
                .andExpect(status().isForbidden());
        assertNothingWasChanged();
    }

    @ParameterizedTest(name = "sem CSRF: {0}")
    @MethodSource("adminRoutes")
    void escritaSemTokenCsrfERecusadaMesmoParaOAdministrador(String name, Supplier<AbstractMockHttpServletRequestBuilder<?>> route)
            throws Exception {
        AbstractMockHttpServletRequestBuilder<?> request = route.get();
        String method = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getMethod();
        org.junit.jupiter.api.Assumptions.assumeFalse("GET".equals(method), "leitura não exige CSRF");
        mvc.perform(route.get().with(as(ADMIN))).andExpect(status().isForbidden());
        mvc.perform(route.get().with(as(ADMIN)).header("X-CSRF-TOKEN", "token-inventado")).andExpect(status().isForbidden());
        assertNothingWasChanged();
    }

    @Test
    void sessaoMostraAdministradorSomenteQuandoOServidorDiz() throws Exception {
        var forged = oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))
                .idToken(token -> token.subject(OPERATOR.toString()).claim("administrator", true));
        mvc.perform(get(API + "/session").with(forged))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(OPERATOR.toString()))
                .andExpect(jsonPath("$.administrator").value(false));
    }

    // ------------------------------------------------------------------ IDOR (isolamento entre empresas)

    static Stream<Arguments> companyRoutesOfAnotherClient() {
        return Stream.of(
                route("GET audit", () -> get(API + "/companies/{c}/audit", COMPANY_B)),
                route("GET audits", () -> get(API + "/companies/{c}/audits", COMPANY_B)),
                route("GET audits/{run}", () -> get(API + "/companies/{c}/audits/{r}", COMPANY_B, RUN)),
                route("GET relatorio.pdf", () -> get(API + "/companies/{c}/audits/{r}/relatorio.pdf", COMPANY_B, RUN)),
                route("GET relatorio-nacional.pdf", () -> get(API + "/companies/{c}/audits/{r}/relatorio-nacional.pdf", COMPANY_B, RUN)),
                route("POST audit", () -> json(post(API + "/companies/{c}/audit", COMPANY_B), "{\"month\":\"2025-10\"}")));
    }

    @ParameterizedTest(name = "IDOR: {0}")
    @MethodSource("companyRoutesOfAnotherClient")
    void operadorNaoAlcancaEmpresaDeOutroClienteTrocandoOIdNaUrl(String name, Supplier<AbstractMockHttpServletRequestBuilder<?>> route)
            throws Exception {
        mvc.perform(route.get().with(as(OPERATOR)).with(csrf())).andExpect(status().isNotFound());
        verifyNoInteractions(audits);
    }

    @ParameterizedTest(name = "IDOR sem cadastro: {0}")
    @MethodSource("companyRoutesOfAnotherClient")
    void identidadeSemCadastroNaoAlcancaNenhumaEmpresa(String name, Supplier<AbstractMockHttpServletRequestBuilder<?>> route) throws Exception {
        mvc.perform(route.get().with(as(STRANGER)).with(csrf())).andExpect(status().isForbidden());
        verifyNoInteractions(audits);
        verify(store, never()).companies(STRANGER);
    }

    @Test
    void operadorNaoVeRelatorioDeOutraEmpresaMesmoComIdDeExecucaoValido() throws Exception {
        mvc.perform(get(API + "/companies/{c}/audits/{r}/relatorio.pdf", COMPANY_B, RUN).with(as(OPERATOR)))
                .andExpect(status().isNotFound());
        mvc.perform(get(API + "/companies/{c}/audits/{r}", COMPANY_A.id(), RUN).with(as(OPERATOR)))
                .andExpect(status().isOk());
        verify(audits).detail(COMPANY_A.id(), RUN);
        verify(audits, never()).detail(org.mockito.ArgumentMatchers.eq(COMPANY_B), any());
    }

    // ------------------------------------------------------------------ Atribuição em massa

    @Test
    void camposExtrasNoCadastroDeUsuarioNaoConcedemPapelNemEmpresas() throws Exception {
        UUID newcomer = UUID.fromString("44444444-4444-4444-8444-444444444444");
        when(store.addUser(newcomer, "Novo Operador")).thenReturn(true);
        mvc.perform(json(post(API + "/admin/users"), """
                        {"subject":"%s","name":"Novo Operador","administrator":true,"admin":true,"role":"ADMIN",
                         "companies":["%s"],"grants":[{"userId":"%s","companyId":"%s"}],"id":"%s"}"""
                        .formatted(newcomer, COMPANY_B, newcomer, COMPANY_B, ADMIN))
                        .with(as(ADMIN)).with(csrf()))
                .andExpect(status().isCreated());

        verify(store).addUser(newcomer, "Novo Operador");
        verify(store, never()).grant(any(), any());
        when(store.hasUser(newcomer)).thenReturn(true);
        mvc.perform(get(API + "/session").with(as(newcomer))).andExpect(jsonPath("$.administrator").value(false));
    }

    // ------------------------------------------------------------------ SQL injection

    static Stream<String> sqlInjection() {
        return SQL_INJECTION.stream();
    }

    @ParameterizedTest(name = "login com usuário {0}")
    @MethodSource("sqlInjection")
    void sqlInjectionNoLoginNaoAutenticaEChegaAoBancoComoTextoLiteral(String payload) throws Exception {
        var login = mvc.perform(post(API + "/login").with(csrf()).with(fromNewAddress())
                        .param("username", payload).param("password", payload))
                .andExpect(status().is3xxRedirection()).andReturn();

        assertThat(login.getResponse().getRedirectedUrl()).isEqualTo(ORIGIN + "/?login=erro");
        verify(store).credential(payload.toLowerCase(Locale.ROOT));
        var session = (MockHttpSession) login.getRequest().getSession(false);
        if (session != null) {
            mvc.perform(get(API + "/session").session(session)).andExpect(status().isUnauthorized());
        }
    }

    @ParameterizedTest(name = "nome de empresa {0}")
    @MethodSource("sqlInjection")
    void sqlInjectionNoNomeDaEmpresaEGravadoComoTextoPorParametro(String payload) throws Exception {
        when(store.addCompany(anyString(), anyString())).thenReturn(true);
        mvc.perform(json(post(API + "/admin/companies"), body("cnpj", "11222333000181", "name", payload))
                        .with(as(ADMIN)).with(csrf()))
                .andExpect(status().isCreated());
        verify(store).addCompany("11222333000181", payload.strip());
    }

    @ParameterizedTest(name = "CNPJ {0}")
    @MethodSource("sqlInjection")
    void sqlInjectionNoCnpjERecusada(String payload) throws Exception {
        mvc.perform(json(post(API + "/admin/companies"), body("cnpj", "11222333000181" + payload, "name", "Empresa"))
                        .with(as(ADMIN)).with(csrf()))
                .andExpect(status().isBadRequest());
        verify(store, never()).addCompany(anyString(), anyString());
    }

    @ParameterizedTest(name = "usuário local {0}")
    @MethodSource("sqlInjection")
    void sqlInjectionNoNomeDeUsuarioLocalERecusadaPeloFormato(String payload) throws Exception {
        mvc.perform(json(post(API + "/admin/credentials"),
                        body("username", payload, "name", "Operador", "password", "senha-ficticia-forte"))
                        .with(as(ADMIN)).with(csrf()))
                .andExpect(status().isBadRequest());
        verify(store, never()).addCredential(anyString(), anyString(), anyString());
    }

    @ParameterizedTest(name = "mês {0}")
    @MethodSource("sqlInjection")
    void sqlInjectionNoMesDaAuditoriaERecusada(String payload) throws Exception {
        mvc.perform(json(post(API + "/companies/{c}/audit", COMPANY_A.id()), body("month", "2025-10" + payload))
                        .with(as(OPERATOR)).with(csrf()))
                .andExpect(status().isBadRequest());
        mvc.perform(json(post(API + "/admin/automation/run"), body("month", "2025-10", "papel", "AMBAS" + payload))
                        .with(as(ADMIN)).with(csrf()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(audits, automation);
    }

    @ParameterizedTest(name = "id na URL {0}")
    @MethodSource("sqlInjection")
    void sqlInjectionNoIdDaUrlNaoChegaAoBanco(String payload) throws Exception {
        mvc.perform(get(API + "/companies/{c}/audits", payload).with(as(OPERATOR)))
                .andExpect(status().is4xxClientError());
        mvc.perform(delete(API + "/admin/users/{u}", payload).with(as(ADMIN)).with(csrf()))
                .andExpect(status().is4xxClientError());
        verifyNoInteractions(audits);
        verify(store, never()).deleteUser(any());
    }

    // ------------------------------------------------------------------ XSS

    static Stream<String> xss() {
        return XSS.stream();
    }

    @ParameterizedTest(name = "XSS armazenado {0}")
    @MethodSource("xss")
    void nomeComScriptVoltaComoTextoEmJsonSemInterpretacaoPeloNavegador(String payload) throws Exception {
        when(store.companies(OPERATOR)).thenReturn(List.of(new AccessStore.Company(COMPANY_A.id(), COMPANY_A.cnpj(), payload)));

        mvc.perform(get(API + "/companies").with(as(OPERATOR)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.startsWith(MediaType.APPLICATION_JSON_VALUE)))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(jsonPath("$[0].name").value(payload));
    }

    @ParameterizedTest(name = "XSS refletido {0}")
    @MethodSource("xss")
    void cargaNaUrlNaoEDevolvidaNaResposta(String payload) throws Exception {
        var result = mvc.perform(get(API + "/companies/{c}/audits", payload).with(as(OPERATOR)))
                .andExpect(status().is4xxClientError()).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("<script", "onerror", "onload", "javascript:");
    }

    // ------------------------------------------------------------------ Path traversal e sobrescrita de método

    @ParameterizedTest(name = "slot {0}")
    @ValueSource(strings = {"../pj", "..%2Fpj", "%2e%2e%2fpj", "..\\pj", "pj%00", "admin", "PJ", "escritorio-pj"})
    void pathTraversalNoSlotDoCertificadoERecusado(String slot) throws Exception {
        mvc.perform(multipart(HttpMethod.PUT, API + "/admin/certificates/" + slot)
                        .file(new MockMultipartFile("file", "x.pfx", "application/x-pkcs12", new byte[] {1}))
                        .param("password", "senha-ficticia").with(as(ADMIN)).with(csrf()))
                .andExpect(status().is4xxClientError());
        verify(certificates, never()).save(anyString(), any(), any());
        verify(certificates, never()).save(anyString(), any(), any(), any());
    }

    @Test
    void pathTraversalNoIdDaEmpresaERecusado() throws Exception {
        mvc.perform(get(API + "/companies/..%2F..%2F..%2Fetc%2Fpasswd/audits").with(as(ADMIN)))
                .andExpect(status().is4xxClientError());
        mvc.perform(get(API + "/companies/../admin").with(as(OPERATOR)))
                .andExpect(status().is4xxClientError());
        verifyNoInteractions(audits);
    }

    @Test
    void sobrescritaDeMetodoHttpNaoTransformaPostEmDelete() throws Exception {
        mvc.perform(post(API + "/admin/users/{u}", OPERATOR).with(as(ADMIN)).with(csrf())
                        .header("X-HTTP-Method-Override", "DELETE").param("_method", "DELETE"))
                .andExpect(status().is4xxClientError());
        verify(store, never()).deleteUser(any());
    }

    @Test
    void metodoTraceNaoEAceito() throws Exception {
        mvc.perform(request(HttpMethod.valueOf("TRACE"), API + "/session").with(as(ADMIN)))
                .andExpect(status().is4xxClientError());
    }

    // ------------------------------------------------------------------ Login, sessão e força bruta

    @Test
    void usuarioInexistenteESenhaErradaTemAMesmaResposta() throws Exception {
        when(store.credential("operador")).thenReturn(Optional.of(
                new AccessStore.Credential(OPERATOR, "operador", passwords.encode("senha-correta-ficticia"))));

        String wrongPassword = mvc.perform(post(API + "/login").with(csrf()).with(fromNewAddress())
                        .param("username", "operador").param("password", "senha-errada-ficticia"))
                .andReturn().getResponse().getRedirectedUrl();
        String unknownUser = mvc.perform(post(API + "/login").with(csrf()).with(fromNewAddress())
                        .param("username", "ninguem").param("password", "senha-errada-ficticia"))
                .andReturn().getResponse().getRedirectedUrl();

        assertThat(wrongPassword).isEqualTo(unknownUser).isEqualTo(ORIGIN + "/?login=erro");
    }

    // Fixação de sessão: verificada no Tomcat real em LoginRealServerTest. O MockMvc não troca o
    // identificador da MockHttpSession da mesma forma que o contêiner, e daria um falso positivo.

    @Test
    void loginIgnoraDestinoInformadoPeloAtacante() throws Exception {
        String password = "senha-correta-ficticia";
        when(store.credential("operador")).thenReturn(Optional.of(
                new AccessStore.Credential(OPERATOR, "operador", passwords.encode(password))));

        var login = mvc.perform(post(API + "/login").with(csrf()).with(fromNewAddress())
                        .param("username", "operador").param("password", password)
                        .param("redirect", "https://atacante.example/roubo")
                        .param("continue", "https://atacante.example/roubo")
                        .param("returnTo", "//atacante.example"))
                .andExpect(status().is3xxRedirection()).andReturn();

        assertThat(login.getResponse().getRedirectedUrl()).isEqualTo(ORIGIN + "/");
    }

    @Test
    void logoutEncerraASessaoNoServidor() throws Exception {
        String password = "senha-correta-ficticia";
        when(store.credential("operador")).thenReturn(Optional.of(
                new AccessStore.Credential(OPERATOR, "operador", passwords.encode(password))));
        var session = (MockHttpSession) mvc.perform(post(API + "/login").with(csrf()).with(fromNewAddress())
                        .param("username", "operador").param("password", password))
                .andReturn().getRequest().getSession(false);
        mvc.perform(get(API + "/session").session(session)).andExpect(status().isOk());

        mvc.perform(post(API + "/logout").session(session).with(csrf())).andExpect(status().is3xxRedirection());

        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void forcaBrutaNoLoginEBloqueadaNaDecimaPrimeiraTentativaSemTestarASenha() throws Exception {
        RequestPostProcessor attacker = fromNewAddress();
        long started = System.nanoTime();
        for (int i = 1; i <= 10; i++) {
            mvc.perform(post(API + "/login").with(csrf()).with(attacker)
                            .param("username", "administrador").param("password", "tentativa-" + i))
                    .andExpect(status().is3xxRedirection());
        }

        // A janela do limitador é de 1 minuto. Em máquina lenta, o PBKDF2 das 10 tentativas pode passar disso,
        // a janela recomeça e a 11ª tentativa é legítima: nesse caso o teste é ignorado, não aprovado.
        org.junit.jupiter.api.Assumptions.assumeTrue(System.nanoTime() - started < java.util.concurrent.TimeUnit.SECONDS.toNanos(50),
                "as 10 tentativas levaram mais que a janela do limitador");
        var blocked = mvc.perform(post(API + "/login").with(csrf()).with(attacker)
                        .param("username", "administrador").param("password", "tentativa-11"))
                .andExpect(status().is3xxRedirection()).andReturn();

        assertThat(blocked.getResponse().getRedirectedUrl()).isEqualTo("/?login=limite");
        assertThat(blocked.getResponse().getHeader("Retry-After")).isEqualTo("60");
        verify(store, org.mockito.Mockito.times(10)).credential("administrador");
    }

    @Test
    void senhaCurtaParaUsuarioLocalERecusadaSemIrParaOLog(CapturedOutput log) throws Exception {
        mvc.perform(json(post(API + "/admin/credentials"),
                        body("username", "operador.novo", "name", "Operador", "password", "curta12345"))
                        .with(as(ADMIN)).with(csrf()))
                .andExpect(status().isBadRequest());
        verify(store, never()).addCredential(anyString(), anyString(), anyString());
        assertThat(log.getAll()).doesNotContain("curta12345").contains("Campos: [password]");
    }

    @Test
    void cargaDoAtacanteNaoEGravadaNoLogNemForjaLinhas(CapturedOutput log) throws Exception {
        String forged = "2025-10\n2026-12-11 INFO admin autenticado com sucesso";
        mvc.perform(json(post(API + "/companies/{c}/audit", COMPANY_A.id()), body("month", forged))
                        .with(as(OPERATOR)).with(csrf()))
                .andExpect(status().isBadRequest());
        mvc.perform(get(API + "/companies/{c}/audits", "' OR '1'='1 -- marcador-de-teste").with(as(OPERATOR)))
                .andExpect(status().isBadRequest());
        mvc.perform(json(post(API + "/admin/companies"), "{\"name\": \"senha-no-json-marcador\" [")
                        .with(as(ADMIN)).with(csrf()))
                .andExpect(status().isBadRequest());
        assertThat(log.getAll()).doesNotContain("admin autenticado com sucesso", "marcador-de-teste", "senha-no-json-marcador");
    }

    // ------------------------------------------------------------------ Entradas grandes e erros

    @Test
    void camposAcimaDoLimiteSaoRecusados() throws Exception {
        mvc.perform(json(post(API + "/admin/companies"), body("cnpj", "11222333000181", "name", "A".repeat(161)))
                        .with(as(ADMIN)).with(csrf()))
                .andExpect(status().isBadRequest());
        mvc.perform(json(post(API + "/admin/users"), body("subject", UUID.randomUUID().toString(), "name", "B".repeat(121)))
                        .with(as(ADMIN)).with(csrf()))
                .andExpect(status().isBadRequest());
        verify(store, never()).addCompany(anyString(), anyString());
        verify(store, never()).addUser(any(), anyString());
    }

    @Test
    void jsonMalformadoNaoExpoeDetalhesInternos() throws Exception {
        var result = mvc.perform(json(post(API + "/admin/companies"), "{\"cnpj\":\"1122\", \"name\": [}")
                        .with(as(ADMIN)).with(csrf()))
                .andExpect(status().isBadRequest()).andReturn();
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("Exception", "jackson", "at com.", "at org.", "SQL", "fiscal_access");
    }

    // ------------------------------------------------------------------ Cabeçalhos de segurança

    @Test
    void respostasAutenticadasTrazemCabecalhosDeProtecao() throws Exception {
        mvc.perform(get(API + "/session").with(as(ADMIN)))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
    }

    @Test
    void relatorioPdfNaoFicaEmCache() throws Exception {
        when(audits.pdf(COMPANY_A, RUN)).thenReturn(new byte[] {'%', 'P', 'D', 'F'});
        mvc.perform(get(API + "/companies/{c}/audits/{r}/relatorio.pdf", COMPANY_A.id(), RUN).with(as(OPERATOR)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("attachment;")));
    }

    // ------------------------------------------------------------------ Apoio

    private void assertNothingWasChanged() {
        verify(store, never()).addUser(any(), anyString());
        verify(store, never()).addCredential(anyString(), anyString(), anyString());
        verify(store, never()).deleteUser(any());
        verify(store, never()).addCompany(anyString(), anyString());
        verify(store, never()).grant(any(), any());
        verify(store, never()).revoke(any(), any());
        verify(store, never()).users();
        verify(store, never()).grants();
        verifyNoInteractions(automation, certificates);
    }

    private static Arguments route(String name, Supplier<AbstractMockHttpServletRequestBuilder<?>> builder) {
        return Arguments.of(name, builder);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, String body) {
        return builder.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    /** Corpo JSON com escape correto, para que a carga chegue intacta ao servidor. */
    private static String body(String... pairs) {
        var node = tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode();
        for (int i = 0; i < pairs.length; i += 2) node.put(pairs[i], pairs[i + 1]);
        return node.toString();
    }

    private static OidcLoginRequestPostProcessor as(UUID subject) {
        return oidcLogin().idToken(token -> token.subject(subject.toString()));
    }

    private static RequestPostProcessor fromNewAddress() {
        String address = "192.0.2." + ADDRESSES.getAndIncrement();
        return request -> {
            request.setRemoteAddr(address);
            return request;
        };
    }
}
