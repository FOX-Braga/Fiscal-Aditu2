import type {
  AuditStatus,
  CertificateStatus,
  DiscrepancyKind,
  DiscrepancyState,
  FiscalSituation,
  Integration,
  RecoveryState,
  SourceId,
} from './schemas';

/*
 * Vocabulário da interface. Cada estado tem um nome em português claro e um
 * tom semântico fixo. As telas nunca escrevem esses textos à mão: usam este
 * mapa, para que o mesmo estado tenha sempre o mesmo nome e a mesma cor.
 */

export type Tone = 'matched' | 'missing' | 'extra' | 'review' | 'neutral' | 'brand';

export interface Label {
  text: string;
  tone: Tone;
}

export const auditStatusLabel: Record<AuditStatus, Label> = {
  EM_EXECUCAO: { text: 'Em execução', tone: 'brand' },
  CONCLUIDA: { text: 'Conciliada', tone: 'matched' },
  CONCLUIDA_COM_PENDENCIAS: { text: 'Concluída com pendências', tone: 'review' },
  INCONCLUSIVA: { text: 'Inconclusiva', tone: 'neutral' },
  BLOQUEADA: { text: 'Bloqueada', tone: 'missing' },
};

export const discrepancyKindLabel: Record<DiscrepancyKind, Label> = {
  AUSENTE_NO_SIEG: { text: 'Ausente no SIEG', tone: 'missing' },
  EXCLUSIVO_DO_SIEG: { text: 'Só no SIEG', tone: 'extra' },
  VALOR_DIVERGENTE: { text: 'Valor divergente', tone: 'review' },
  SITUACAO_DIVERGENTE: { text: 'Situação divergente', tone: 'review' },
  DUPLICIDADE_NO_SIEG: { text: 'Duplicada no SIEG', tone: 'extra' },
};

export const discrepancyStateLabel: Record<DiscrepancyState, Label> = {
  ABERTA: { text: 'Aberta', tone: 'missing' },
  EM_RECUPERACAO: { text: 'Em recuperação', tone: 'brand' },
  AGUARDANDO_REVISAO: { text: 'Aguardando revisão', tone: 'review' },
  EM_INVESTIGACAO: { text: 'Em investigação', tone: 'extra' },
  INDISPONIVEL_NAS_FONTES: { text: 'Indisponível nas fontes', tone: 'neutral' },
  RESOLVIDA: { text: 'Resolvida', tone: 'matched' },
};

export const recoveryStateLabel: Record<RecoveryState, Label> = {
  BUSCANDO: { text: 'Buscando XML', tone: 'brand' },
  AGUARDANDO_APROVACAO: { text: 'Aguardando aprovação', tone: 'review' },
  ENVIANDO: { text: 'Enviando ao SIEG', tone: 'brand' },
  CONFIRMADA: { text: 'Confirmada no SIEG', tone: 'matched' },
  AGUARDANDO_REVISAO: { text: 'Aguardando revisão', tone: 'review' },
  QUARENTENA: { text: 'Em quarentena', tone: 'missing' },
  INDISPONIVEL: { text: 'Indisponível nas fontes', tone: 'neutral' },
};

export const certificateLabel: Record<CertificateStatus, Label> = {
  VALIDO: { text: 'Válido', tone: 'matched' },
  EXPIRANDO: { text: 'Expira em breve', tone: 'review' },
  EXPIRADO: { text: 'Expirado', tone: 'missing' },
  AUSENTE: { text: 'Não cadastrado', tone: 'neutral' },
};

export const situationLabel: Record<FiscalSituation, string> = {
  NORMAL: 'Normal',
  CANCELADA: 'Cancelada',
  SUBSTITUIDA: 'Substituída',
};

export const sourceLabel: Record<SourceId, string> = {
  ADN: 'ADN Nacional',
  SIEG: 'SIEG',
  SEFIN: 'SEFIN Nacional',
  SEFAZ: 'SEFAZ',
  PREFEITURA: 'Prefeitura',
  DOMINIO: 'Domínio',
  ACERVO: 'Acervo próprio',
};

export const integrationModeLabel: Record<Integration['mode'], Label> = {
  SIMULADA: { text: 'Simulada', tone: 'neutral' },
  SANDBOX: { text: 'Ambiente de testes', tone: 'review' },
  PRODUCAO: { text: 'Produção', tone: 'brand' },
};

export const integrationHealthLabel: Record<Integration['health'], Label> = {
  OPERACIONAL: { text: 'Respondendo', tone: 'matched' },
  DEGRADADA: { text: 'Lenta', tone: 'review' },
  INDISPONIVEL: { text: 'Fora do ar', tone: 'missing' },
  DESLIGADA: { text: 'Desligada', tone: 'neutral' },
};

export const documentationLabel: Record<Integration['documentation'], string> = {
  NAO_LIDA: 'Documentação oficial ainda não lida',
  PARCIAL: 'Documentação oficial lida em parte',
  CONFIRMADA: 'Contrato confirmado na documentação oficial',
};

export const authTestLabel: Record<Integration['authenticatedTest'], string> = {
  PENDENTE: 'Sem teste autenticado',
  APROVADO: 'Teste autenticado aprovado',
  FALHOU: 'Teste autenticado falhou',
};
