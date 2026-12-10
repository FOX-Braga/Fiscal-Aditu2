import { describe, expect, it } from 'vitest';
import { formatCnpj, isValidCnpj, withCheckDigits } from './cnpj';
import { compare, fromCents, subtract, sum, toCents } from './decimal';
import { formatAccessKey, formatCompetence, formatDate, formatDateTime, formatMoney, percent } from './format';

describe('decimal (centavos inteiros, sem ponto flutuante)', () => {
  it('converte texto decimal para centavos e volta sem perda', () => {
    expect(toCents('1234.56')).toBe(123456n);
    expect(toCents('-0.05')).toBe(-5n);
    expect(fromCents(123456n)).toBe('1234.56');
    expect(fromCents(-5n)).toBe('-0.05');
    expect(fromCents(0n)).toBe('0.00');
  });

  it('soma sem o erro clássico de 0.1 + 0.2', () => {
    expect(0.1 + 0.2).not.toBe(0.3);
    expect(sum(['0.10', '0.20'])).toBe('0.30');
  });

  it('subtrai e compara valores grandes com precisão', () => {
    expect(subtract('9999999999999.99', '0.01')).toBe('9999999999999.98');
    expect(subtract('10.00', '12.50')).toBe('-2.50');
    expect(compare('10.00', '10.00')).toBe(0);
    expect(compare('10.00', '10.01')).toBe(-1);
    expect(compare('10.02', '10.01')).toBe(1);
  });

  it.each(['10', '10.5', '10,50', '1e3', 'abc', '', '10.505'])('recusa valor fora do formato: "%s"', (value) => {
    expect(() => toCents(value)).toThrow(/Valor monetário inválido/);
  });
});

describe('CNPJ', () => {
  it('confere os mesmos vetores usados no shared-kernel Java', () => {
    expect(isValidCnpj('11.222.333/0001-81')).toBe(true);
    expect(isValidCnpj('12.ABC.345/01DE-35')).toBe(true);
    expect(withCheckDigits('112223330001')).toBe('11222333000181');
    expect(withCheckDigits('12ABC34501DE')).toBe('12ABC34501DE35');
  });

  it('recusa dígito errado, tamanho errado e sequência repetida', () => {
    expect(isValidCnpj('11.222.333/0001-82')).toBe(false);
    expect(isValidCnpj('1122233300018')).toBe(false);
    expect(isValidCnpj('00000000000000')).toBe(false);
    expect(() => withCheckDigits('12ab')).toThrow();
  });

  it('formata com máscara', () => {
    expect(formatCnpj('11222333000181')).toBe('11.222.333/0001-81');
    expect(formatCnpj('12ABC34501DE35')).toBe('12.ABC.345/01DE-35');
  });
});

describe('formatação', () => {
  it('formata dinheiro em reais a partir de texto', () => {
    expect(formatMoney('1234.56').replace(/\s/g, ' ')).toBe('R$ 1.234,56');
    expect(formatMoney('0.10').replace(/\s/g, ' ')).toBe('R$ 0,10');
  });

  it('usa horário de Brasília independentemente do fuso da máquina', () => {
    expect(formatDateTime('2026-12-07T09:00:00.000Z')).toBe('07/12/2026 06:00');
  });

  it('não desloca datas civis por fuso', () => {
    expect(formatDate('2026-11-30')).toBe('30/11/2026');
  });

  it('escreve a competência por extenso', () => {
    expect(formatCompetence('2026-11')).toBe('novembro de 2026');
  });

  it('agrupa a chave de acesso em blocos de cinco', () => {
    expect(formatAccessKey('1234567890')).toBe('12345 67890');
    expect(formatAccessKey('12345678901234DIJQ5')).toBe('12345 67890 1234D IJQ5');
  });

  it('calcula percentual sem dividir por zero', () => {
    expect(percent(0, 0)).toBe('0%');
    expect(percent(1, 4)).toBe('25%');
  });
});
