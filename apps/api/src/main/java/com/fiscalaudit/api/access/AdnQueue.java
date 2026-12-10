package com.fiscalaudit.api.access;

import java.nio.file.Path;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.UUID;

/** Leitura incremental da fila do ADN por empresa (ADR-016): base exportada ao worker e documentos novos gravados. */
interface AdnQueue {

    /**
     * Grava em {@code file} o cursor e os documentos guardados que podem ser do mês (NFS-e do mês por competência ou
     * emissão, NFS-e ainda não lidas e os cancelamentos delas). Devolve o cursor exportado.
     */
    long export(UUID company, YearMonth month, ZoneId zone, Path file);

    /**
     * Grava os documentos novos até a última marca de página e avança o cursor na mesma transação. Documentos depois
     * da última marca (worker interrompido) são descartados e serão lidos de novo.
     */
    Ingested ingest(UUID company, long exportedCursor, Path file);

    /** Documentos gravados, documentos descartados por estarem depois da última página e o cursor resultante. */
    record Ingested(int stored, int discarded, long cursor) {
    }
}
