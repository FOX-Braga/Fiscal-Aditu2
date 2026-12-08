import type {
  AuditRun,
  Company,
  Discrepancy,
  FiscalDocument,
  HistoryEntry,
  Integration,
  RecoveryAttempt,
  RecoveryJob,
  Session,
  SourceId,
} from '../../domain/schemas';
import { withCheckDigits } from '../../lib/cnpj';
import { fromCents, toCents } from '../../lib/decimal';
import { createRandom, type Random } from '../../lib/prng';

/*
 * MASSA DE DEMONSTRAÇÃO — DADOS FICTÍCIOS.
 *
 * Nenhum dado aqui é real. Empresas, CNPJs, chaves, valores e hashes são
 * gerados de forma determinística (semente fixa). Os CNPJs começam com
 * "DEMO" (formato alfanumérico) justamente para nunca coincidirem com um
 * CNPJ real. Os números da Empresa A seguem o cenário obrigatório do
 * CLAUDE.md, seção 18.
 */

export const DEMO_COMPETENCE = '2026-11';
const PREVIOUS_COMPETENCE = '2026-10';
const DEMO_USER = 'Ana Ribeiro (demonstração)';

/** 07/12/2026 06:00 em Brasília. */
const T0 = Date.parse('2026-12-07T06:00:00-03:00');
const ts = (minutesAfterT0: number): string => new Date(T0 + minutesAfterT0 * 60_000).toISOString();

export interface DemoState {
  session: Session;
  companies: Company[];
  audits: AuditRun[];
  discrepancies: Discrepancy[];
  recoveries: RecoveryJob[];
  integrations: Integration[];
  history: HistoryEntry[];
}

interface CompanySeed {
  letter: string;
  name: string;
  municipality: string;
  uf: string;
  certificate: Company['certificate'];
  monitoring: Company['monitoring'];
  blockedReason?: string;
}

const COMPANY_SEEDS: CompanySeed[] = [
  {
    letter: 'A',
    name: 'Empresa Demonstrativa A Serviços Ltda',
    municipality: 'São Paulo',
    uf: 'SP',
    certificate: { status: 'VALIDO', validUntil: '2027-08-14', holder: 'EMPRESA' },
    monitoring: 'ATIVO',
  },
  {
    letter: 'B',
    name: 'Empresa Demonstrativa B Engenharia Ltda',
    municipality: 'Campinas',
    uf: 'SP',
    certificate: { status: 'EXPIRANDO', validUntil: '2026-12-29', holder: 'EMPRESA' },
    monitoring: 'ATIVO',
  },
  {
    letter: 'C',
    name: 'Empresa Demonstrativa C Consultoria Ltda',
    municipality: 'Belo Horizonte',
    uf: 'MG',
    certificate: { status: 'VALIDO', validUntil: '2027-03-02', holder: 'ESCRITORIO_PROCURACAO' },
    monitoring: 'ATIVO',
  },
  {
    letter: 'D',
    name: 'Empresa Demonstrativa D Comércio e Serviços Ltda',
    municipality: 'Curitiba',
    uf: 'PR',
    certificate: { status: 'EXPIRADO', validUntil: '2026-11-30', holder: 'EMPRESA' },
    monitoring: 'BLOQUEADO',
    blockedReason: 'Certificado digital expirado em 30/11/2026.',
  },
  {
    letter: 'E',
    name: 'Empresa Demonstrativa E Tecnologia Ltda',
    municipality: 'Recife',
    uf: 'PE',
    certificate: { status: 'VALIDO', validUntil: '2027-05-20', holder: 'ESCRITORIO_PROCURACAO' },
    monitoring: 'ATIVO',
  },
  {
    letter: 'F',
    name: 'Empresa Demonstrativa F Saúde Ltda',
    municipality: 'Porto Alegre',
    uf: 'RS',
    certificate: { status: 'VALIDO', validUntil: '2027-10-01', holder: 'EMPRESA' },
    monitoring: 'ATIVO',
  },
];

const companyId = (letter: string): string => `emp-demo-${letter.toLowerCase()}`;
const auditId = (letter: string, competence: string): string =>
  `aud-${letter.toLowerCase()}-${competence.replace('-', '')}`;

function buildCompany(seed: CompanySeed): Company {
  const company: Company = {
    id: companyId(seed.letter),
    name: seed.name,
    cnpj: withCheckDigits(`DEMO${seed.letter}0000001`),
    municipality: seed.municipality,
    uf: seed.uf,
    monitoring: seed.monitoring,
    certificate: seed.certificate,
    lastAuditId: auditId(seed.letter, DEMO_COMPETENCE),
    openDiscrepancies: 0,
  };
  if (seed.blockedReason) company.blockedReason = seed.blockedReason;
  return company;
}

class Builder {
  readonly rng: Random;
  readonly discrepancies: Discrepancy[] = [];
  readonly recoveries: RecoveryJob[] = [];
  readonly history: HistoryEntry[] = [];
  private seq = 0;
  private noteNumber = 1000;

  constructor(seed: number) {
    this.rng = createRandom(seed);
  }

  nextId(prefix: string): string {
    this.seq += 1;
    return `${prefix}-${String(this.seq).padStart(4, '0')}`;
  }

  correlation(): string {
    return `corr-${this.rng.hex(12)}`;
  }

  document(company: Company, overrides: Partial<FiscalDocument> = {}): FiscalDocument {
    this.noteNumber += this.rng.int(1, 7);
    const day = this.rng.int(1, 30);
    return {
      accessKey: this.rng.digits(50),
      number: String(this.noteNumber),
      issuedAt: new Date(Date.UTC(2026, 10, day, this.rng.int(11, 21), this.rng.int(0, 59))).toISOString(),
      providerCnpj: company.cnpj,
      providerName: company.name,
      takerName: `Tomador Fictício ${this.rng.int(100, 999)} Ltda`,
      municipality: `${company.municipality}/${company.uf}`,
      amount: fromCents(BigInt(this.rng.int(15_000, 4_800_000))),
      situation: 'NORMAL',
      ...overrides,
    };
  }

  log(entry: Omit<HistoryEntry, 'id' | 'correlationId'>): void {
    this.history.push({ id: this.nextId('hist'), correlationId: this.correlation(), ...entry });
  }

  discrepancy(input: Omit<Discrepancy, 'id'>): Discrepancy {
    const item: Discrepancy = { id: this.nextId('div'), ...input };
    this.discrepancies.push(item);
    return item;
  }

  attempts(steps: Array<[SourceId, RecoveryAttempt['outcome'], string]>, startMinute: number): RecoveryAttempt[] {
    return steps.map(([source, outcome, detail], index) => ({
      order: index + 1,
      source,
      at: ts(startMinute + index * 2),
      outcome,
      detail,
    }));
  }

  validXml(source: SourceId, minute: number, failing?: { check: 'ASSINATURA' | 'XSD'; detail: string }) {
    const checks: Array<[NonNullable<RecoveryJob['xml']>['validations'][number]['check'], string]> = [
      ['PARSER_SEGURO', 'Lido sem DTD e sem entidades externas.'],
      ['XSD', 'Estrutura conforme o leiaute da NFS-e (validação simulada).'],
      ['IDENTIDADE', 'Chave, número e prestador conferem com o relatório nacional.'],
      ['EMPRESA', 'O prestador do XML é a empresa auditada.'],
      ['ASSINATURA', 'Assinatura digital íntegra (validação simulada).'],
      ['DUPLICIDADE', 'A chave não existia no SIEG na consulta anterior ao envio.'],
    ];
    return {
      source,
      sha256: this.rng.hex(64),
      sizeBytes: this.rng.int(6_000, 14_000),
      storedAt: ts(minute),
      validations: checks.map(([check, detail]) =>
        failing && failing.check === check
          ? { check, passed: false, detail: failing.detail }
          : { check, passed: true, detail },
      ),
    };
  }
}

function buildCompanyA(b: Builder, company: Company): AuditRun {
  const id = auditId('A', DEMO_COMPETENCE);
  const base = 30;

  for (let i = 0; i < 25; i += 1) {
    const doc = b.document(company);
    const discrepancyId = `div-a-${String(i + 1).padStart(2, '0')}`;
    const jobId = `rec-a-${String(i + 1).padStart(2, '0')}`;
    const minute = base + 10 + i * 3;
    let job: RecoveryJob;
    let state: Discrepancy['state'];
    let note: string | undefined;

    if (i < 20) {
      const viaSefin = i % 4 === 3;
      const source: SourceId = viaSefin ? 'SEFIN' : 'ADN';
      const attempts = b.attempts(
        viaSefin
          ? [
              ['ACERVO', 'NAO_ENCONTRADO', 'A chave não consta no acervo próprio.'],
              ['ADN', 'NAO_ENCONTRADO', 'Documento fora do lote distribuído no período consultado.'],
              ['SEFIN', 'ENCONTRADO', 'A consulta por chave devolveu o XML original.'],
            ]
          : [
              ['ACERVO', 'NAO_ENCONTRADO', 'A chave não consta no acervo próprio.'],
              ['ADN', 'ENCONTRADO', 'XML original localizado na distribuição do ADN.'],
            ],
        minute,
      );
      const confirmedAt = ts(minute + 40);
      job = {
        id: jobId,
        discrepancyId,
        companyId: company.id,
        accessKey: doc.accessKey,
        state: 'CONFIRMADA',
        attempts,
        xml: b.validXml(source, minute + 6),
        delivery: {
          state: 'CONFIRMADA',
          approvedBy: DEMO_USER,
          approvedAt: ts(minute + 30),
          sentAt: ts(minute + 31),
          confirmedAt,
          confirmationEvidence: 'Reconsulta ao SIEG encontrou a chave com o mesmo valor e a mesma situação.',
        },
        updatedAt: confirmedAt,
      };
      state = 'RESOLVIDA';
      b.log({
        at: confirmedAt,
        actor: 'Sistema',
        actorKind: 'SISTEMA',
        category: 'ENTREGA',
        outcome: 'SUCESSO',
        companyId: company.id,
        summary: `Nota ${doc.number} recuperada (${source === 'ADN' ? 'ADN Nacional' : 'SEFIN Nacional'}) e confirmada no SIEG.`,
      });
    } else if (i < 23) {
      const scenario = i - 20;
      const source: SourceId = scenario === 1 ? 'ADN' : 'PREFEITURA';
      const attempts = b.attempts(
        scenario === 1
          ? [
              ['ACERVO', 'NAO_ENCONTRADO', 'A chave não consta no acervo próprio.'],
              ['ADN', 'ENCONTRADO', 'XML original localizado; há evento de substituição posterior.'],
            ]
          : [
              ['ACERVO', 'NAO_ENCONTRADO', 'A chave não consta no acervo próprio.'],
              ['ADN', 'NAO_ENCONTRADO', 'Sem retorno para a chave no período consultado.'],
              ['SEFIN', 'NAO_ENCONTRADO', 'A consulta por chave não devolveu documento.'],
              ['PREFEITURA', 'ENCONTRADO', 'XML obtido no web service municipal (simulado).'],
            ],
        minute,
      );
      const reasons = [
        'O XML veio do web service da prefeitura, uma fonte secundária. Confira o documento antes de aprovar o envio.',
        'Existe um evento de substituição registrado depois desta nota. Confirme se esta versão deve ir ao SIEG.',
        'A assinatura digital não pôde ser validada. O envio fica bloqueado até a verificação manual do arquivo.',
      ];
      job = {
        id: jobId,
        discrepancyId,
        companyId: company.id,
        accessKey: doc.accessKey,
        state: 'AGUARDANDO_REVISAO',
        reviewReason: reasons[scenario] ?? '',
        attempts,
        xml: b.validXml(
          source,
          minute + 8,
          scenario === 2
            ? { check: 'ASSINATURA', detail: 'Assinatura presente, mas a cadeia do certificado não foi validada.' }
            : undefined,
        ),
        updatedAt: ts(minute + 8),
      };
      state = 'AGUARDANDO_REVISAO';
    } else {
      const attempts = b.attempts(
        [
          ['ACERVO', 'NAO_ENCONTRADO', 'A chave não consta no acervo próprio.'],
          ['ADN', 'NAO_ENCONTRADO', 'Sem retorno para a chave no período consultado.'],
          ['SEFIN', 'NAO_ENCONTRADO', 'A consulta por chave não devolveu documento.'],
          ['PREFEITURA', 'NAO_ENCONTRADO', 'O portal do município não oferece consulta por chave.'],
        ],
        minute,
      );
      job = {
        id: jobId,
        discrepancyId,
        companyId: company.id,
        accessKey: doc.accessKey,
        state: 'INDISPONIVEL',
        reviewReason: 'Nenhuma fonte autorizada devolveu o XML original. Peça o arquivo ao prestador ou ao cliente.',
        attempts,
        updatedAt: ts(minute + 8),
      };
      state = 'INDISPONIVEL_NAS_FONTES';
      note = 'O sistema não reconstrói XML a partir de PDF ou planilha. É preciso obter o arquivo original.';
    }

    b.recoveries.push(job);
    const discrepancy: Discrepancy = {
      id: discrepancyId,
      auditId: id,
      companyId: company.id,
      kind: 'AUSENTE_NO_SIEG',
      state,
      detectedAt: ts(base),
      document: doc,
      recoveryJobId: jobId,
    };
    if (note) discrepancy.note = note;
    b.discrepancies.push(discrepancy);
  }

  for (let i = 0; i < 5; i += 1) {
    b.discrepancies.push({
      id: `div-a-x${i + 1}`,
      auditId: id,
      companyId: company.id,
      kind: 'EXCLUSIVO_DO_SIEG',
      state: 'EM_INVESTIGACAO',
      detectedAt: ts(base),
      document: b.document(company),
      destination: { amount: fromCents(BigInt(b.rng.int(15_000, 900_000))), situation: 'NORMAL', occurrences: 1 },
      note: 'Está no SIEG e não está no relatório nacional. Pode ser nota de outra competência ou falha no relatório. Nunca é excluída automaticamente.',
    });
  }

  b.log({ at: ts(0), actor: 'Agendador', actorKind: 'SISTEMA', category: 'AUDITORIA', outcome: 'SUCESSO', companyId: company.id, summary: 'Auditoria de novembro de 2026 iniciada.' });
  b.log({ at: ts(12), actor: 'Sistema', actorKind: 'SISTEMA', category: 'AUDITORIA', outcome: 'SUCESSO', companyId: company.id, summary: 'Inventário do ADN capturado e completo: 1.250 documentos.' });
  b.log({ at: ts(20), actor: 'Sistema', actorKind: 'SISTEMA', category: 'AUDITORIA', outcome: 'SUCESSO', companyId: company.id, summary: 'Inventário do SIEG capturado e completo: 1.230 documentos.' });
  b.log({ at: ts(base), actor: 'Sistema', actorKind: 'SISTEMA', category: 'AUDITORIA', outcome: 'ALERTA', companyId: company.id, summary: 'Comparação concluída: 1.225 em comum, 25 ausentes no SIEG, 5 só no SIEG.' });

  return {
    id,
    companyId: company.id,
    competence: DEMO_COMPETENCE,
    fiscalModel: 'NFSE',
    fiscalRole: 'PRESTADOR',
    status: 'CONCLUIDA_COM_PENDENCIAS',
    statusReason: 'Comparação completa. Restam notas em revisão, indisponíveis nas fontes e notas que só existem no SIEG.',
    startedAt: ts(0),
    finishedAt: ts(base),
    sources: [
      { source: 'ADN', role: 'REFERENCIA', completeness: 'COMPLETA', documentCount: 1250, capturedAt: ts(12) },
      { source: 'SIEG', role: 'DESTINO', completeness: 'COMPLETA', documentCount: 1230, capturedAt: ts(20) },
    ],
    result: {
      referenceCount: 1250,
      destinationCount: 1230,
      matched: 1225,
      missingInDestination: 25,
      onlyInDestination: 5,
      amountMismatch: 0,
      statusMismatch: 0,
      recovery: { confirmed: 0, inReview: 0, unavailable: 0, inProgress: 0 },
    },
  };
}

function buildCompanyB(b: Builder, company: Company): AuditRun {
  const id = auditId('B', DEMO_COMPETENCE);
  const base = 150;

  // Ausente 1: único XML encontrado é inválido → quarentena.
  const quarantined = b.document(company);
  b.recoveries.push({
    id: 'rec-b-01',
    discrepancyId: 'div-b-01',
    companyId: company.id,
    accessKey: quarantined.accessKey,
    state: 'QUARENTENA',
    reviewReason: 'O único XML encontrado é inválido e foi isolado em quarentena. Nada foi enviado ao SIEG.',
    attempts: b.attempts(
      [
        ['ACERVO', 'NAO_ENCONTRADO', 'A chave não consta no acervo próprio.'],
        ['ADN', 'NAO_ENCONTRADO', 'Sem retorno para a chave no período consultado.'],
        ['PREFEITURA', 'XML_INVALIDO', 'O arquivo recebido não passou na validação de estrutura.'],
      ],
      base + 5,
    ),
    xml: b.validXml('PREFEITURA', base + 10, {
      check: 'XSD',
      detail: 'Elemento obrigatório ausente: valores do serviço (validação simulada).',
    }),
    updatedAt: ts(base + 10),
  });
  b.discrepancies.push({
    id: 'div-b-01',
    auditId: id,
    companyId: company.id,
    kind: 'AUSENTE_NO_SIEG',
    state: 'AGUARDANDO_REVISAO',
    detectedAt: ts(base),
    document: quarantined,
    recoveryJobId: 'rec-b-01',
  });
  b.log({ at: ts(base + 10), actor: 'Sistema', actorKind: 'SISTEMA', category: 'RECUPERACAO', outcome: 'FALHA', companyId: company.id, summary: `XML da nota ${quarantined.number} inválido: isolado em quarentena, sem envio.` });

  // Ausente 2: envio expirou; reconsulta encontrou o documento, sem reenvio.
  const timedOut = b.document(company);
  b.recoveries.push({
    id: 'rec-b-02',
    discrepancyId: 'div-b-02',
    companyId: company.id,
    accessKey: timedOut.accessKey,
    state: 'CONFIRMADA',
    attempts: b.attempts(
      [
        ['ACERVO', 'NAO_ENCONTRADO', 'A chave não consta no acervo próprio.'],
        ['ADN', 'ENCONTRADO', 'XML original localizado na distribuição do ADN.'],
      ],
      base + 5,
    ),
    xml: b.validXml('ADN', base + 9),
    delivery: {
      state: 'CONFIRMADA',
      approvedBy: DEMO_USER,
      approvedAt: ts(base + 30),
      sentAt: ts(base + 31),
      confirmedAt: ts(base + 34),
      confirmationEvidence: 'Reconsulta ao SIEG encontrou a chave com o mesmo valor e a mesma situação.',
      note: 'O envio ficou sem resposta por 30 s. Antes de reenviar, o sistema consultou o SIEG e encontrou o documento: não houve reenvio.',
    },
    updatedAt: ts(base + 34),
  });
  b.discrepancies.push({
    id: 'div-b-02',
    auditId: id,
    companyId: company.id,
    kind: 'AUSENTE_NO_SIEG',
    state: 'RESOLVIDA',
    detectedAt: ts(base),
    document: timedOut,
    recoveryJobId: 'rec-b-02',
  });
  b.log({ at: ts(base + 32), actor: 'Sistema', actorKind: 'SISTEMA', category: 'ENTREGA', outcome: 'ALERTA', companyId: company.id, summary: `Envio da nota ${timedOut.number} sem resposta em 30 s. Reconsulta agendada antes de qualquer reenvio.` });
  b.log({ at: ts(base + 34), actor: 'Sistema', actorKind: 'SISTEMA', category: 'ENTREGA', outcome: 'SUCESSO', companyId: company.id, summary: `Reconsulta encontrou a nota ${timedOut.number} no SIEG. Confirmada sem reenvio.` });

  // Só no SIEG.
  b.discrepancy({
    auditId: id,
    companyId: company.id,
    kind: 'EXCLUSIVO_DO_SIEG',
    state: 'EM_INVESTIGACAO',
    detectedAt: ts(base),
    document: b.document(company),
    destination: { amount: fromCents(BigInt(b.rng.int(15_000, 900_000))), situation: 'NORMAL', occurrences: 1 },
    note: 'Está no SIEG e não está no relatório nacional. Nunca é excluída automaticamente.',
  });

  // Duplicidade no SIEG.
  const duplicated = b.document(company);
  b.discrepancy({
    auditId: id,
    companyId: company.id,
    kind: 'DUPLICIDADE_NO_SIEG',
    state: 'EM_INVESTIGACAO',
    detectedAt: ts(base),
    document: duplicated,
    destination: { amount: duplicated.amount, situation: 'NORMAL', occurrences: 2 },
    note: 'A mesma chave aparece 2 vezes no inventário do SIEG. Nenhuma cópia é excluída automaticamente.',
  });

  // Valores divergentes.
  for (let i = 0; i < 3; i += 1) {
    const doc = b.document(company);
    const delta = BigInt(b.rng.int(1_000, 250_000));
    b.discrepancy({
      auditId: id,
      companyId: company.id,
      kind: 'VALOR_DIVERGENTE',
      state: 'AGUARDANDO_REVISAO',
      detectedAt: ts(base),
      document: doc,
      destination: { amount: fromCents(toCents(doc.amount) - delta), situation: 'NORMAL', occurrences: 1 },
      note: 'Mesmo documento com valores diferentes. Vale o XML original da fonte de referência; confira a origem da diferença.',
    });
  }

  // Cancelada no Ambiente Nacional, ativa no SIEG.
  for (let i = 0; i < 2; i += 1) {
    const doc = b.document(company, { situation: 'CANCELADA' });
    b.discrepancy({
      auditId: id,
      companyId: company.id,
      kind: 'SITUACAO_DIVERGENTE',
      state: 'AGUARDANDO_REVISAO',
      detectedAt: ts(base),
      document: doc,
      destination: { amount: doc.amount, situation: 'NORMAL', occurrences: 1 },
      note: 'Cancelada no Ambiente Nacional e ativa no SIEG. Confira o evento de cancelamento.',
    });
  }

  b.log({ at: ts(base), actor: 'Sistema', actorKind: 'SISTEMA', category: 'AUDITORIA', outcome: 'ALERTA', companyId: company.id, summary: 'Mesma quantidade nas duas fontes (412), mas 2 notas faltam no SIEG e 1 só existe lá.' });

  return {
    id,
    companyId: company.id,
    competence: DEMO_COMPETENCE,
    fiscalModel: 'NFSE',
    fiscalRole: 'PRESTADOR',
    status: 'CONCLUIDA_COM_PENDENCIAS',
    statusReason: 'As duas fontes têm 412 registros, mas não são os mesmos documentos. Contagem igual não comprova conciliação.',
    startedAt: ts(base - 30),
    finishedAt: ts(base),
    sources: [
      { source: 'ADN', role: 'REFERENCIA', completeness: 'COMPLETA', documentCount: 412, capturedAt: ts(base - 20) },
      { source: 'SIEG', role: 'DESTINO', completeness: 'COMPLETA', documentCount: 412, capturedAt: ts(base - 10), note: 'Inclui 1 registro duplicado.' },
    ],
    result: {
      referenceCount: 412,
      destinationCount: 412,
      matched: 410,
      missingInDestination: 2,
      onlyInDestination: 1,
      amountMismatch: 3,
      statusMismatch: 2,
      recovery: { confirmed: 0, inReview: 0, unavailable: 0, inProgress: 0 },
    },
  };
}

function buildBlockedAndInconclusive(b: Builder, companies: Map<string, Company>): AuditRun[] {
  const c = companies.get('C');
  const d = companies.get('D');
  const e = companies.get('E');
  const f = companies.get('F');
  if (!c || !d || !e || !f) throw new Error('Massa de demonstração incompleta');

  b.log({ at: ts(200), actor: 'Sistema', actorKind: 'SISTEMA', category: 'AUDITORIA', outcome: 'ALERTA', companyId: c.id, summary: 'Captura do SIEG interrompida na página 7 de 12. Cursor mantido; auditoria inconclusiva.' });
  b.log({ at: ts(-600), actor: 'Sistema', actorKind: 'SISTEMA', category: 'CERTIFICADO', outcome: 'FALHA', companyId: d.id, summary: 'Certificado digital expirado. Consultas da empresa suspensas.' });
  b.log({ at: ts(215), actor: 'Sistema', actorKind: 'SISTEMA', category: 'INTEGRACAO', outcome: 'FALHA', companyId: e.id, summary: 'Cenário simulado: HTTP 503 do ADN após 3 tentativas. Circuito aberto até 14:00.' });
  b.log({ at: ts(250), actor: 'Carlos Mendes (demonstração)', actorKind: 'USUARIO', category: 'ACESSO', outcome: 'NEGADO', companyId: d.id, summary: 'Tentativa de abrir uma empresa fora da carteira do usuário. Acesso negado e registrado.' });
  b.log({ at: ts(240), actor: 'Sistema', actorKind: 'SISTEMA', category: 'AUDITORIA', outcome: 'SUCESSO', companyId: f.id, summary: 'Comparação concluída: 318 documentos em comum, nenhuma divergência.' });

  return [
    {
      id: auditId('C', DEMO_COMPETENCE),
      companyId: c.id,
      competence: DEMO_COMPETENCE,
      fiscalModel: 'NFSE',
      fiscalRole: 'PRESTADOR',
      status: 'INCONCLUSIVA',
      statusReason: 'O inventário do SIEG veio incompleto. Nenhuma divergência foi gerada e nada foi dado como conciliado.',
      startedAt: ts(180),
      finishedAt: ts(200),
      sources: [
        { source: 'ADN', role: 'REFERENCIA', completeness: 'COMPLETA', documentCount: 287, capturedAt: ts(190) },
        { source: 'SIEG', role: 'DESTINO', completeness: 'INCOMPLETA', capturedAt: ts(200), note: 'Paginação interrompida na página 7 de 12 (HTTP 502). O cursor não avançou; nova captura agendada.' },
      ],
    },
    {
      id: auditId('D', DEMO_COMPETENCE),
      companyId: d.id,
      competence: DEMO_COMPETENCE,
      fiscalModel: 'NFSE',
      fiscalRole: 'PRESTADOR',
      status: 'BLOQUEADA',
      statusReason: 'Certificado digital expirado em 30/11/2026. Cadastre um certificado válido para retomar as consultas.',
      startedAt: ts(205),
      finishedAt: ts(205),
      sources: [
        { source: 'ADN', role: 'REFERENCIA', completeness: 'INDISPONIVEL', note: 'Consulta não executada: certificado expirado.' },
        { source: 'SIEG', role: 'DESTINO', completeness: 'COMPLETA', documentCount: 198, capturedAt: ts(204) },
      ],
    },
    {
      id: auditId('E', DEMO_COMPETENCE),
      companyId: e.id,
      competence: DEMO_COMPETENCE,
      fiscalModel: 'NFSE',
      fiscalRole: 'PRESTADOR',
      status: 'INCONCLUSIVA',
      statusReason: 'A fonte de referência está fora do ar. A auditoria será repetida automaticamente.',
      startedAt: ts(210),
      finishedAt: ts(216),
      sources: [
        { source: 'ADN', role: 'REFERENCIA', completeness: 'INDISPONIVEL', note: 'Cenário simulado: HTTP 503 em 3 tentativas (espera de 2 s, 8 s e 31 s). Circuito aberto até 14:00.' },
        { source: 'SIEG', role: 'DESTINO', completeness: 'COMPLETA', documentCount: 154, capturedAt: ts(212) },
      ],
    },
    {
      id: auditId('F', DEMO_COMPETENCE),
      companyId: f.id,
      competence: DEMO_COMPETENCE,
      fiscalModel: 'NFSE',
      fiscalRole: 'PRESTADOR',
      status: 'CONCLUIDA',
      startedAt: ts(220),
      finishedAt: ts(240),
      sources: [
        { source: 'ADN', role: 'REFERENCIA', completeness: 'COMPLETA', documentCount: 318, capturedAt: ts(230) },
        { source: 'SIEG', role: 'DESTINO', completeness: 'COMPLETA', documentCount: 318, capturedAt: ts(236) },
      ],
      result: {
        referenceCount: 318,
        destinationCount: 318,
        matched: 318,
        missingInDestination: 0,
        onlyInDestination: 0,
        amountMismatch: 0,
        statusMismatch: 0,
        recovery: { confirmed: 0, inReview: 0, unavailable: 0, inProgress: 0 },
      },
    },
  ];
}

function previousMonth(letter: string, company: Company, count: number): AuditRun {
  const start = ts(-60 * 24 * 30);
  const end = ts(-60 * 24 * 30 + 25);
  return {
    id: auditId(letter, PREVIOUS_COMPETENCE),
    companyId: company.id,
    competence: PREVIOUS_COMPETENCE,
    fiscalModel: 'NFSE',
    fiscalRole: 'PRESTADOR',
    status: 'CONCLUIDA',
    startedAt: start,
    finishedAt: end,
    sources: [
      { source: 'ADN', role: 'REFERENCIA', completeness: 'COMPLETA', documentCount: count, capturedAt: start },
      { source: 'SIEG', role: 'DESTINO', completeness: 'COMPLETA', documentCount: count, capturedAt: end },
    ],
    result: {
      referenceCount: count,
      destinationCount: count,
      matched: count,
      missingInDestination: 0,
      onlyInDestination: 0,
      amountMismatch: 0,
      statusMismatch: 0,
      recovery: { confirmed: 0, inReview: 0, unavailable: 0, inProgress: 0 },
    },
  };
}

function buildIntegrations(): Integration[] {
  const checkedAt = ts(260);
  return [
    {
      id: 'SIEG',
      name: 'SIEG',
      purpose: 'Inventário de destino, download, envio de XML e confirmação por reconsulta.',
      mode: 'SIMULADA',
      documentation: 'NAO_LIDA',
      authenticatedTest: 'PENDENTE',
      writeEnabled: false,
      health: 'OPERACIONAL',
      healthDetail: 'Conector simulado respondendo.',
      checkedAt,
      pendingFromVendor: ['Acesso à API com consulta, download e envio', 'Confirmar se o envio aceita NFS-e', 'Limites de uso e ambiente de testes'],
    },
    {
      id: 'ADN',
      name: 'ADN Nacional (NFS-e)',
      purpose: 'Fonte de referência: distribuição de documentos e eventos da NFS-e.',
      mode: 'SIMULADA',
      documentation: 'PARCIAL',
      authenticatedTest: 'PENDENTE',
      writeEnabled: false,
      health: 'DEGRADADA',
      healthDetail: 'Cenário simulado de HTTP 503. A conexão real com o ADN ainda não foi validada.',
      checkedAt,
      pendingFromVendor: ['Decidir entre certificado por empresa ou procuração do escritório', 'Teste autenticado na produção restrita'],
    },
    {
      id: 'SEFIN',
      name: 'SEFIN Nacional',
      purpose: 'Consulta de NFS-e por chave, para recuperar o XML original.',
      mode: 'SIMULADA',
      documentation: 'PARCIAL',
      authenticatedTest: 'PENDENTE',
      writeEnabled: false,
      health: 'OPERACIONAL',
      healthDetail: 'Conector simulado respondendo. Uso restrito a consultas.',
      checkedAt,
      pendingFromVendor: ['Teste autenticado de consulta por chave'],
    },
    {
      id: 'PREFEITURA',
      name: 'Prefeituras',
      purpose: 'Recuperação de XML em web services e portais municipais autorizados.',
      mode: 'SIMULADA',
      documentation: 'NAO_LIDA',
      authenticatedTest: 'PENDENTE',
      writeEnabled: false,
      health: 'OPERACIONAL',
      healthDetail: 'Um município simulado.',
      checkedAt,
      pendingFromVendor: ['Lista de municípios das 130 empresas, para priorizar conectores'],
    },
    {
      id: 'SEFAZ',
      name: 'SEFAZ (NF-e / CT-e)',
      purpose: 'Distribuição de documentos de produto e transporte, se entrarem no escopo.',
      mode: 'SIMULADA',
      documentation: 'PARCIAL',
      authenticatedTest: 'PENDENTE',
      writeEnabled: false,
      health: 'DESLIGADA',
      healthDetail: 'Desligada até a decisão sobre os modelos fiscais auditados.',
      checkedAt,
      pendingFromVendor: ['Confirmar se NF-e e CT-e entram no escopo'],
    },
    {
      id: 'DOMINIO',
      name: 'Domínio / Onvio',
      purpose: 'Conferência, somente leitura, das notas importadas na escrita fiscal.',
      mode: 'SIMULADA',
      documentation: 'PARCIAL',
      authenticatedTest: 'PENDENTE',
      writeEnabled: false,
      health: 'DESLIGADA',
      healthDetail: 'Desligada até haver credenciais e confirmação da API de consulta.',
      checkedAt,
      pendingFromVendor: ['API de consulta das notas importadas', 'Credenciais OAuth e chave por empresa'],
    },
  ];
}

export function buildDemoState(): DemoState {
  const b = new Builder(20261207);
  const companies = COMPANY_SEEDS.map(buildCompany);
  const byLetter = new Map(COMPANY_SEEDS.map((seed, index) => [seed.letter, companies[index] as Company]));
  const a = byLetter.get('A');
  const bCompany = byLetter.get('B');
  if (!a || !bCompany) throw new Error('Massa de demonstração incompleta');

  const audits: AuditRun[] = [
    buildCompanyA(b, a),
    buildCompanyB(b, bCompany),
    ...buildBlockedAndInconclusive(b, byLetter),
    previousMonth('A', a, 1198),
    previousMonth('B', bCompany, 405),
  ];

  return {
    session: { userName: DEMO_USER, role: 'SUPERVISOR', officeName: 'Escritório Demonstrativo', origin: 'DEMO' },
    companies,
    audits,
    discrepancies: b.discrepancies,
    recoveries: b.recoveries,
    integrations: buildIntegrations(),
    history: b.history,
  };
}
