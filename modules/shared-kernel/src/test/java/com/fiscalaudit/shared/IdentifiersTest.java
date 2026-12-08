package com.fiscalaudit.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class IdentifiersTest {

    private static final String CANONICO = "3f2b8c1e-9a4d-4e7b-8c2a-1d5e6f7a8b9c";

    @Test
    void tenantEEmpresaAceitamUuidCanonico() {
        assertThat(TenantId.of(CANONICO).value()).isEqualTo(UUID.fromString(CANONICO));
        assertThat(CompanyId.of(CANONICO.toUpperCase()).toString()).isEqualTo(CANONICO);
        assertThat(TenantId.of(CANONICO).toString()).isEqualTo(CANONICO);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "1-1-1-1-1", "3f2b8c1e9a4d4e7b8c2a1d5e6f7a8b9c", "{3f2b8c1e-9a4d-4e7b-8c2a-1d5e6f7a8b9c}", "nao-e-uuid"})
    void rejeitaFormasNaoCanonicas(String entrada) {
        assertThatThrownBy(() -> TenantId.of(entrada)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> CompanyId.of(entrada)).isInstanceOf(DomainValidationException.class);
    }

    @Test
    void rejeitaUuidNulo() {
        assertThatThrownBy(() -> new TenantId(null)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> new CompanyId(null)).isInstanceOf(DomainValidationException.class);
    }

    @Test
    void geraIdentificadoresDistintos() {
        assertThat(TenantId.newId()).isNotEqualTo(TenantId.newId());
        assertThat(CompanyId.newId()).isNotEqualTo(CompanyId.newId());
    }

    @Test
    void tenantEEmpresaComMesmoUuidNaoSaoIntercambiaveis() {
        UUID uuid = UUID.randomUUID();
        Object tenant = new TenantId(uuid);
        Object empresa = new CompanyId(uuid);
        assertThat(tenant).isNotEqualTo(empresa);
    }
}
