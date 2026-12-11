package com.fiscalaudit.fiscaldocuments.xml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fiscalaudit.fiscaldocuments.domain.InvalidFiscalXmlException;
import com.fiscalaudit.fiscaldocuments.domain.NfeDocument;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class NfeParserTest {

    private final NfeParser parser = new NfeParser();

    @Test
    void leNfeProcComProtocolo() {
        byte[] xml = SyntheticNfe.nfeProc(42);
        NfeDocument nota = parser.nota(xml);
        assertThat(parser.tipo(xml)).isEqualTo(NfeParser.Tipo.NOTA);
        assertThat(nota.chave().valor()).isEqualTo(SyntheticNfe.chave(42));
        assertThat(nota.numero()).isEqualTo(42);
        assertThat(nota.serie()).isEqualTo(1);
        assertThat(nota.emitente()).isEqualTo(SyntheticNfe.EMITENTE);
        assertThat(nota.emitenteUf()).isEqualTo("MS");
        assertThat(nota.destinatario()).isEqualTo(SyntheticNfe.DESTINATARIO);
        assertThat(nota.destinatarioUf()).isEqualTo("MT");
        assertThat(nota.valorTotal()).isEqualByComparingTo(new BigDecimal("1234.56"));
        assertThat(nota.valorTotal().scale()).isEqualTo(2);
        assertThat(nota.tipoOperacao()).isEqualTo(1);
        assertThat(nota.statusProtocolo()).isEqualTo(100);
        assertThat(nota.situacaoDoProtocolo()).isEqualTo(NfeDocument.Situacao.AUTORIZADA);
        assertThat(nota.sha256()).isEqualTo(NfseNacionalParser.sha256(xml)).hasSize(64);
    }

    @Test
    void notaSemProtocoloEDenegada() {
        assertThat(parser.nota(SyntheticNfe.nfeProc(SyntheticNfe.chave(7), "2026-11-10T09:15:00-04:00", "10.00", null))
                .situacaoDoProtocolo()).isEqualTo(NfeDocument.Situacao.SEM_PROTOCOLO);
        assertThat(parser.nota(SyntheticNfe.nfeProc(SyntheticNfe.chave(8), "2026-11-10T09:15:00-04:00", "10.00", "302"))
                .situacaoDoProtocolo()).isEqualTo(NfeDocument.Situacao.DENEGADA);
    }

    @Test
    void recusaOutroModeloENumeroQueNaoConfereComAChave() {
        byte[] nfce = SyntheticNfe.nfeProc(SyntheticNfe.chave(SyntheticNfe.EMITENTE, "65", 9), "2026-11-10T09:15:00-04:00", "5.00", "100");
        assertThatThrownBy(() -> parser.nota(nfce)).isInstanceOf(InvalidFiscalXmlException.class).hasMessageContaining("modelo 65");
        String adulterado = new String(SyntheticNfe.nfeProc(10), StandardCharsets.UTF_8).replace("<nNF>10</nNF>", "<nNF>11</nNF>");
        assertThatThrownBy(() -> parser.nota(adulterado.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(InvalidFiscalXmlException.class).hasMessageContaining("não conferem com a chave");
    }

    @Test
    void recusaProtocoloDeOutraChaveEValorForaDoFormato() {
        String outra = SyntheticNfe.chave(99);
        String xml = new String(SyntheticNfe.nfeProc(11), StandardCharsets.UTF_8)
                .replace("<chNFe>" + SyntheticNfe.chave(11) + "</chNFe>", "<chNFe>" + outra + "</chNFe>");
        assertThatThrownBy(() -> parser.nota(xml.getBytes(StandardCharsets.UTF_8))).hasMessageContaining("outra chave");
        byte[] virgula = SyntheticNfe.nfeProc(SyntheticNfe.chave(12), "2026-11-10T09:15:00-04:00", "1234,56", "100");
        assertThatThrownBy(() -> parser.nota(virgula)).hasMessageContaining("vNF");
    }

    @Test
    void leEventoDeCancelamentoRegistrado() {
        String chave = SyntheticNfe.chave(42);
        var evento = parser.evento(SyntheticNfe.procEvento(chave, "110111", "135"));
        assertThat(parser.tipo(SyntheticNfe.procEvento(chave, "110111", "135"))).isEqualTo(NfeParser.Tipo.EVENTO);
        assertThat(evento.chave().valor()).isEqualTo(chave);
        assertThat(evento.tipo()).isEqualTo("110111");
        assertThat(evento.cancelamentoRegistrado()).isTrue();
        assertThat(parser.evento(SyntheticNfe.procEvento(chave, "110111", "573")).cancelamentoRegistrado()).isFalse();
        // Evento desconhecido (Reforma Tributária) é lido e nunca vira cancelamento.
        assertThat(parser.evento(SyntheticNfe.procEvento(chave, "112110", "135")).cancelamentoRegistrado()).isFalse();
    }

    @Test
    void situacoesPeloCodigoDoProtocolo() {
        String dh = "2026-11-10T09:15:00-04:00";
        assertThat(parser.nota(SyntheticNfe.nfeProc(SyntheticNfe.chave(20), dh, "1.00", "150")).situacaoDoProtocolo())
                .isEqualTo(NfeDocument.Situacao.AUTORIZADA);
        assertThat(parser.nota(SyntheticNfe.nfeProc(SyntheticNfe.chave(21), dh, "1.00", "110")).situacaoDoProtocolo())
                .isEqualTo(NfeDocument.Situacao.DENEGADA);
        assertThat(parser.nota(SyntheticNfe.nfeProc(SyntheticNfe.chave(22), dh, "1.00", "204")).situacaoDoProtocolo())
                .isEqualTo(NfeDocument.Situacao.OUTRA);
    }

    @Test
    void emitenteCpfENotaSemDestinatario() {
        String cpf = "00012345678909";
        String chave = SyntheticNfe.chave(cpf, "55", 30);
        String xml = new String(SyntheticNfe.nfeProc(chave, "2026-11-10T09:15:00-04:00", "9.99", "100"), StandardCharsets.UTF_8)
                .replace("<CNPJ>" + cpf + "</CNPJ>", "<CPF>12345678909</CPF>")
                .replaceAll("<dest>.*?</dest>", "");
        NfeDocument nota = parser.nota(xml.getBytes(StandardCharsets.UTF_8));
        assertThat(nota.emitente()).isEqualTo("12345678909");
        assertThat(nota.destinatario()).isNull();
        assertThat(nota.destinatarioNome()).isNull();
    }

    @Test
    void recusaCamposObrigatoriosAusentesOuForaDoFormato() {
        String base = new String(SyntheticNfe.nfeProc(31), StandardCharsets.UTF_8);
        assertThatThrownBy(() -> parser.nota(base.replace("2026-11-10T09:15:00-04:00</dhEmi>", "10/11/2026</dhEmi>")
                .getBytes(StandardCharsets.UTF_8))).hasMessageContaining("dhEmi");
        assertThatThrownBy(() -> parser.nota(base.replaceAll("<emit><CNPJ>\\d+</CNPJ>", "<emit>")
                .getBytes(StandardCharsets.UTF_8))).hasMessageContaining("emitente");
        assertThatThrownBy(() -> parser.nota(base.replace("<tpNF>1</tpNF>", "").getBytes(StandardCharsets.UTF_8)))
                .hasMessageContaining("tpNF");
        assertThatThrownBy(() -> parser.nota(base.replace("Id=\"NFe", "Id=\"CTe").getBytes(StandardCharsets.UTF_8)))
                .hasMessageContaining("Id da NF-e");
        assertThatThrownBy(() -> parser.nota(base.replace("<serie>1</serie>", "<serie>A</serie>").getBytes(StandardCharsets.UTF_8)))
                .hasMessageContaining("serie");
    }

    @Test
    void raizEsperadaEmCadaLeitura() {
        String chave = SyntheticNfe.chave(40);
        assertThatThrownBy(() -> parser.nota(SyntheticNfe.procEvento(chave, "110111", "135"))).hasMessageContaining("não é uma NF-e");
        assertThatThrownBy(() -> parser.evento(SyntheticNfe.nfeProc(40))).hasMessageContaining("não é um evento");
        byte[] outroNamespace = "<nfeProc xmlns=\"urn:outro\"/>".getBytes(StandardCharsets.UTF_8);
        assertThat(parser.tipo(outroNamespace)).isEqualTo(NfeParser.Tipo.OUTRO);
        assertThatThrownBy(() -> parser.nota(outroNamespace)).hasMessageContaining("namespace");
    }

    @Test
    void eventoSemRetornoOuComRetornoDeOutraChave() {
        String chave = SyntheticNfe.chave(41);
        String proc = new String(SyntheticNfe.procEvento(chave, "110111", "136"), StandardCharsets.UTF_8);
        assertThat(parser.evento(proc.getBytes(StandardCharsets.UTF_8)).cancelamentoRegistrado()).isTrue();
        String semRetorno = proc.replaceAll("(?s)<retEvento.*</retEvento>", "");
        var evento = parser.evento(semRetorno.getBytes(StandardCharsets.UTF_8));
        assertThat(evento.statusRegistro()).isNull();
        assertThat(evento.registrado()).isFalse();
        String soEvento = proc.replaceAll("(?s).*?(<evento .*</evento>).*", "$1")
                .replace("<evento versao", "<evento xmlns=\"http://www.portalfiscal.inf.br/nfe\" versao");
        assertThat(parser.tipo(soEvento.getBytes(StandardCharsets.UTF_8))).isEqualTo(NfeParser.Tipo.EVENTO);
        assertThat(parser.evento(soEvento.getBytes(StandardCharsets.UTF_8)).sequencia()).isEqualTo(1);
        String outra = proc.replace("<xMotivo>Evento registrado e vinculado a NF-e</xMotivo><chNFe>" + chave,
                "<xMotivo>x</xMotivo><chNFe>" + SyntheticNfe.chave(42));
        assertThatThrownBy(() -> parser.evento(outra.getBytes(StandardCharsets.UTF_8))).hasMessageContaining("outra chave");
    }

    @Test
    void xmlComDtdEDeOutroLeiauteNaoSaoNfe() {
        byte[] xxe = """
                <?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///c:/windows/win.ini">]>
                <nfeProc xmlns="http://www.portalfiscal.inf.br/nfe">&e;</nfeProc>""".getBytes(StandardCharsets.UTF_8);
        assertThat(parser.tipo(xxe)).isEqualTo(NfeParser.Tipo.OUTRO);
        assertThatThrownBy(() -> parser.nota(xxe)).isInstanceOf(InvalidFiscalXmlException.class);
        assertThat(parser.tipo(SyntheticNfse.xml(1))).isEqualTo(NfeParser.Tipo.OUTRO);
        assertThat(parser.tipo("<resNFe xmlns=\"http://www.portalfiscal.inf.br/nfe\"/>".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(NfeParser.Tipo.OUTRO);
    }
}
