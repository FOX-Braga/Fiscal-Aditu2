package com.fiscalaudit.fiscaldocuments.xml;

import com.fiscalaudit.fiscaldocuments.domain.InvalidFiscalXmlException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Abre conteúdo compactado recebido de fontes fiscais (base64, GZip, ZIP) com limites contra ZIP bomb:
 * tamanho máximo por arquivo, tamanho total expandido e número de entradas.
 */
public final class CompressedPayloads {

    private static final int BUFFER = 8192;

    private final long maxFileBytes;
    private final long maxTotalBytes;
    private final int maxEntries;

    public CompressedPayloads(long maxFileBytes, long maxTotalBytes, int maxEntries) {
        if (maxFileBytes <= 0 || maxTotalBytes <= 0 || maxEntries <= 0) {
            throw new IllegalArgumentException("Limites devem ser positivos.");
        }
        this.maxFileBytes = maxFileBytes;
        this.maxTotalBytes = maxTotalBytes;
        this.maxEntries = maxEntries;
    }

    /** Limites padrão do projeto: XML de 5 MB, 200 MB expandidos, 5.000 entradas ({@code .env.example}). */
    public static CompressedPayloads defaults() {
        return new CompressedPayloads(5L * 1024 * 1024, 200L * 1024 * 1024, 5000);
    }

    public static byte[] base64(String text) {
        try {
            return Base64.getDecoder().decode(text.replaceAll("\\s", ""));
        } catch (IllegalArgumentException e) {
            throw new InvalidFiscalXmlException("Conteúdo base64 inválido.", e);
        }
    }

    /** Descompacta GZip; recusa resultado acima do limite por arquivo. */
    public byte[] gunzip(byte[] compressed) {
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            return readLimited(in, maxFileBytes);
        } catch (IOException e) {
            throw new InvalidFiscalXmlException("GZip inválido ou acima do limite.", e);
        }
    }

    /**
     * Abre um payload de formato desconhecido: ZIP devolve as entradas de arquivo; GZip devolve o conteúdo;
     * qualquer outro conteúdo é devolvido como está.
     */
    public List<byte[]> open(byte[] payload) {
        if (isZip(payload)) {
            return unzip(payload);
        }
        if (isGzip(payload)) {
            return List.of(gunzip(payload));
        }
        if (payload.length > maxFileBytes) {
            throw new InvalidFiscalXmlException("Arquivo acima do limite de tamanho.");
        }
        return List.of(payload);
    }

    public List<byte[]> unzip(byte[] zip) {
        List<byte[]> files = new ArrayList<>();
        long total = 0;
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                if (files.size() >= maxEntries) {
                    throw new InvalidFiscalXmlException("ZIP com entradas acima do limite.");
                }
                byte[] content = readLimited(in, Math.min(maxFileBytes, maxTotalBytes - total));
                total += content.length;
                files.add(content);
            }
        } catch (IOException e) {
            throw new InvalidFiscalXmlException("ZIP inválido ou acima do limite.", e);
        }
        return files;
    }

    static boolean isZip(byte[] bytes) {
        return bytes.length >= 4 && bytes[0] == 0x50 && bytes[1] == 0x4b && bytes[2] == 0x03 && bytes[3] == 0x04;
    }

    static boolean isGzip(byte[] bytes) {
        return bytes.length >= 2 && (bytes[0] & 0xff) == 0x1f && (bytes[1] & 0xff) == 0x8b;
    }

    private static byte[] readLimited(InputStream in, long limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[BUFFER];
        long read = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            read += n;
            if (read > limit) {
                throw new IOException("Conteúdo expandido acima do limite.");
            }
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }
}
