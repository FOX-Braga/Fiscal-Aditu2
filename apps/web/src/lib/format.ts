/*
 * Formatação para exibição. Fuso e idioma fixos: o escritório trabalha em
 * horário de Brasília, independentemente do fuso do computador.
 */

const TIME_ZONE = 'America/Sao_Paulo';

const currency = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' });
const integer = new Intl.NumberFormat('pt-BR');
const dateTime = new Intl.DateTimeFormat('pt-BR', {
  timeZone: TIME_ZONE,
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
});
const dateOnly = new Intl.DateTimeFormat('pt-BR', {
  timeZone: TIME_ZONE,
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
});
const monthYear = new Intl.DateTimeFormat('pt-BR', { timeZone: 'UTC', month: 'long', year: 'numeric' });

/** Formata texto decimal ("1234.56") sem passar por number. */
export function formatMoney(decimal: string): string {
  return currency.format(decimal as Intl.StringNumericLiteral);
}

export function formatInteger(value: number): string {
  return integer.format(value);
}

export function formatDateTime(iso: string): string {
  return dateTime.format(new Date(iso)).replace(',', '');
}

export function formatDate(iso: string): string {
  // Datas sem hora (AAAA-MM-DD) são tratadas como datas civis, sem conversão de fuso.
  if (/^\d{4}-\d{2}-\d{2}$/.test(iso)) {
    const [y, m, d] = iso.split('-');
    return `${d}/${m}/${y}`;
  }
  return dateOnly.format(new Date(iso));
}

/** Primeira letra maiúscula, o resto intacto ("novembro de 2026" → "Novembro de 2026"). */
export function capitalizeFirst(text: string): string {
  return text.charAt(0).toLocaleUpperCase('pt-BR') + text.slice(1);
}

/** "2026-11" → "novembro de 2026". */
export function formatCompetence(competence: string): string {
  const [year, month] = competence.split('-').map(Number);
  if (!year || !month) return competence;
  return monthYear.format(new Date(Date.UTC(year, month - 1, 1)));
}

/** Agrupa a chave de 50 posições (dígitos ou, no leiaute 1.02, letras) em blocos de 5 para leitura. */
export function formatAccessKey(key: string): string {
  return key.replace(/([0-9A-Z]{5})(?=[0-9A-Z])/g, '$1 ');
}

export function shortHash(sha256: string): string {
  return `${sha256.slice(0, 12)}…${sha256.slice(-6)}`;
}

export function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  return `${integer.format(Math.round(bytes / 102.4) / 10)} KB`;
}

export function percent(part: number, whole: number): string {
  if (whole === 0) return '0%';
  const value = (part / whole) * 100;
  return `${value.toLocaleString('pt-BR', { maximumFractionDigits: 1 })}%`;
}
