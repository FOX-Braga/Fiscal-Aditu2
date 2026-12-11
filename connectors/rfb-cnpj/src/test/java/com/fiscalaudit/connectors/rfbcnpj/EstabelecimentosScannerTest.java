package com.fiscalaudit.connectors.rfbcnpj;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fiscalaudit.shared.Cnpj;
import com.fiscalaudit.shared.DomainValidationException;
import com.fiscalaudit.shared.SituacaoCadastral;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Linhas fictícias montadas conforme o layout oficial de ESTABELECIMENTOS (30 campos). Os CNPJs
 * são números de exemplo com dígitos válidos, não empresas da carteira:
 * <ul>
 *   <li>{@code 11.222.333/0001-81} e a filial {@code 11.222.333/0002-62} (DV calculado à parte);</li>
 *   <li>{@code 33.000.167/0001-01};</li>
 *   <li>{@code 12.ABC.345/01DE-35}, exemplo alfanumérico divulgado pela Receita Federal.</li>
 * </ul>
 */
class EstabelecimentosScannerTest {

    private static final Cnpj MATRIZ_A = Cnpj.of("11222333000181");
    private static final Cnpj FILIAL_A = Cnpj.of("11222333000262");
    private static final Cnpj EMPRESA_B = Cnpj.of("33000167000101");
    private static final Cnpj ALFANUMERICO = Cnpj.of("12ABC34501DE35");

    @Test
    void identificaAtivaEBaixadaPeloCodigoOficial() throws IOException {
        ResultadoSituacoes resultado = ler(Set.of(MATRIZ_A, EMPRESA_B),
                linha(MATRIZ_A, "02", "20050103", "00", false),
                linha(EMPRESA_B, "08", "20240930", "01", false));

        assertThat(resultado.completo()).isTrue();
        assertThat(resultado.situacaoDe(MATRIZ_A)).isEqualTo(SituacaoCadastral.ATIVA);
        assertThat(resultado.situacaoDe(EMPRESA_B)).isEqualTo(SituacaoCadastral.BAIXADA);
        assertThat(resultado.registroDe(EMPRESA_B)).hasValueSatisfying(r -> {
            assertThat(r.codigoSituacao()).isEqualTo("08");
            assertThat(r.dataSituacao()).isEqualTo("20240930");
            assertThat(r.motivoSituacao()).isEqualTo("01");
        });
        assertThat(resultado.naoEncontrados()).isEmpty();
        assertThat(resultado.linhasLidas()).isEqualTo(2);
    }

    @Test
    void aceitaCamposEntreAspasComSeparadorEAspasInternas() throws IOException {
        String linha = linha(MATRIZ_A, "08", "20231231", "01", true)
                .replace("\"FANTASIA FICTICIA\"", "\"NOME; COM \"\"ASPAS\"\"\"");

        ResultadoSituacoes resultado = ler(Set.of(MATRIZ_A), linha);

        assertThat(resultado.completo()).isTrue();
        assertThat(resultado.situacaoDe(MATRIZ_A)).isEqualTo(SituacaoCadastral.BAIXADA);
    }

    @Test
    void ignoraEmpresasForaDaCarteiraInclusiveFilialDaMesmaRaiz() throws IOException {
        ResultadoSituacoes resultado = ler(Set.of(MATRIZ_A),
                linha(EMPRESA_B, "08", "20240930", "01", false),
                linha(FILIAL_A, "08", "20240930", "01", false),
                linha(MATRIZ_A, "2", "20050103", "00", false));

        assertThat(resultado.situacoes()).containsOnlyKeys(MATRIZ_A);
        assertThat(resultado.situacaoDe(MATRIZ_A)).isEqualTo(SituacaoCadastral.ATIVA);
        assertThat(resultado.situacaoDe(FILIAL_A)).isEqualTo(SituacaoCadastral.DESCONHECIDA);
        assertThat(resultado.completo()).isTrue();
    }

    @Test
    void reconheceCnpjAlfanumerico() throws IOException {
        ResultadoSituacoes resultado = ler(Set.of(ALFANUMERICO), linha(ALFANUMERICO, "3", "20260101", "00", false));

        assertThat(resultado.situacaoDe(ALFANUMERICO)).isEqualTo(SituacaoCadastral.SUSPENSA);
    }

    @Test
    void cnpjAusenteNaoEhConsideradoAtivo() throws IOException {
        ResultadoSituacoes resultado = ler(Set.of(MATRIZ_A, EMPRESA_B), linha(MATRIZ_A, "02", "20050103", "00", false));

        assertThat(resultado.naoEncontrados()).containsExactly(EMPRESA_B);
        assertThat(resultado.situacaoDe(EMPRESA_B)).isEqualTo(SituacaoCadastral.DESCONHECIDA);
        assertThat(resultado.situacaoDe(EMPRESA_B).ativa()).isFalse();
    }

    @Test
    void cnpjRepetidoFicaDesconhecido() throws IOException {
        ResultadoSituacoes resultado = ler(Set.of(MATRIZ_A),
                linha(MATRIZ_A, "02", "20050103", "00", false),
                linha(MATRIZ_A, "08", "20240930", "01", false),
                linha(MATRIZ_A, "02", "20050103", "00", false));

        assertThat(resultado.repetidos()).containsExactly(MATRIZ_A);
        assertThat(resultado.situacoes()).isEmpty();
        assertThat(resultado.naoEncontrados()).isEmpty();
        assertThat(resultado.situacaoDe(MATRIZ_A)).isEqualTo(SituacaoCadastral.DESCONHECIDA);
    }

    @Test
    void codigoForaDaTabelaFicaDesconhecido() throws IOException {
        ResultadoSituacoes resultado = ler(Set.of(MATRIZ_A), linha(MATRIZ_A, "05", "20050103", "00", false));

        assertThat(resultado.registroDe(MATRIZ_A)).hasValueSatisfying(
                r -> assertThat(r.situacao()).isEqualTo(SituacaoCadastral.DESCONHECIDA));
    }

    @Test
    void linhaForaDoLayoutTornaALeituraIncompletaETudoDesconhecido() throws IOException {
        ResultadoSituacoes resultado = ler(Set.of(MATRIZ_A),
                linha(MATRIZ_A, "02", "20050103", "00", false),
                "11222333;0001;81;1;CAMPOS A MENOS");

        assertThat(resultado.linhasRejeitadas()).isEqualTo(1);
        assertThat(resultado.completo()).isFalse();
        assertThat(resultado.registroDe(MATRIZ_A)).isPresent();
        assertThat(resultado.situacaoDe(MATRIZ_A)).isEqualTo(SituacaoCadastral.DESCONHECIDA);
    }

    @Test
    void rejeitaAspasMalformadas() throws IOException {
        String semFechamento = linha(EMPRESA_B, "02", "", "", true).replace("\"FANTASIA FICTICIA\"", "\"SEM FIM");
        String aspasNoMeio = linha(EMPRESA_B, "02", "", "", false).replace("FANTASIA FICTICIA", "MEIO\"ASPAS");
        String lixoAposAspas = linha(EMPRESA_B, "02", "", "", true).replace("\"FANTASIA FICTICIA\"", "\"X\"Y");

        ResultadoSituacoes resultado = ler(Set.of(MATRIZ_A), semFechamento, aspasNoMeio, lixoAposAspas);

        assertThat(resultado.linhasRejeitadas()).isEqualTo(3);
    }

    @Test
    void rejeitaCnpjInvalidoNaRaizDaCarteira() throws IOException {
        ResultadoSituacoes resultado = ler(Set.of(MATRIZ_A),
                campos("11222333", "0001", "99", "02"),
                campos("11222333", "001", "81", "02"));

        assertThat(resultado.linhasRejeitadas()).isEqualTo(2);
        assertThat(resultado.situacoes()).isEmpty();
    }

    @Test
    void rejeitaLinhaLongaDemaisSemPerderAsSeguintes() throws IOException {
        String enorme = "X".repeat(EstabelecimentosScanner.MAX_CARACTERES_LINHA + 10);

        ResultadoSituacoes resultado = ler(Set.of(MATRIZ_A), enorme, linha(MATRIZ_A, "08", "20240930", "01", false));

        assertThat(resultado.linhasLidas()).isEqualTo(2);
        assertThat(resultado.linhasRejeitadas()).isEqualTo(1);
        assertThat(resultado.registroDe(MATRIZ_A).orElseThrow().situacao()).isEqualTo(SituacaoCadastral.BAIXADA);
    }

    @Test
    void rejeitaLinhaLongaDemaisNoFimDoArquivo() throws IOException {
        EstabelecimentosScanner scanner = new EstabelecimentosScanner(Set.of(MATRIZ_A));
        scanner.ler(new StringReader("X".repeat(EstabelecimentosScanner.MAX_CARACTERES_LINHA + 1)));

        assertThat(scanner.resultado().linhasRejeitadas()).isEqualTo(1);
    }

    @Test
    void aceitaCrLfBomEUltimaLinhaSemQuebra() throws IOException {
        EstabelecimentosScanner scanner = new EstabelecimentosScanner(Set.of(MATRIZ_A, EMPRESA_B));
        scanner.ler(new StringReader("﻿" + linha(MATRIZ_A, "02", "20050103", "00", true) + "\r\n"
                + linha(EMPRESA_B, "08", "20240930", "01", true)));

        ResultadoSituacoes resultado = scanner.resultado();
        assertThat(resultado.completo()).isTrue();
        assertThat(resultado.situacaoDe(MATRIZ_A)).isEqualTo(SituacaoCadastral.ATIVA);
        assertThat(resultado.situacaoDe(EMPRESA_B)).isEqualTo(SituacaoCadastral.BAIXADA);
    }

    @Test
    void acumulaVariosArquivosDaMesmaBase() throws IOException {
        EstabelecimentosScanner scanner = new EstabelecimentosScanner(Set.of(MATRIZ_A, EMPRESA_B));
        scanner.ler(new StringReader(linha(MATRIZ_A, "02", "20050103", "00", false) + "\n"));
        scanner.ler(new StringReader(linha(EMPRESA_B, "04", "20220101", "63", false) + "\n"));

        ResultadoSituacoes resultado = scanner.resultado();
        assertThat(resultado.linhasLidas()).isEqualTo(2);
        assertThat(resultado.situacaoDe(EMPRESA_B)).isEqualTo(SituacaoCadastral.INAPTA);
    }

    @Test
    void arquivoVazioNaoProduzLeituraCompleta() throws IOException {
        ResultadoSituacoes resultado = ler(Set.of(MATRIZ_A));

        assertThat(resultado.completo()).isFalse();
        assertThat(resultado.situacaoDe(MATRIZ_A)).isEqualTo(SituacaoCadastral.DESCONHECIDA);
    }

    @Test
    void ordemDasLinhasNaoAlteraOResultado() throws IOException {
        String[] linhas = {
            linha(MATRIZ_A, "02", "20050103", "00", false),
            linha(EMPRESA_B, "08", "20240930", "01", false),
            linha(FILIAL_A, "04", "20220101", "63", false),
        };
        ResultadoSituacoes original = ler(Set.of(MATRIZ_A, EMPRESA_B), linhas);
        List<String> invertidas = new ArrayList<>(List.of(linhas));
        Collections.reverse(invertidas);

        ResultadoSituacoes invertido = ler(Set.of(MATRIZ_A, EMPRESA_B), invertidas.toArray(String[]::new));

        assertThat(invertido).isEqualTo(original);
    }

    @Test
    void exigeCarteiraNaoVazia() {
        assertThatThrownBy(() -> new EstabelecimentosScanner(Set.of()))
                .isInstanceOf(DomainValidationException.class);
    }

    @Test
    void separarContaCampoVazioNoFim() {
        List<String> destino = new ArrayList<>();

        assertThat(EstabelecimentosScanner.separar("a;\"b\";", destino, 3)).isEqualTo(3);
        assertThat(destino).containsExactly("a", "b", "");
    }

    private static ResultadoSituacoes ler(Set<Cnpj> carteira, String... linhas) throws IOException {
        EstabelecimentosScanner scanner = new EstabelecimentosScanner(carteira);
        scanner.ler(new StringReader(linhas.length == 0 ? "" : String.join("\n", linhas) + "\n"));
        return scanner.resultado();
    }

    /** Linha completa com 30 campos. Os campos que não interessam recebem valores fictícios. */
    private static String linha(Cnpj cnpj, String situacao, String data, String motivo, boolean aspas) {
        String v = cnpj.value();
        String[] c = new String[EstabelecimentosScanner.COLUNAS];
        java.util.Arrays.fill(c, "");
        c[0] = v.substring(0, 8);
        c[1] = v.substring(8, 12);
        c[2] = v.substring(12);
        c[3] = "1";
        c[4] = "FANTASIA FICTICIA";
        c[5] = situacao;
        c[6] = data;
        c[7] = motivo;
        c[19] = "MS";
        c[27] = "teste@exemplo.invalid";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < c.length; i++) {
            if (i > 0) {
                sb.append(';');
            }
            sb.append(aspas ? "\"" + c[i] + "\"" : c[i]);
        }
        return sb.toString();
    }

    private static String campos(String basico, String ordem, String dv, String situacao) {
        String[] c = new String[EstabelecimentosScanner.COLUNAS];
        java.util.Arrays.fill(c, "");
        c[0] = basico;
        c[1] = ordem;
        c[2] = dv;
        c[5] = situacao;
        return String.join(";", c);
    }
}
