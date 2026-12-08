package com.fiscalaudit.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Vetores de teste:
 * <ul>
 *   <li>{@code 11.222.333/0001-81}: exemplo numérico amplamente usado em documentação.</li>
 *   <li>{@code 12.ABC.345/01DE-35}: exemplo de CNPJ alfanumérico divulgado pela Receita Federal.</li>
 *   <li>{@code 33.000.167/0001-01}: dígitos calculados de forma independente (script Python).</li>
 * </ul>
 * São números de exemplo, não empresas da carteira.
 */
class CnpjTest {

    @ParameterizedTest
    @ValueSource(strings = {"11222333000181", "11.222.333/0001-81", " 11.222.333/0001-81 ", "11 222 333 0001 81"})
    void aceitaCnpjNumericoComOuSemMascara(String entrada) {
        assertThat(Cnpj.of(entrada).value()).isEqualTo("11222333000181");
    }

    @ParameterizedTest
    @ValueSource(strings = {"12ABC34501DE35", "12.ABC.345/01DE-35", "12.abc.345/01de-35"})
    void aceitaCnpjAlfanumerico(String entrada) {
        assertThat(Cnpj.of(entrada).value()).isEqualTo("12ABC34501DE35");
    }

    @Test
    void preservaZerosAEsquerda() {
        Cnpj cnpj = Cnpj.of("33.000.167/0001-01");
        assertThat(cnpj.value()).isEqualTo("33000167000101").hasSize(14);
    }

    @Test
    void formataComMascara() {
        assertThat(Cnpj.of("12ABC34501DE35").formatted()).isEqualTo("12.ABC.345/01DE-35");
        assertThat(Cnpj.of("11222333000181").formatted()).isEqualTo("11.222.333/0001-81");
    }

    @Test
    void comparaRaiz() {
        Cnpj matriz = Cnpj.of("11222333000181");
        assertThat(matriz.root()).isEqualTo("11222333");
        assertThat(matriz.sameRootAs(Cnpj.of("11.222.333/0001-81"))).isTrue();
        assertThat(matriz.sameRootAs(Cnpj.of("33000167000101"))).isFalse();
        assertThat(matriz.sameRootAs(null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "11222333000182",      // segundo dígito errado
        "11222333000191",      // primeiro dígito errado
        "12ABC34501DE36",      // alfanumérico com dígito errado
        "12ABC34501DEA5",      // dígito verificador não numérico
        "1122233300018",       // 13 posições
        "112223330001811",     // 15 posições
        "11_222_333_0001_81",  // separador não reconhecido
        "",
        "00000000000000",      // repetido (dígitos matematicamente válidos)
        "11111111111111"
    })
    void rejeitaCnpjInvalido(String entrada) {
        assertThatThrownBy(() -> Cnpj.of(entrada)).isInstanceOf(DomainValidationException.class);
        assertThat(Cnpj.isValid(entrada)).isFalse();
    }

    @Test
    void rejeitaNuloSemExporEntradaNaMensagem() {
        assertThatThrownBy(() -> Cnpj.of(null)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> Cnpj.of("11222333000182"))
                .hasMessageNotContaining("11222333000182");
    }

    @Test
    void isValidReconheceValido() {
        assertThat(Cnpj.isValid("12.ABC.345/01DE-35")).isTrue();
    }

    @Test
    void igualdadePorValorNormalizado() {
        Cnpj a = Cnpj.of("11.222.333/0001-81");
        Cnpj b = Cnpj.of("11222333000181");
        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
        assertThat(a.toString()).isEqualTo("11222333000181");
        assertThat(a).isNotEqualTo("11222333000181");
    }
}
