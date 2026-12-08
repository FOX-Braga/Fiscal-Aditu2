/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** Fonte de dados do frontend. Hoje só "demo" é aceito. */
  readonly VITE_DATA_SOURCE?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
