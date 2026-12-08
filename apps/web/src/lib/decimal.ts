/*
 * Aritmética monetária em centavos inteiros (BigInt).
 *
 * O frontend nunca converte valores fiscais para number: um "0.1 + 0.2"
 * errado numa tela de auditoria é inaceitável. Os valores chegam como texto
 * decimal com duas casas ("1234.56") e só são convertidos para BigInt.
 */

const DECIMAL = /^(-)?(\d+)\.(\d{2})$/;

export function toCents(value: string): bigint {
  const match = DECIMAL.exec(value);
  if (!match) {
    throw new Error(`Valor monetário inválido: "${value}". Esperado texto com duas casas decimais.`);
  }
  const [, sign, units, cents] = match;
  const abs = BigInt(units ?? '0') * 100n + BigInt(cents ?? '0');
  return sign ? -abs : abs;
}

export function fromCents(cents: bigint): string {
  const negative = cents < 0n;
  const abs = negative ? -cents : cents;
  const units = abs / 100n;
  const rest = (abs % 100n).toString().padStart(2, '0');
  return `${negative ? '-' : ''}${units.toString()}.${rest}`;
}

export function subtract(a: string, b: string): string {
  return fromCents(toCents(a) - toCents(b));
}

export function sum(values: readonly string[]): string {
  return fromCents(values.reduce((acc, value) => acc + toCents(value), 0n));
}

export function compare(a: string, b: string): -1 | 0 | 1 {
  const diff = toCents(a) - toCents(b);
  if (diff === 0n) return 0;
  return diff < 0n ? -1 : 1;
}
