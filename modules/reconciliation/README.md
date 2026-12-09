# reconciliation

Motor determinístico de comparação nota a nota (`ReconciliationEngine`), sem framework.

- Identidade: chave de acesso. Valor, número ou data nunca identificam um documento sozinhos.
- Compara número, prestador, tomador, data de emissão, competência, valor do serviço, valor líquido e situação (cancelada). Valores com `BigDecimal.compareTo`.
- Ausente no destino gera alerta; nota cancelada na referência e ausente no destino é informativa.
- Nota só no destino gera alerta para investigação. Nada é excluído.
- Fonte incompleta torna o resultado `INCONCLUSIVA`: as diferenças são provisórias e a auditoria não fecha.
- A ordem dos documentos não altera o resultado.

Testes: `mvnw -pl modules/reconciliation -am verify`. Dados fictícios.
