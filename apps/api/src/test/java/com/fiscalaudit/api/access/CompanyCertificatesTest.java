package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class CompanyCertificatesTest {
    @TempDir
    Path temp;

    @Test
    void validatesPkcs12AndReturnsOnlyMetadataFromVault() throws Exception {
        Path pfx = temp.resolve("fixture.pfx");
        String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        Process generator = new ProcessBuilder(keytool, "-genkeypair", "-alias", "adn", "-dname", "CN=Fixture",
                "-keyalg", "RSA", "-storetype", "PKCS12", "-keystore", pfx.toString(),
                "-storepass", "synthetic-password", "-validity", "3", "-ext", "EKU=clientAuth")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        assertThat(generator.waitFor(15, TimeUnit.SECONDS)).isTrue();
        assertThat(generator.exitValue()).isZero();

        var json = JsonMapper.builder().build();
        var saved = new AtomicReference<JsonNode>();
        UUID id = UUID.randomUUID();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/kv/data/fiscal-audit/certificates/" + id, exchange -> {
            try (exchange) {
                if (!"synthetic-token".equals(exchange.getRequestHeaders().getFirst("X-Vault-Token"))) {
                    exchange.sendResponseHeaders(403, -1);
                } else if ("POST".equals(exchange.getRequestMethod())) {
                    saved.set(json.readTree(exchange.getRequestBody()).required("data"));
                    exchange.sendResponseHeaders(204, -1);
                } else {
                    byte[] response = json.writeValueAsBytes(java.util.Map.of("data", java.util.Map.of("data", saved.get())));
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, response.length);
                    exchange.getResponseBody().write(response);
                }
            }
        });
        server.start();
        try {
            var certificates = new CompanyCertificates(URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "synthetic-token");
            var wrongAttempt = new MockMultipartFile("file", "fixture.pfx", "application/x-pkcs12", Files.readAllBytes(pfx));
            assertThatThrownBy(() -> certificates.save(id, wrongAttempt, "wrong-password"))
                    .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatusCode().value()).isEqualTo(400));
            assertThat(saved.get()).isNull();
            var file = new MockMultipartFile("file", "fixture.pfx", "application/x-pkcs12", Files.readAllBytes(pfx));
            var metadata = certificates.save(id, file, "synthetic-password");
            assertThat(metadata.subject()).isEqualTo("CN=Fixture");
            assertThat(metadata.valid()).isTrue();
            assertThat(certificates.find(id)).contains(metadata);
            assertThat(json.writeValueAsString(metadata)).doesNotContain("password", "pkcs12");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void recusaCertificadoVencidoComMotivoClaro() throws Exception {
        Path pfx = temp.resolve("expired.pfx");
        String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        Process generator = new ProcessBuilder(keytool, "-genkeypair", "-alias", "adn", "-dname", "CN=Expired",
                "-keyalg", "RSA", "-storetype", "PKCS12", "-keystore", pfx.toString(), "-storepass", "synthetic-password",
                "-startdate", "-2y", "-validity", "30").redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        assertThat(generator.waitFor(15, TimeUnit.SECONDS)).isTrue();
        var certificates = new CompanyCertificates(URI.create("http://127.0.0.1:1"), "synthetic-token");
        var file = new MockMultipartFile("file", "expired.pfx", "application/x-pkcs12", Files.readAllBytes(pfx));

        assertThatThrownBy(() -> certificates.save("escritorio-pf", file, "synthetic-password"))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getReason()).startsWith("Certificado vencido em "));
        var cer = new MockMultipartFile("file", "novo.cer", "application/pkix-cert", "-----BEGIN CERTIFICATE-----".getBytes());
        assertThatThrownBy(() -> certificates.save("escritorio-pf", cer, "x"))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getReason()).contains(".cer"));
    }

    private void keytool(String... args) throws Exception {
        var command = new java.util.ArrayList<String>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
        command.addAll(java.util.List.of(args));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        assertThat(process.waitFor(15, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).isZero();
    }

    @Test
    void provaParDeChavesPorAssinaturaQuandoNaoHaCertificadoGuardado() throws Exception {
        var generator = java.security.KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var pair = generator.generateKeyPair();
        Path store = temp.resolve("pair.pfx");
        keytool("-genkeypair", "-alias", "adn", "-dname", "CN=Par", "-keyalg", "RSA", "-storetype", "PKCS12",
                "-keystore", store.toString(), "-storepass", "synthetic-password", "-validity", "3");
        var ks = java.security.KeyStore.getInstance("PKCS12");
        try (var in = Files.newInputStream(store)) {
            ks.load(in, "synthetic-password".toCharArray());
        }
        var key = (java.security.PrivateKey) ks.getKey("adn", "synthetic-password".toCharArray());
        var cert = (java.security.cert.X509Certificate) ks.getCertificate("adn");
        assertThat(CompanyCertificates.pairs(key, null, cert)).isTrue();
        assertThat(CompanyCertificates.pairs(pair.getPrivate(), null, cert)).isFalse();
        assertThat(CompanyCertificates.pairs(key, cert, null)).isFalse();
    }

    @Test
    void juntaPfxVencidoComCerRenovadoDaMesmaChave() throws Exception {
        Path expired = temp.resolve("old.pfx");
        keytool("-genkeypair", "-alias", "adn", "-dname", "CN=Titular", "-keyalg", "RSA", "-storetype", "PKCS12",
                "-keystore", expired.toString(), "-storepass", "synthetic-password", "-startdate", "-2y", "-validity", "30");
        Path renewedStore = temp.resolve("renewed.pfx");
        Files.copy(expired, renewedStore);
        keytool("-selfcert", "-alias", "adn", "-keystore", renewedStore.toString(), "-storepass", "synthetic-password", "-validity", "365");
        Path renewedCer = temp.resolve("renewed.cer");
        keytool("-exportcert", "-rfc", "-alias", "adn", "-keystore", renewedStore.toString(), "-storepass", "synthetic-password",
                "-file", renewedCer.toString());
        Path otherStore = temp.resolve("other.pfx");
        keytool("-genkeypair", "-alias", "adn", "-dname", "CN=Titular", "-keyalg", "RSA", "-storetype", "PKCS12",
                "-keystore", otherStore.toString(), "-storepass", "synthetic-password", "-validity", "365");
        Path otherCer = temp.resolve("other.cer");
        keytool("-exportcert", "-rfc", "-alias", "adn", "-keystore", otherStore.toString(), "-storepass", "synthetic-password",
                "-file", otherCer.toString());

        var saved = new AtomicReference<JsonNode>();
        var json = JsonMapper.builder().build();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/kv/data/fiscal-audit/certificates/escritorio-pf", exchange -> {
            try (exchange) {
                saved.set(json.readTree(exchange.getRequestBody()).required("data"));
                exchange.sendResponseHeaders(204, -1);
            }
        });
        server.start();
        try {
            var certificates = new CompanyCertificates(URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "synthetic-token");
            var pfx = new MockMultipartFile("file", "old.pfx", "application/x-pkcs12", Files.readAllBytes(expired));
            var wrong = new MockMultipartFile("renewal", "other.cer", "application/pkix-cert", Files.readAllBytes(otherCer));
            assertThatThrownBy(() -> certificates.save("escritorio-pf", pfx, "synthetic-password", wrong))
                    .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getReason()).contains("chave nova"));
            assertThat(saved.get()).isNull();

            var renewal = new MockMultipartFile("renewal", "renewed.cer", "application/pkix-cert", Files.readAllBytes(renewedCer));
            var freshPfx = new MockMultipartFile("file", "old.pfx", "application/x-pkcs12", Files.readAllBytes(expired));
            var metadata = certificates.save("escritorio-pf", freshPfx, "synthetic-password", renewal);
            assertThat(metadata.valid()).isTrue();

            var rebuilt = java.security.KeyStore.getInstance("PKCS12");
            rebuilt.load(new java.io.ByteArrayInputStream(java.util.Base64.getDecoder().decode(saved.get().required("pkcs12").asString())),
                    "synthetic-password".toCharArray());
            var cert = (java.security.cert.X509Certificate) rebuilt.getCertificate(rebuilt.aliases().nextElement());
            cert.checkValidity();
            assertThat(rebuilt.isKeyEntry(rebuilt.aliases().nextElement())).isTrue();

            // O mesmo .cer em DER, PKCS#7 (.p7b) e Base64 sem cabeçalho também é aceito.
            var parsed = CompanyCertificates.parseRenewal(renewal);
            byte[] der = parsed.getFirst().getEncoded();
            byte[] p7b = java.security.cert.CertificateFactory.getInstance("X.509").generateCertPath(parsed).getEncoded("PKCS7");
            byte[] bare = java.util.Base64.getMimeEncoder().encode(der);
            for (byte[] format : java.util.List.of(der, p7b, bare)) {
                saved.set(null);
                var again = new MockMultipartFile("file", "old.pfx", "application/x-pkcs12", Files.readAllBytes(expired));
                var cer = new MockMultipartFile("renewal", "renewed.cer", "application/octet-stream", format);
                assertThat(certificates.save("escritorio-pf", again, "synthetic-password", cer).valid()).isTrue();
                assertThat(saved.get()).isNotNull();
            }
            var junk = new MockMultipartFile("renewal", "x.cer", "application/octet-stream", "nada".getBytes());
            var once = new MockMultipartFile("file", "old.pfx", "application/x-pkcs12", Files.readAllBytes(expired));
            assertThatThrownBy(() -> certificates.save("escritorio-pf", once, "synthetic-password", junk))
                    .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getReason()).contains("não é um arquivo .cer"));
            var onlyPfx = new MockMultipartFile("file", "old.pfx", "application/x-pkcs12", Files.readAllBytes(expired));
            assertThatThrownBy(() -> certificates.save("escritorio-pf", onlyPfx, "synthetic-password"))
                    .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getReason()).contains("envie também o .cer renovado"));
        } finally {
            server.stop(0);
        }
    }

    /**
     * Caso real da AC: o .p7b do certificado renovado traz a cadeia com a raiz primeiro. O A1 remontado precisa da
     * ordem certificado → AC → raiz, senão o Java recusa ("Certificate chain is not valid").
     */
    @Test
    void juntaPfxComP7bQueTrazACadeiaNaOrdemInversa() throws Exception {
        Path ca = temp.resolve("ca.p12");
        String pass = "synthetic-password";
        keytool("-genkeypair", "-alias", "raiz", "-dname", "CN=Raiz Sintetica", "-keyalg", "RSA", "-storetype", "PKCS12",
                "-keystore", ca.toString(), "-storepass", pass, "-validity", "3650", "-ext", "bc:c");
        keytool("-genkeypair", "-alias", "ac", "-dname", "CN=AC Sintetica", "-keyalg", "RSA", "-storetype", "PKCS12",
                "-keystore", ca.toString(), "-storepass", pass, "-validity", "3650", "-ext", "bc:c");
        Path acRequest = temp.resolve("ac.csr");
        keytool("-certreq", "-alias", "ac", "-keystore", ca.toString(), "-storepass", pass, "-file", acRequest.toString());
        Path acCer = temp.resolve("ac.cer");
        keytool("-gencert", "-alias", "raiz", "-keystore", ca.toString(), "-storepass", pass, "-infile", acRequest.toString(),
                "-outfile", acCer.toString(), "-ext", "bc:c", "-validity", "3650");
        Path rootCer = temp.resolve("raiz.cer");
        keytool("-exportcert", "-alias", "raiz", "-keystore", ca.toString(), "-storepass", pass, "-file", rootCer.toString());

        Path old = temp.resolve("titular.pfx");
        keytool("-genkeypair", "-alias", "titular", "-dname", "CN=TITULAR FICTICIO:12345678909", "-keyalg", "RSA",
                "-storetype", "PKCS12", "-keystore", old.toString(), "-storepass", pass, "-startdate", "-2y", "-validity", "30");
        Path request = temp.resolve("titular.csr");
        keytool("-certreq", "-alias", "titular", "-keystore", old.toString(), "-storepass", pass, "-file", request.toString());
        Path renewedCer = temp.resolve("renovado.cer");
        keytool("-gencert", "-alias", "ac", "-keystore", ca.toString(), "-storepass", pass, "-infile", request.toString(),
                "-outfile", renewedCer.toString(), "-validity", "365", "-ext", "eku=clientAuth");

        var factory = java.security.cert.CertificateFactory.getInstance("X.509");
        java.util.function.Function<Path, java.security.cert.X509Certificate> read = path -> {
            try (var in = Files.newInputStream(path)) {
                return (java.security.cert.X509Certificate) factory.generateCertificate(in);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        var renewed = read.apply(renewedCer);
        var root = read.apply(rootCer);
        var ac = read.apply(acCer);
        byte[] p7b = factory.generateCertPath(java.util.List.of(renewed, root, ac)).getEncoded("PKCS7");

        var saved = new AtomicReference<JsonNode>();
        var json = JsonMapper.builder().build();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/kv/data/fiscal-audit/certificates/escritorio-pf", exchange -> {
            try (exchange) {
                saved.set(json.readTree(exchange.getRequestBody()).required("data"));
                exchange.sendResponseHeaders(204, -1);
            }
        });
        server.start();
        try {
            var certificates = new CompanyCertificates(URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "synthetic-token");
            var pfx = new MockMultipartFile("file", "titular.pfx", "application/x-pkcs12", Files.readAllBytes(old));
            var renewal = new MockMultipartFile("renewal", "renovado.p7b", "application/x-pkcs7-certificates", p7b);

            var metadata = certificates.save("escritorio-pf", pfx, pass, renewal);

            assertThat(metadata.valid()).isTrue();
            var rebuilt = java.security.KeyStore.getInstance("PKCS12");
            rebuilt.load(new java.io.ByteArrayInputStream(java.util.Base64.getDecoder().decode(saved.get().required("pkcs12").asString())),
                    pass.toCharArray());
            String alias = rebuilt.aliases().nextElement();
            assertThat(rebuilt.isKeyEntry(alias)).isTrue();
            assertThat(rebuilt.getCertificateChain(alias)).containsExactly(renewed, ac, root);
        } finally {
            server.stop(0);
        }
    }
}
