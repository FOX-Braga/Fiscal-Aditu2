import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { z } from 'zod';
import { Button, EmptyState, PageHeader, Panel, Section, StatusTag, Td, Th } from '../../components/ui';
import {
  auditStatus, auditStatusShort, auditTone, dateLabel, dateTime, fieldClass, money, monthLabel, read, taxId,
  type AuditStatus, type Session,
} from './shared';

/*
 * Pesquisa de NF-e modelo 55 no SIEG (somente leitura). A situação de cada nota vem do protocolo no XML e dos
 * eventos de cancelamento guardados no SIEG; a consulta de protocolo nas SEFAZ ainda não está habilitada.
 */

const decimal = z.string().regex(/^-?\d+(\.\d+)?$/);
const statuses = [...Object.keys(auditStatus) as AuditStatus[], 'NA_FILA'] as const;
type NfeStatus = AuditStatus | 'NA_FILA';
const nfeStatusLong: Record<NfeStatus, string> = { ...auditStatus, NA_FILA: 'Na fila, aguardando a auditoria de NFS-e' };
const nfeStatusShort: Record<NfeStatus, string> = { ...auditStatusShort, NA_FILA: 'Na fila' };
const nfeTone: Record<NfeStatus, (typeof auditTone)[AuditStatus]> = { ...auditTone, NA_FILA: 'neutral' };
const isActive = (run: { status: NfeStatus } | null | undefined) => run?.status === 'EM_EXECUCAO' || run?.status === 'NA_FILA';

export const nfeRunSchema = z.object({
  id: z.uuid(), month: z.string(), papel: z.enum(['EMITIDAS', 'RECEBIDAS']), status: z.enum(statuses),
  startedAt: z.string(), finishedAt: z.string().nullable(), message: z.string().nullable(),
  summary: z.object({
    notas: z.number().int(), valorTotal: decimal, autorizadas: z.number().int(), canceladas: z.number().int(),
    denegadas: z.number().int(), semProtocolo: z.number().int(), contagemSieg: z.number().int(), siegCompleto: z.boolean(),
  }).nullable(),
});
export type NfeRun = z.infer<typeof nfeRunSchema>;
const nfeStateSchema = z.object({ available: z.boolean(), reason: z.string().nullable(), run: nfeRunSchema.nullable() });

export const nfeSituation = {
  AUTORIZADA: 'Autorizada', CANCELADA: 'Cancelada', DENEGADA: 'Denegada', SEM_PROTOCOLO: 'Sem protocolo', OUTRA: 'Outra situação',
} as const;
type NfeSituation = keyof typeof nfeSituation;
const situationKeys = Object.keys(nfeSituation) as NfeSituation[];
const situationTone: Record<NfeSituation, 'matched' | 'missing' | 'review' | 'neutral'> = {
  AUTORIZADA: 'matched', CANCELADA: 'neutral', DENEGADA: 'missing', SEM_PROTOCOLO: 'review', OUTRA: 'review',
};

const noteSchema = z.object({
  chave: z.string().regex(/^[0-9A-Z]{44}$/), numero: z.number().int(), serie: z.number().int(), emissao: z.string(),
  tipoOperacao: z.enum(['ENTRADA', 'SAIDA']), naturezaOperacao: z.string().nullable(),
  emitente: z.string(), emitenteNome: z.string().nullable(), emitenteUf: z.string().nullable(),
  destinatario: z.string().nullable(), destinatarioNome: z.string().nullable(), destinatarioUf: z.string().nullable(),
  valor: decimal, situacao: z.enum(situationKeys), statusProtocolo: z.number().int().nullable(),
  motivoProtocolo: z.string().nullable(), protocolo: z.string().nullable(), ufChave: z.string(), tipoEmissao: z.string(),
  eventos: z.array(z.object({ tipo: z.string(), descricao: z.string().nullable(), data: z.string().nullable(),
    status: z.number().int().nullable(), protocolo: z.string().nullable() })),
  sha256: z.string(),
});
type NfeNote = z.infer<typeof noteSchema>;

const bucket = z.object({ quantidade: z.number().int(), valor: decimal });
const detailSchema = z.object({
  execucao: nfeRunSchema,
  sieg: z.object({
    completo: z.boolean(), motivoIncompleto: z.string().nullable(), contagemInformada: z.number().int(),
    xmlsRecebidos: z.number().int(), notasNoEscopo: z.number().int(), eventosCompletos: z.boolean(),
    motivoEventos: z.string().nullable(), eventosRecebidos: z.number().int(),
    foraDoEscopo: z.array(z.string()), naoLidos: z.array(z.string()), duplicadas: z.array(z.string()),
  }).optional(),
  sefaz: z.object({ consultada: z.boolean(), motivo: z.string() }).optional(),
  totais: z.object({
    quantidade: z.number().int(), valorTotal: decimal, autorizadas: bucket, canceladas: bucket, denegadas: bucket,
    semProtocolo: bucket, outras: bucket,
  }).optional(),
  porUf: z.record(z.string(), z.number().int()).optional(),
  notas: z.array(noteSchema).optional(),
  avisos: z.array(z.string()).optional(),
  resultado: z.object({ status: z.string(), motivos: z.array(z.string()) }).optional(),
});

/** Código IBGE da UF na chave → sigla (só as do escopo; as demais aparecem pelo código). */
const ufs: Record<string, string> = { '50': 'MS', '51': 'MT', '52': 'GO', '35': 'SP', '41': 'PR', '53': 'DF', '31': 'MG' };
const ufLabel = (code: string) => ufs[code] ?? `UF ${code}`;
const papelLabel = (papel: 'EMITIDAS' | 'RECEBIDAS') => papel === 'RECEBIDAS' ? 'Recebidas' : 'Emitidas';

/** Andamento e histórico das NF-e 55 na página da empresa; a pesquisa é iniciada pelo formulário da auditoria. */
export function NfeSearchSection({ session, companyId }: { session: Session; companyId: string }) {
  const path = `/companies/${companyId}/nfe`;
  const state = useQuery({ queryKey: ['access', 'nfe', session.id, companyId], queryFn: () => read(path, nfeStateSchema),
    refetchInterval: (query) => isActive(query.state.data?.run) ? 5000 : false });
  const active = isActive(state.data?.run);
  const history = useQuery({ queryKey: ['access', 'nfe-history', session.id, companyId],
    queryFn: () => read(`${path}/execucoes`, z.array(nfeRunSchema)), refetchInterval: active ? 10000 : false });
  const run = state.data?.run;
  return <Section title="NF-e (modelo 55)"
    description="Notas fiscais de produto da empresa guardadas no SIEG, com a situação de cada uma. Inicie pelo formulário da auditoria, acima.">
    {state.isPending && <p role="status">Verificando disponibilidade…</p>}
    {state.isError && <p role="alert">{state.error.message}</p>}
    {state.data && !state.data.available && <p role="alert" className="text-sm">{state.data.reason}</p>}
    {run?.status === 'NA_FILA' && <p role="status" className="text-sm">NF-e de {monthLabel(run.month)} na fila: a pesquisa começa quando a auditoria de NFS-e terminar.</p>}
    {run?.status === 'EM_EXECUCAO' && <p role="status" className="text-sm">Lendo as NF-e no SIEG. O SIEG limita o ritmo das consultas, então isso pode levar de 5 a 15 minutos; pode sair desta página.</p>}
    {history.isError && <p role="alert" className="mt-3">{history.error.message}</p>}
    {history.data && history.data.length === 0 && state.data?.available && !active
      && <EmptyState title="Nenhuma pesquisa de NF-e ainda">Escolha "NFS-e e NF-e" ou "Só NF-e" no formulário da auditoria.</EmptyState>}
    {history.data && history.data.length > 0 && <Panel className="overflow-x-auto">
      <table className="w-full text-sm">
        <thead><tr><Th>Mês</Th><Th>Tipo</Th><Th>Iniciada</Th><Th>Situação</Th><Th align="right">Notas</Th><Th align="right">Canceladas</Th><Th align="right">Valor total</Th><Th /></tr></thead>
        <tbody className="divide-y divide-rule">
          {history.data.map((r) => <tr key={r.id}>
            <Td>{monthLabel(r.month)}</Td>
            <Td>{papelLabel(r.papel)}</Td>
            <Td>{dateTime(r.startedAt)}</Td>
            <Td><StatusTag label={{ text: nfeStatusShort[r.status], tone: nfeTone[r.status] }} /></Td>
            <Td align="right">{r.summary?.notas ?? '—'}</Td>
            <Td align="right">{r.summary?.canceladas ?? '—'}</Td>
            <Td align="right">{r.summary ? money(r.summary.valorTotal) : '—'}</Td>
            <Td>{!isActive(r) && <Link className="text-brand hover:underline" to={`/empresas/${companyId}/nfe/${r.id}`}>Abrir</Link>}</Td>
          </tr>)}
        </tbody>
      </table>
    </Panel>}
  </Section>;
}

type Filter = 'TODAS' | NfeSituation;

/** Resultado de uma pesquisa: completude do SIEG, totais por situação e a lista de notas. */
export function NfeDetailPage({ session }: { session: Session }) {
  const { id, run } = useParams();
  const [filter, setFilter] = useState<Filter>('TODAS');
  const [search, setSearch] = useState('');
  const [open, setOpen] = useState<string | null>(null);
  const detail = useQuery({ queryKey: ['access', 'nfe-detail', session.id, id, run],
    queryFn: () => read(`/companies/${id}/nfe/execucoes/${run}`, detailSchema) });
  if (detail.isPending) return <p role="status">Carregando pesquisa…</p>;
  if (detail.isError) return <><p role="alert">{detail.error.message}</p><Button onClick={() => void detail.refetch()}>Tentar de novo</Button></>;
  const d = detail.data;
  const notes = d.notas ?? [];
  const term = search.trim().toLowerCase();
  const digits = term.replace(/\D/g, '');
  const visible = notes.filter((n) => (filter === 'TODAS' || n.situacao === filter) && (!term
    || [n.emitenteNome, n.destinatarioNome, n.naturezaOperacao].some((v) => v?.toLowerCase().includes(term))
    || (digits.length >= 2 && [n.chave, String(n.numero), n.emitente, n.destinatario ?? ''].some((v) => v.includes(digits)))));
  const count = (s: NfeSituation) => notes.filter((n) => n.situacao === s).length;
  const recebidas = d.execucao.papel === 'RECEBIDAS';
  const t = d.totais;
  return <>
    <Link to={`/empresas/${id}`} className="mb-3 inline-block text-sm text-brand hover:underline">Voltar à empresa</Link>
    <PageHeader title={`NF-e modelo 55 · ${monthLabel(d.execucao.month)} · ${papelLabel(d.execucao.papel)}`}
      description={`${nfeStatusLong[d.execucao.status]} · iniciada ${dateTime(d.execucao.startedAt)} · concluída ${dateTime(d.execucao.finishedAt)}`} />
    {d.execucao.status === 'INCONCLUSIVA' && <Panel className="mt-5 p-4"><p role="alert"><strong>Lista incompleta.</strong> O SIEG não entregou todas as notas que ele mesmo contou; faltam notas nesta lista.</p>
      <ul className="mt-2 list-disc pl-5 text-sm">{(d.resultado?.motivos ?? []).map((m) => <li key={m}>{m}</li>)}</ul></Panel>}
    {(d.execucao.status === 'FALHOU' || d.execucao.status === 'TEMPO_ESGOTADO') && <Panel className="mt-5 p-4"><p role="alert">{d.execucao.message ?? nfeStatusLong[d.execucao.status]}</p></Panel>}

    <div className="mt-5 grid gap-4 lg:grid-cols-2">
      <Panel className="p-5">
        <h2 className="mb-3 text-sm font-semibold text-ink">Totais por situação</h2>
        {t ? <table className="w-full text-sm">
          <thead><tr><Th>Situação</Th><Th align="right">Notas</Th><Th align="right">Valor</Th></tr></thead>
          <tbody className="divide-y divide-rule">
            {([['AUTORIZADA', t.autorizadas], ['CANCELADA', t.canceladas], ['DENEGADA', t.denegadas], ['SEM_PROTOCOLO', t.semProtocolo], ['OUTRA', t.outras]] as const)
              .filter(([key, b]) => b.quantidade > 0 || key === 'AUTORIZADA' || key === 'CANCELADA')
              .map(([key, b]) => <tr key={key}><Td>{nfeSituation[key]}</Td><Td align="right" className="num">{b.quantidade}</Td><Td align="right" className="num">{money(b.valor)}</Td></tr>)}
            <tr className="font-semibold"><Td>Total no SIEG</Td><Td align="right" className="num">{t.quantidade}</Td><Td align="right" className="num">{money(t.valorTotal)}</Td></tr>
          </tbody>
        </table> : <EmptyState title="Sem totais para exibir" />}
        <p className="mt-3 text-xs text-muted">Valor total da nota (vNF), somado em decimal exato no servidor. O total inclui as canceladas; a linha delas mostra quanto saiu do faturamento.</p>
      </Panel>
      <Panel className="space-y-3 p-5 text-sm">
        <h2 className="text-sm font-semibold text-ink">Fontes</h2>
        {d.sieg && <div>
          <p><span className="font-medium text-ink">SIEG: </span>
            <span className={d.sieg.completo ? 'text-matched' : 'text-review'}>{d.sieg.completo ? 'lido por completo' : `incompleto — ${d.sieg.motivoIncompleto ?? ''}`}</span></p>
          <p className="text-muted">{d.sieg.contagemInformada} NF-e contadas pelo SIEG, {d.sieg.xmlsRecebidos} XMLs recebidos, {d.sieg.notasNoEscopo} no escopo do mês.</p>
          <p className="text-muted">Cancelamentos: {d.sieg.eventosCompletos ? `${d.sieg.eventosRecebidos} evento(s) lidos` : `leitura incompleta — ${d.sieg.motivoEventos ?? ''}`}.</p>
        </div>}
        {d.sefaz && <p><span className="font-medium text-ink">SEFAZ (MS, MT, GO): </span><span className="text-muted">{d.sefaz.consultada ? 'consultada' : d.sefaz.motivo}</span></p>}
        {d.porUf && Object.keys(d.porUf).length > 0 && <p><span className="font-medium text-ink">UF de emissão (pela chave): </span>
          <span className="text-muted">{Object.entries(d.porUf).map(([uf, n]) => `${ufLabel(uf)} ${n}`).join(' · ')}</span></p>}
        {(d.avisos ?? []).length > 0 && <ul className="list-disc space-y-1 pl-5 text-review">{(d.avisos ?? []).map((a) => <li key={a}>{a.replace(/^(AVISO|INFO): /, '')}</li>)}</ul>}
      </Panel>
    </div>

    <Section title="Notas" description="Clique em uma nota para ver protocolo e eventos.">
      <div className="mb-3 flex flex-wrap items-center gap-2">
        {(['TODAS', ...situationKeys] as Filter[]).filter((f) => f === 'TODAS' || count(f) > 0).map((f) =>
          <Button key={f} variant={filter === f ? 'primary' : 'secondary'} onClick={() => setFilter(f)} aria-pressed={filter === f}>
            {f === 'TODAS' ? `Todas (${notes.length})` : `${nfeSituation[f]} (${count(f)})`}</Button>)}
        <input type="search" value={search} onChange={(e) => setSearch(e.target.value)} aria-label="Buscar nota"
          placeholder="Número, chave, CNPJ ou nome" className={`${fieldClass} ml-auto max-w-xs`} />
      </div>
      <Panel className="overflow-x-auto">
        {visible.length === 0 ? <EmptyState title={notes.length ? 'Nenhuma nota com esse filtro' : 'Nenhuma NF-e no SIEG neste mês'} /> :
          <table className="w-full text-sm">
            <thead><tr><Th>Número</Th><Th>Emissão</Th><Th>{recebidas ? 'Emitente' : 'Destinatário'}</Th><Th>Operação</Th><Th>UF</Th><Th>Situação</Th><Th align="right">Valor</Th></tr></thead>
            <tbody className="divide-y divide-rule">
              {visible.map((n) => <NoteRow key={n.chave} note={n} recebidas={recebidas} open={open === n.chave}
                onToggle={() => setOpen(open === n.chave ? null : n.chave)} />)}
            </tbody>
          </table>}
      </Panel>
    </Section>
  </>;
}

function NoteRow({ note: n, recebidas, open, onToggle }: { note: NfeNote; recebidas: boolean; open: boolean; onToggle: () => void }) {
  const partyName = recebidas ? n.emitenteNome : n.destinatarioNome;
  const partyId = recebidas ? n.emitente : n.destinatario;
  return <>
    <tr className="cursor-pointer hover:bg-brand-tint" onClick={onToggle} aria-expanded={open}>
      <Td><button type="button" className="text-brand hover:underline" onClick={(e) => { e.stopPropagation(); onToggle(); }}>{n.serie}-{n.numero}</button></Td>
      <Td>{dateLabel(n.emissao)}</Td>
      <Td><span className="block text-ink">{partyName ?? '—'}</span><span className="text-xs text-muted">{taxId(partyId)}</span></Td>
      <Td>{n.tipoOperacao === 'ENTRADA' ? 'Entrada' : 'Saída'}<span className="block text-xs text-muted">{n.naturezaOperacao ?? ''}</span></Td>
      <Td>{ufLabel(n.ufChave)}</Td>
      <Td><StatusTag label={{ text: nfeSituation[n.situacao], tone: situationTone[n.situacao] }} /></Td>
      <Td align="right" className="num">{money(n.valor)}</Td>
    </tr>
    {open && <tr><td colSpan={7} className="bg-paper p-4 text-xs">
      <dl className="grid gap-x-6 gap-y-1 sm:grid-cols-[max-content_1fr]">
        <dt className="text-muted">Chave</dt><dd className="num break-all text-ink">{n.chave}</dd>
        <dt className="text-muted">Emitente</dt><dd>{n.emitenteNome ?? '—'} · {taxId(n.emitente)} · {n.emitenteUf ?? '—'}</dd>
        <dt className="text-muted">Destinatário</dt><dd>{n.destinatarioNome ?? '—'} · {taxId(n.destinatario)} · {n.destinatarioUf ?? '—'}</dd>
        <dt className="text-muted">Protocolo</dt><dd>{n.protocolo ? `${n.protocolo} · cStat ${n.statusProtocolo ?? '—'} · ${n.motivoProtocolo ?? ''}` : 'sem protocolo no XML'}</dd>
        <dt className="text-muted">Emissão</dt><dd>{n.tipoEmissao === '1' ? 'normal' : `contingência (tpEmis ${n.tipoEmissao})`}</dd>
        <dt className="text-muted">Eventos</dt><dd>{n.eventos.length === 0 ? 'nenhum evento de cancelamento no SIEG'
          : n.eventos.map((e) => `${e.tipo} ${e.descricao ?? ''} · ${e.data ? dateTime(e.data) : '—'} · cStat ${e.status ?? '—'}`).join(' | ')}</dd>
        <dt className="text-muted">SHA-256 do XML</dt><dd className="num break-all">{n.sha256}</dd>
      </dl>
    </td></tr>}
  </>;
}
