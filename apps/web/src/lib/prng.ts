/**
 * Gerador pseudoaleatório determinístico (mulberry32).
 * Usado só para montar a massa de demonstração: a mesma semente gera sempre
 * os mesmos dados, então testes e apresentações são reproduzíveis.
 */
export function createRandom(seed: number) {
  let state = seed >>> 0;
  const next = (): number => {
    state = (state + 0x6d2b79f5) >>> 0;
    let t = state;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
  return {
    next,
    int(min: number, max: number): number {
      return min + Math.floor(next() * (max - min + 1));
    },
    digits(length: number): string {
      let out = '';
      for (let i = 0; i < length; i += 1) out += String(Math.floor(next() * 10));
      return out;
    },
    hex(length: number): string {
      let out = '';
      for (let i = 0; i < length; i += 1) out += Math.floor(next() * 16).toString(16);
      return out;
    },
    pick<T>(items: readonly T[]): T {
      const item = items[Math.floor(next() * items.length)];
      if (item === undefined) throw new Error('Lista vazia');
      return item;
    },
  };
}

export type Random = ReturnType<typeof createRandom>;
