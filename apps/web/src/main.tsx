// Fontes servidas pela própria aplicação (sem CDN externo), só o subconjunto latino.
import '@fontsource/ibm-plex-sans/latin-400.css';
import '@fontsource/ibm-plex-sans/latin-500.css';
import '@fontsource/ibm-plex-sans/latin-600.css';
import '@fontsource/ibm-plex-mono/latin-400.css';
import './styles/index.css';

import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { App } from './App';
import { createApiFromEnvironment } from './api/context';
import { AccessApp } from './pages/Access';

const root = document.getElementById('root');
if (!root) throw new Error('Elemento #root ausente em index.html');

const identity = import.meta.env.MODE === 'identity' || import.meta.env.VITE_DATA_SOURCE === 'identity';

createRoot(root).render(
  <StrictMode>
    {identity ? <AccessApp /> : <App api={createApiFromEnvironment()} />}
  </StrictMode>,
);
