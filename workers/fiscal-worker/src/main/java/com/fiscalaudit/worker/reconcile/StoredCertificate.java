package com.fiscalaudit.worker.reconcile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Base64;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

import tools.jackson.databind.JsonNode;

final class StoredCertificate {
    private StoredCertificate() {}

    static SSLContext sslContext(JsonNode certificate) {
        byte[] bytes = Base64.getDecoder().decode(certificate.required("pkcs12").asString());
        char[] password = certificate.required("password").asString().toCharArray();
        try {
            KeyStore store = KeyStore.getInstance("PKCS12");
            store.load(new ByteArrayInputStream(bytes), password);
            var managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            managers.init(store, password);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(managers.getKeyManagers(), null, null);
            return context;
        } catch (GeneralSecurityException | IOException error) {
            throw new IllegalStateException("Não foi possível carregar o certificado A1 cadastrado.");
        } finally {
            Arrays.fill(bytes, (byte) 0);
            Arrays.fill(password, '\0');
        }
    }
}
