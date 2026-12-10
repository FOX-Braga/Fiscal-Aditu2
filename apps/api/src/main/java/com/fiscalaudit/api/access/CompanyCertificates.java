package com.fiscalaudit.api.access;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@Service
@Profile("identity")
class CompanyCertificates {
    private static final Logger LOG = LoggerFactory.getLogger("fiscal-audit.certificados");
    private final URI address;
    private final OpenBaoTokens tokens;
    private final RestClient http;

    CompanyCertificates(URI address, String token) {
        this(OpenBaoTokens.fixed(address, token));
    }

    @Autowired
    CompanyCertificates(OpenBaoTokens tokens) {
        this.tokens = tokens;
        this.address = tokens.address();
        var requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3)).build());
        requests.setReadTimeout(Duration.ofSeconds(5));
        this.http = RestClient.builder().requestFactory(requests).build();
    }

    boolean configured() {
        return tokens.configured();
    }

    /** Vagas dos certificados do escritório: "pj" (e-CNPJ) e "pf" (e-CPF), tentados nessa ordem. */
    static final List<String> OFFICE_SLOTS = List.of("escritorio-pj", "escritorio-pf");

    static String slot(String name) {
        String slot = "escritorio-" + name;
        if (!OFFICE_SLOTS.contains(slot)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return slot;
    }

    static String reference(String key) {
        return "kv/fiscal-audit/certificates/" + key;
    }

    static String reference(UUID company) {
        return reference(company.toString());
    }

    OfficeState office() {
        if (!configured()) return new OfficeState(false, null, null);
        return new OfficeState(true, find("escritorio-pj").orElse(null), find("escritorio-pf").orElse(null));
    }

    /** Referências no cofre dos certificados do escritório válidos, na ordem de tentativa. */
    List<String> validOfficeReferences() {
        if (!configured()) return List.of();
        return OFFICE_SLOTS.stream().filter(s -> find(s).map(Certificate::valid).orElse(false))
                .map(CompanyCertificates::reference).toList();
    }

    Optional<Certificate> find(UUID company) {
        return find(company.toString());
    }

    Optional<Certificate> find(String key) {
        if (!configured()) return Optional.empty();
        try {
            var response = withToken(token -> http.get().uri(endpoint(key)).header("X-Vault-Token", token)
                    .retrieve().body(JsonNode.class));
            JsonNode data = response.required("data").required("data");
            return Optional.of(new Certificate(data.required("subject").asString(), data.required("thumbprint").asString(),
                    Instant.parse(data.required("expiresAt").asString())));
        } catch (RestClientResponseException error) {
            if (error.getStatusCode().value() == 404) return Optional.empty();
            throw unavailable();
        } catch (RuntimeException error) {
            throw unavailable();
        }
    }

    Certificate save(UUID company, MultipartFile file, String password) {
        return save(company.toString(), file, password);
    }

    Certificate save(String key, MultipartFile file, String password) {
        return save(key, file, password, null);
    }

    /**
     * @param renewal opcional: certificado renovado (.cer/.crt, DER ou PEM) emitido para o MESMO par de chaves do
     *                .pfx. Só é aceito se a chave pública for idêntica à do .pfx; então substitui o certificado vencido.
     */
    Certificate save(String key, MultipartFile file, String password, MultipartFile renewal) {
        if (!configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        if (file.isEmpty() || file.getSize() > 128 * 1024) {
            throw rejected("O arquivo está vazio ou é grande demais para um certificado A1.");
        }
        if (password.isEmpty() || password.length() > 256) throw rejected("Informe a senha do certificado.");
        char[] keyPassword = password.toCharArray();
        byte[] pkcs12 = null;
        try {
            pkcs12 = file.getBytes();
            var store = KeyStore.getInstance("PKCS12");
            try {
                store.load(new java.io.ByteArrayInputStream(pkcs12), keyPassword);
            } catch (IOException error) {
                throw rejected(error.getCause() instanceof java.security.UnrecoverableKeyException
                        || String.valueOf(error.getMessage()).contains("password")
                        ? "Senha incorreta para este certificado."
                        : "O arquivo não é um certificado A1 (.pfx/.p12). Arquivos .cer não têm a chave privada.");
            }
            List<X509Certificate> renewals = renewal == null || renewal.isEmpty() ? List.of() : parseRenewal(renewal);
            // Entradas com chave privada; com mais de uma, só serve a que casa com o .cer renovado.
            List<String> keyAliases = new ArrayList<>();
            for (var aliases = store.aliases(); aliases.hasMoreElements();) {
                String next = aliases.nextElement();
                if (store.isKeyEntry(next)) keyAliases.add(next);
            }
            if (keyAliases.isEmpty()) throw rejected("O arquivo não contém a chave privada do certificado.");
            String alias = null;
            PrivateKey privateKey = null;
            X509Certificate original = null;
            X509Certificate renewed = null;
            for (String candidate : keyAliases) {
                if (!(store.getKey(candidate, keyPassword) instanceof PrivateKey candidateKey)) continue;
                X509Certificate stored = store.getCertificate(candidate) instanceof X509Certificate x ? x : null;
                X509Certificate match = renewals.stream().filter(r -> pairs(candidateKey, stored, r)).findFirst().orElse(null);
                if (renewals.isEmpty() ? stored != null : match != null) {
                    if (alias != null) throw rejected("O arquivo tem mais de um certificado com chave; envie um por vez.");
                    alias = candidate;
                    privateKey = candidateKey;
                    original = stored;
                    renewed = match;
                }
            }
            if (alias == null) {
                throw rejected(renewals.isEmpty()
                        ? "O arquivo não contém o certificado ligado à chave privada. Envie também o .cer do certificado."
                        : "O .cer renovado não pertence à chave do .pfx: a renovação gerou uma chave nova. "
                                + "É preciso o .pfx do certificado novo.");
            }
            X509Certificate certificate = original;
            if (renewed != null) {
                // A chave é a prova do par; o titular é conferido pelo CPF/CNPJ do CN (ICP-Brasil: "NOME:documento"),
                // porque a renovação costuma mudar OU/AC no nome completo.
                if (original != null && !holderId(renewed).equals(holderId(original))) {
                    throw rejected("O .cer renovado é de outro titular.");
                }
                // Mesma chave: monta o A1 com a chave privada original e o certificado renovado.
                var pool = new ArrayList<X509Certificate>();
                for (X509Certificate other : renewals) if (other != renewed) pool.add(other);
                var oldChain = store.getCertificateChain(alias);
                if (oldChain != null) {
                    for (int i = 1; i < oldChain.length; i++) if (oldChain[i] instanceof X509Certificate x) pool.add(x);
                }
                var rebuilt = KeyStore.getInstance("PKCS12");
                rebuilt.load(null, null);
                rebuilt.setKeyEntry(alias, privateKey, keyPassword, chainOf(renewed, pool));
                var bytes = new java.io.ByteArrayOutputStream();
                rebuilt.store(bytes, keyPassword);
                Arrays.fill(pkcs12, (byte) 0);
                pkcs12 = bytes.toByteArray();
                certificate = renewed;
            } else if (!pairs(privateKey, null, certificate)) {
                throw rejected("A chave privada do arquivo não corresponde ao certificado dentro dele.");
            }            var brasil = java.time.ZoneId.of("America/Sao_Paulo");
            var dia = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
            if (certificate.getNotAfter().toInstant().isBefore(Instant.now())) {
                throw rejected("Certificado vencido em " + dia.format(certificate.getNotAfter().toInstant().atZone(brasil)) + "."
                        + (renewed == null ? " Se a renovação manteve a mesma chave, envie também o .cer renovado no campo opcional." : ""));
            }
            if (certificate.getNotBefore().toInstant().isAfter(Instant.now())) {
                throw rejected("Certificado só é válido a partir de " + dia.format(certificate.getNotBefore().toInstant().atZone(brasil)) + ".");
            }
            var purposes = certificate.getExtendedKeyUsage();
            if (purposes != null && !purposes.contains("1.3.6.1.5.5.7.3.2") && !purposes.contains("2.5.29.37.0")) {
                throw rejected("Este certificado não permite autenticação de cliente.");
            }
            var metadata = new Certificate(certificate.getSubjectX500Principal().getName(),
                    HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-1").digest(certificate.getEncoded())),
                    certificate.getNotAfter().toInstant());
            var payload = Map.of("data", Map.of("pkcs12", Base64.getEncoder().encodeToString(pkcs12), "password", password,
                    "subject", metadata.subject(), "thumbprint", metadata.thumbprint(), "expiresAt", metadata.expiresAt().toString()));
            withToken(token -> http.post().uri(endpoint(key)).header("X-Vault-Token", token)
                    .contentType(MediaType.APPLICATION_JSON).body(payload).retrieve().toBodilessEntity());
            return metadata;
        } catch (IOException | GeneralSecurityException error) {
            // Só a classe e a mensagem da biblioteca (nunca contêm a senha nem o conteúdo), para diagnóstico.
            LOG.info("Certificado ({}) não lido: {}: {}", key, error.getClass().getSimpleName(), error.getMessage());
            throw rejected("Não foi possível ler o certificado. Confira o arquivo e a senha.");
        } catch (RestClientException error) {
            throw unavailable();
        } finally {
            Arrays.fill(keyPassword, '\0');
            if (pkcs12 != null) Arrays.fill(pkcs12, (byte) 0);
        }
    }

    /** Repete uma vez com token novo quando o OpenBao responde 403 (token expirado ou revogado). */
    private <T> T withToken(java.util.function.Function<String, T> call) {
        try {
            return call.apply(tokens.token());
        } catch (RestClientResponseException error) {
            if (error.getStatusCode().value() != 403 || !tokens.usesAppRole()) throw error;
            tokens.invalidate();
            return call.apply(tokens.token());
        }
    }

    private URI endpoint(String key) {
        return address.resolve("/v1/kv/data/fiscal-audit/certificates/" + key);
    }

    /**
     * Cadeia na ordem que o PKCS#12 exige: certificado, AC emissora, ..., raiz. O .p7b das ACs costuma vir na ordem
     * inversa (raiz primeiro) e o Java recusa a cadeia fora de ordem; certificados que não ligam são deixados de fora.
     */
    static java.security.cert.Certificate[] chainOf(X509Certificate leaf, List<X509Certificate> pool) {
        var chain = new ArrayList<X509Certificate>();
        chain.add(leaf);
        var rest = new ArrayList<>(pool);
        while (true) {
            X509Certificate last = chain.getLast();
            if (last.getIssuerX500Principal().equals(last.getSubjectX500Principal())) break;
            X509Certificate issuer = rest.stream()
                    .filter(c -> c.getSubjectX500Principal().equals(last.getIssuerX500Principal()) && !chain.contains(c))
                    .findFirst().orElse(null);
            if (issuer == null) break;
            chain.add(issuer);
            rest.removeIf(issuer::equals);
        }
        return chain.toArray(java.security.cert.Certificate[]::new);
    }

    /**
     * Lê o .cer renovado em DER, PEM, PKCS#7 (.p7b) ou Base64 sem cabeçalho. Devolve todos os certificados do arquivo.
     */
    static List<X509Certificate> parseRenewal(MultipartFile renewal) throws IOException {
        if (renewal.getSize() > 64 * 1024) throw rejected("O arquivo do certificado renovado é grande demais.");
        byte[] raw = renewal.getBytes();
        List<X509Certificate> found = readCertificates(raw);
        if (found.isEmpty()) {
            String text = new String(raw, java.nio.charset.StandardCharsets.US_ASCII).replaceAll("\\s", "");
            if (text.matches("[A-Za-z0-9+/=]{100,}")) {
                try {
                    found = readCertificates(Base64.getDecoder().decode(text));
                } catch (IllegalArgumentException notBase64) {
                    found = List.of();
                }
            }
        }
        if (found.isEmpty()) throw rejected("O certificado renovado não é um arquivo .cer válido.");
        return found;
    }

    private static List<X509Certificate> readCertificates(byte[] raw) {
        try {
            var out = new ArrayList<X509Certificate>();
            for (var c : java.security.cert.CertificateFactory.getInstance("X.509")
                    .generateCertificates(new java.io.ByteArrayInputStream(raw))) {
                if (c instanceof X509Certificate x) out.add(x);
            }
            return out;
        } catch (java.security.cert.CertificateException | RuntimeException error) {
            return List.of();
        }
    }

    /**
     * O certificado {@code candidate} pertence à chave privada? Compara com a chave pública do certificado guardado
     * quando houver; sem ele, prova com uma assinatura de teste.
     */
    static boolean pairs(PrivateKey key, X509Certificate stored, X509Certificate candidate) {
        if (candidate == null) return false;
        if (stored != null) return Arrays.equals(stored.getPublicKey().getEncoded(), candidate.getPublicKey().getEncoded());
        try {
            String algorithm = "EC".equals(key.getAlgorithm()) ? "SHA256withECDSA" : "SHA256withRSA";
            byte[] probe = "fiscal-audit-par-de-chaves".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            var sign = java.security.Signature.getInstance(algorithm);
            sign.initSign(key);
            sign.update(probe);
            byte[] signature = sign.sign();
            var verify = java.security.Signature.getInstance(algorithm);
            verify.initVerify(candidate.getPublicKey());
            verify.update(probe);
            return verify.verify(signature);
        } catch (GeneralSecurityException error) {
            return false;
        }
    }

    private static String holderId(X509Certificate certificate) {
        String name = certificate.getSubjectX500Principal().getName();
        var matcher = java.util.regex.Pattern.compile("CN=[^,]*?:(\\d{11}|\\d{14})").matcher(name);
        return matcher.find() ? matcher.group(1) : name;
    }

    private static ResponseStatusException rejected(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY);
    }

    record Certificate(String subject, String thumbprint, Instant expiresAt) {
        boolean valid() { return expiresAt.isAfter(Instant.now()); }
    }

    record State(boolean configured, Certificate certificate) {}

    record OfficeState(boolean configured, Certificate pj, Certificate pf) {}
}
