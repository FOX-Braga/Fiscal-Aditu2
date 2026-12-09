package com.fiscalaudit.connectors.adn;

import java.io.IOException;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.X509ExtendedKeyManager;

/**
 * Contexto TLS com o certificado do cliente lido do repositório pessoal do Windows ({@code Windows-MY}),
 * escolhido pela impressão digital SHA-1. A chave privada não é exportada: o provedor SunMSCAPI assina no
 * próprio Windows. A validação do servidor usa o truststore padrão da JVM.
 */
public final class WindowsCertificateStore {

    private static final Pattern THUMBPRINT = Pattern.compile("^[0-9A-F]{40}$");

    private WindowsCertificateStore() {
    }

    public static SSLContext sslContext(String thumbprint) {
        String wanted = thumbprint == null ? "" : thumbprint.replace(" ", "").toUpperCase(Locale.ROOT);
        if (!THUMBPRINT.matcher(wanted).matches()) {
            throw new IllegalArgumentException("Impressão digital do certificado deve ter 40 caracteres hexadecimais.");
        }
        try {
            KeyStore store = KeyStore.getInstance("Windows-MY");
            store.load(null, null);
            String alias = null;
            X509Certificate certificate = null;
            for (String candidate : Collections.list(store.aliases())) {
                if (store.getCertificate(candidate) instanceof X509Certificate cert
                        && HexFormat.of().withUpperCase().formatHex(
                                MessageDigest.getInstance("SHA-1").digest(cert.getEncoded())).equals(wanted)) {
                    alias = candidate;
                    certificate = cert;
                    break;
                }
            }
            if (alias == null || !store.isKeyEntry(alias)) {
                throw new IllegalStateException("Certificado não encontrado no repositório pessoal do Windows,"
                        + " ou sem chave privada associada.");
            }
            certificate.checkValidity();
            if (!(store.getKey(alias, null) instanceof PrivateKey key)) {
                throw new IllegalStateException("A chave privada do certificado não está acessível para esta conta.");
            }
            java.security.cert.Certificate[] rawChain = store.getCertificateChain(alias);
            X509Certificate[] chain = rawChain == null
                    ? new X509Certificate[] {certificate}
                    : java.util.Arrays.copyOf(rawChain, rawChain.length, X509Certificate[].class);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(new KeyManager[] {new FixedAliasKeyManager(alias, key, chain)}, null, null);
            return context;
        } catch (CertificateException e) {
            throw new IllegalStateException("Certificado do cliente expirado ou ainda não válido.", e);
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("Não foi possível abrir o certificado no Windows: "
                    + e.getClass().getSimpleName(), e);
        }
    }

    /** Sempre apresenta o mesmo certificado, para não depender da escolha automática do JSSE. */
    private static final class FixedAliasKeyManager extends X509ExtendedKeyManager {

        private final String alias;
        private final PrivateKey key;
        private final X509Certificate[] chain;

        FixedAliasKeyManager(String alias, PrivateKey key, X509Certificate[] chain) {
            this.alias = alias;
            this.key = key;
            this.chain = chain.clone();
        }

        @Override
        public String[] getClientAliases(String keyType, Principal[] issuers) {
            return new String[] {alias};
        }

        @Override
        public String chooseClientAlias(String[] keyType, Principal[] issuers, Socket socket) {
            return alias;
        }

        @Override
        public String chooseEngineClientAlias(String[] keyType, Principal[] issuers, SSLEngine engine) {
            return alias;
        }

        @Override
        public String[] getServerAliases(String keyType, Principal[] issuers) {
            return new String[0];
        }

        @Override
        public String chooseServerAlias(String keyType, Principal[] issuers, Socket socket) {
            return null;
        }

        @Override
        public X509Certificate[] getCertificateChain(String requested) {
            return alias.equals(requested) ? chain.clone() : null;
        }

        @Override
        public PrivateKey getPrivateKey(String requested) {
            return alias.equals(requested) ? key : null;
        }
    }
}
