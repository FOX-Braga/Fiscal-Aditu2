package com.fiscalaudit.connectors.adn;

import com.fiscalaudit.shared.Cnpj;

/** Origem das páginas de distribuição; implementada pelo {@link AdnDistributionClient}. */
@FunctionalInterface
public interface DistributionSource {

    DistributionPage fetch(long nsu, Cnpj cnpjConsulta, boolean lote);
}
