package com.fiscalaudit.fiscaldocuments.xml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fiscalaudit.fiscaldocuments.domain.InvalidFiscalXmlException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

class CompressedPayloadsTest {

    private final CompressedPayloads payloads = new CompressedPayloads(1024, 4096, 3);

    @Test
    void abreGzipEmBase64ComoNoAdn() throws IOException {
        byte[] xml = "<NFSe/>".getBytes(StandardCharsets.UTF_8);
        String base64 = Base64.getEncoder().encodeToString(gzip(xml));

        assertThat(payloads.gunzip(CompressedPayloads.base64(base64))).isEqualTo(xml);
        assertThat(payloads.open(CompressedPayloads.base64(base64))).containsExactly(xml);
    }

    @Test
    void abreZipComVariosArquivos() throws IOException {
        byte[] zip = zip(new byte[][] {"a".getBytes(StandardCharsets.UTF_8), "b".getBytes(StandardCharsets.UTF_8)});

        assertThat(payloads.open(zip)).hasSize(2);
    }

    @Test
    void conteudoSemCompactacaoVoltaComoEsta() {
        byte[] xml = "<x/>".getBytes(StandardCharsets.UTF_8);

        assertThat(payloads.open(xml)).containsExactly(xml);
    }

    @Test
    void recusaZipBomb() throws IOException {
        byte[] zip = zip(new byte[][] {new byte[2000]});

        assertThatThrownBy(() -> payloads.open(zip)).isInstanceOf(InvalidFiscalXmlException.class);
    }

    @Test
    void recusaGzipAcimaDoLimite() throws IOException {
        byte[] bomb = gzip(new byte[5000]);

        assertThatThrownBy(() -> payloads.gunzip(bomb)).isInstanceOf(InvalidFiscalXmlException.class);
    }

    @Test
    void recusaZipComEntradasDemais() throws IOException {
        byte[] one = {1};
        byte[] zip = zip(new byte[][] {one, one, one, one});

        assertThatThrownBy(() -> payloads.unzip(zip)).hasMessageContaining("entradas");
    }

    @Test
    void recusaTotalExpandidoAcimaDoLimite() throws IOException {
        CompressedPayloads small = new CompressedPayloads(1000, 1500, 10);
        byte[] zip = zip(new byte[][] {new byte[900], new byte[900]});

        assertThatThrownBy(() -> small.unzip(zip)).isInstanceOf(InvalidFiscalXmlException.class);
    }

    @Test
    void recusaArquivoSemCompactacaoAcimaDoLimite() {
        assertThatThrownBy(() -> payloads.open(new byte[2000])).isInstanceOf(InvalidFiscalXmlException.class);
    }

    @Test
    void conteudosCurtosOuParecidosNaoSaoConfundidosComCompactados() {
        byte[] pk = {0x50, 0x4b, 0x05, 0x06};
        byte[] gzipQuase = {0x1f, 0x00};

        assertThat(payloads.open(new byte[] {0x50})).hasSize(1);
        assertThat(payloads.open(pk)).containsExactly(pk);
        assertThat(payloads.open(gzipQuase)).containsExactly(gzipQuase);
        assertThat(payloads.open(new byte[0])).hasSize(1);
    }

    @Test
    void recusaGzipCorrompido() {
        assertThatThrownBy(() -> payloads.gunzip(new byte[] {0x1f, (byte) 0x8b, 1, 2}))
                .isInstanceOf(InvalidFiscalXmlException.class);
    }

    @Test
    void base64ComQuebrasDeLinhaEhAceito() {
        assertThat(CompressedPayloads.base64("PE5G\r\nU2Uv\nPg==")).isEqualTo("<NFSe/>".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void recusaBase64Invalido() {
        assertThatThrownBy(() -> CompressedPayloads.base64("@@@")).isInstanceOf(InvalidFiscalXmlException.class);
    }

    @Test
    void recusaLimitesNaoPositivos() {
        assertThatThrownBy(() -> new CompressedPayloads(0, 1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThat(CompressedPayloads.defaults()).isNotNull();
    }

    private static byte[] gzip(byte[] content) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(content);
        }
        return out.toByteArray();
    }

    private static byte[] zip(byte[][] files) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("pasta/"));
            zip.closeEntry();
            for (int i = 0; i < files.length; i++) {
                zip.putNextEntry(new ZipEntry("f" + i + ".xml"));
                zip.write(files[i]);
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
