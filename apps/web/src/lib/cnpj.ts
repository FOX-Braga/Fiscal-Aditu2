/*
 * CNPJ numérico e alfanumérico (IN RFB 2.229/2024).
 * Mesmo algoritmo do shared-kernel Java: cada caractere vale (código ASCII - 48)
 * e os dois dígitos verificadores usam módulo 11 com pesos 2 a 9.
 */

const BODY = /^[0-9A-Z]{12}$/;
const FULL = /^[0-9A-Z]{12}\d{2}$/;

function charValue(char: string): number {
  return char.charCodeAt(0) - 48;
}

function checkDigit(body: string): number {
  let weight = 2;
  let total = 0;
  for (let i = body.length - 1; i >= 0; i -= 1) {
    total += charValue(body.charAt(i)) * weight;
    weight = weight === 9 ? 2 : weight + 1;
  }
  const rest = total % 11;
  return rest < 2 ? 0 : 11 - rest;
}

export function withCheckDigits(body12: string): string {
  if (!BODY.test(body12)) {
    throw new Error('A base do CNPJ precisa ter 12 caracteres (0-9, A-Z).');
  }
  const first = checkDigit(body12);
  const second = checkDigit(body12 + String(first));
  return `${body12}${first}${second}`;
}

export function isValidCnpj(value: string): boolean {
  const clean = value.replace(/[./-]/g, '').toUpperCase();
  if (!FULL.test(clean)) return false;
  if (/^(\d)\1{13}$/.test(clean)) return false;
  return withCheckDigits(clean.slice(0, 12)) === clean;
}

export function formatCnpj(value: string): string {
  const c = value.replace(/[./-]/g, '').toUpperCase();
  if (c.length !== 14) return value;
  return `${c.slice(0, 2)}.${c.slice(2, 5)}.${c.slice(5, 8)}/${c.slice(8, 12)}-${c.slice(12)}`;
}
