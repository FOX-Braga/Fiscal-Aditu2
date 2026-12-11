package com.fiscalaudit.fiscaldocuments.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ChaveNfeTest {

    /** Base fictícia de 43 posições; o DV esperado foi calculado à mão abaixo. */
    private static final String BASE = "5026111122233300018155001000000042112345678";

    @Test
    void calculaDvPeloModulo11ComPesosDe2a9() {
        // Soma conferida à parte pela regra do MOC: 11 - (soma % 11), resto 0 ou 1 dá 0.
        int soma = 0;
        int peso = 2;
        for (int i = BASE.length() - 1; i >= 0; i--) {
            soma += (BASE.charAt(i) - '0') * peso;
            peso = peso == 9 ? 2 : peso + 1;
        }
        int esperado = 11 - soma % 11 >= 10 ? 0 : 11 - soma % 11;
        assertThat(ChaveNfe.digitoVerificador(BASE)).isEqualTo(esperado);
        assertThat(ChaveNfe.of(BASE + esperado).valor()).endsWith(String.valueOf(esperado));
    }

    @Test
    void decompoeAsPartesDaChave() {
        ChaveNfe chave = ChaveNfe.of(BASE + ChaveNfe.digitoVerificador(BASE));
        assertThat(chave.uf()).isEqualTo("50");
        assertThat(chave.emitente()).isEqualTo("11222333000181");
        assertThat(chave.modelo()).isEqualTo("55");
        assertThat(chave.serie()).isEqualTo(1);
        assertThat(chave.numero()).isEqualTo(42);
        assertThat(chave.tipoEmissao()).isEqualTo('1');
    }

    @Test
    void recusaDvErrado() {
        int certo = ChaveNfe.digitoVerificador(BASE);
        assertThatThrownBy(() -> ChaveNfe.of(BASE + (certo + 1) % 10))
                .isInstanceOf(InvalidFiscalXmlException.class).hasMessageContaining("Dígito verificador");
    }

    @Test
    void recusaFormatoInvalido() {
        assertThatThrownBy(() -> ChaveNfe.of("123")).isInstanceOf(InvalidFiscalXmlException.class);
        assertThatThrownBy(() -> ChaveNfe.of(BASE.replace("50261", "5026a") + "0")).isInstanceOf(InvalidFiscalXmlException.class);
        // letra fora das 12 primeiras posições do CNPJ
        String letraNoNumero = BASE.substring(0, 30) + "A" + BASE.substring(31);
        assertThatThrownBy(() -> ChaveNfe.of(letraNoNumero + "0")).isInstanceOf(InvalidFiscalXmlException.class);
    }

    @Test
    void aceitaCnpjAlfanumericoComValorAsciiMenos48() {
        // CNPJ alfanumérico fictício nas posições 7 a 18 (NT Conjunta 2025.001: A = 17, B = 18...).
        String base = "502611" + "12ABC34501DE" + "35" + "55001000000042112345678";
        int dv = ChaveNfe.digitoVerificador(base);
        int soma = 0;
        int peso = 2;
        for (int i = base.length() - 1; i >= 0; i--) {
            soma += ((int) base.charAt(i) - 48) * peso;
            peso = peso == 9 ? 2 : peso + 1;
        }
        assertThat(dv).isEqualTo(soma % 11 < 2 ? 0 : 11 - soma % 11);
        assertThat(ChaveNfe.of(base + dv).emitente()).isEqualTo("12ABC34501DE35");
    }
}
