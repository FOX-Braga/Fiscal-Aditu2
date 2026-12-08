import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderApp } from '../test/renderApp';

describe('Painel', () => {
  it('avisa que os dados são fictícios e mostra todas as empresas', async () => {
    renderApp('/');
    expect(screen.getByRole('region', { name: 'Aviso de modo demonstração' })).toHaveTextContent('Empresas, notas e valores são fictícios');
    expect(await screen.findByRole('heading', { name: 'Conciliação de novembro de 2026' })).toBeInTheDocument();
    const list = screen.getByRole('region', { name: 'Empresas' });
    expect(within(list).getAllByRole('link')).toHaveLength(6);
  });

  it('descreve a faixa de conciliação da Empresa A em texto acessível', async () => {
    renderApp('/');
    expect(
      await screen.findByRole('img', {
        name: /1\.225 em comum; 25 ausentes no SIEG; 5 só no SIEG; das ausentes: 20 confirmadas, 3 em revisão, 2 indisponíveis/,
      }),
    ).toBeInTheDocument();
  });

  it('lista o que precisa de ação humana', async () => {
    renderApp('/');
    const section = await screen.findByRole('region', { name: 'Precisa de você' });
    expect(within(section).getByText(/aguardando sua revisão/)).toBeInTheDocument();
    expect(within(section).getByText(/certificado expirado/)).toBeInTheDocument();
  });

  it('mostra estado de indisponibilidade quando a API cai e se recupera pelo botão de nova tentativa', async () => {
    const user = userEvent.setup();
    const { api } = renderApp('/');
    await screen.findByRole('heading', { name: 'Conciliação de novembro de 2026' });
    await user.click(screen.getByRole('checkbox', { name: 'Simular API fora do ar' }));
    expect(await screen.findByText('Dados indisponíveis no momento')).toBeInTheDocument();

    // A fonte volta sem que a tela saiba: só a nova tentativa do usuário recarrega.
    api.controls.setUnavailable(false);
    await user.click(screen.getByRole('button', { name: 'Tentar de novo' }));
    await waitFor(() => expect(screen.queryByText('Dados indisponíveis no momento')).not.toBeInTheDocument());
    expect(screen.getByRole('region', { name: 'Empresas' })).toBeInTheDocument();
  });

  it('desligar a falha simulada recarrega os dados sozinho', async () => {
    const user = userEvent.setup();
    renderApp('/');
    await screen.findByRole('heading', { name: 'Conciliação de novembro de 2026' });
    const toggle = screen.getByRole('checkbox', { name: 'Simular API fora do ar' });
    await user.click(toggle);
    await screen.findByText('Dados indisponíveis no momento');
    await user.click(toggle);
    await waitFor(() => expect(screen.queryByText('Dados indisponíveis no momento')).not.toBeInTheDocument());
  });
});

describe('Empresas', () => {
  it('não revela se uma empresa fora da carteira existe', async () => {
    renderApp('/empresas/emp-de-outro-escritorio');
    expect(await screen.findByText('Não encontrado')).toBeInTheDocument();
    expect(screen.getByText(/não está na sua carteira/)).toBeInTheDocument();
  });

  it('mostra o bloqueio por certificado expirado', async () => {
    renderApp('/empresas/emp-demo-d');
    expect(await screen.findByText(/Monitoramento bloqueado\./)).toBeInTheDocument();
    expect(screen.getAllByText('Expirado').length).toBeGreaterThan(0);
  });
});

describe('Auditorias', () => {
  it('auditoria com fonte incompleta não apresenta conciliação', async () => {
    renderApp('/auditorias/aud-c-202611');
    expect(await screen.findByText(/nada foi dado como conciliado/)).toBeInTheDocument();
    expect(screen.getByText(/Sem resultado de comparação/)).toBeInTheDocument();
    expect(screen.getByText('Incompleta')).toBeInTheDocument();
    expect(screen.queryByRole('img', { name: /em comum/ })).not.toBeInTheDocument();
  });

  it('auditoria da Empresa A mostra o resultado detalhado', async () => {
    renderApp('/auditorias/aud-a-202611');
    const result = await screen.findByRole('region', { name: 'Resultado' });
    const table = within(result).getByRole('table');
    expect(within(table).getByRole('row', { name: /Em comum nas duas fontes 1\.225/ })).toBeInTheDocument();
    expect(within(table).getByRole('row', { name: /Recuperadas e confirmadas no SIEG 20/ })).toBeInTheDocument();
  });
});

describe('Divergências', () => {
  it('filtra pelo tipo pela URL e abre o detalhe com a diferença de valor', async () => {
    const user = userEvent.setup();
    renderApp('/divergencias?tipo=VALOR_DIVERGENTE');
    const rows = await screen.findAllByRole('button', { name: /^Nota \d+/ });
    expect(rows).toHaveLength(3);
    await user.click(rows[0] as HTMLElement);
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText(/a mais no relatório nacional/)).toBeInTheDocument();
  });

  it('mostra estado vazio quando nenhum filtro casa', async () => {
    const user = userEvent.setup();
    renderApp('/divergencias');
    await screen.findAllByRole('button', { name: /^Nota \d+/ });
    await user.type(screen.getByRole('searchbox'), 'nota-que-nao-existe');
    await user.click(screen.getByRole('button', { name: 'Buscar' }));
    expect(await screen.findByText('Nenhuma divergência com esses filtros')).toBeInTheDocument();
  });
});

describe('Recuperações', () => {
  it('supervisor aprova o envio e a nota passa a confirmada', async () => {
    const user = userEvent.setup();
    renderApp('/recuperacoes?id=rec-a-21');
    const dialog = await screen.findByRole('dialog');
    await user.click(await within(dialog).findByRole('button', { name: 'Aprovar envio ao SIEG' }));
    expect(await within(dialog).findByText(/Nota confirmada no SIEG por reconsulta/)).toBeInTheDocument();
    expect(within(dialog).getAllByText('Confirmada no SIEG').length).toBeGreaterThan(0);
  });

  it('XML com assinatura não validada não oferece aprovação', async () => {
    renderApp('/recuperacoes?id=rec-a-23');
    const dialog = await screen.findByRole('dialog');
    expect(await within(dialog).findByText(/O envio está bloqueado/)).toBeInTheDocument();
    expect(within(dialog).queryByRole('button', { name: 'Aprovar envio ao SIEG' })).not.toBeInTheDocument();
  });

  it('mostra a cascata de fontes na ordem em que foram consultadas', async () => {
    renderApp('/recuperacoes?id=rec-a-24');
    const dialog = await screen.findByRole('dialog');
    const steps = within(await within(dialog).findByRole('region', { name: 'Busca nas fontes' })).getAllByRole('listitem');
    expect(steps.map((s) => s.textContent?.split('Não encontrado')[0]?.replace(/^\d/, ''))).toEqual([
      'Acervo próprio',
      'ADN Nacional',
      'SEFIN Nacional',
      'Prefeitura',
    ]);
  });
});

describe('Integrações e histórico', () => {
  it('mantém as integrações do inventário em modo simulado', async () => {
    renderApp('/integracoes');
    expect(await screen.findAllByText('Simulada')).toHaveLength(6);
    expect(screen.queryByText('Produção')).not.toBeInTheDocument();
  });

  it('mostra o resultado da consulta real somente depois do clique', async () => {
    const user = userEvent.setup();
    const fetchMock = vi.fn().mockResolvedValue(Response.json({ message: 'Conexão confirmada.' }));
    vi.stubGlobal('fetch', fetchMock);
    try {
      renderApp('/integracoes');
      const button = screen.getByRole('button', { name: 'Testar conexão' });
      expect(fetchMock).not.toHaveBeenCalled();
      await user.click(button);
      expect(await screen.findByText('Conexão confirmada.')).toBeInTheDocument();
      expect(fetchMock).toHaveBeenCalledWith('/api/local/sieg/connection', expect.objectContaining({ method: 'POST' }));
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it('o histórico registra a tentativa de acesso negada', async () => {
    renderApp('/historico?categoria=ACESSO');
    expect(await screen.findByText(/Acesso negado e registrado/)).toBeInTheDocument();
    expect(screen.getByText('Negado')).toBeInTheDocument();
  });

  it('rota desconhecida mostra página não encontrada', async () => {
    renderApp('/rota-que-nao-existe');
    expect(await screen.findByRole('heading', { name: 'Página não encontrada' })).toBeInTheDocument();
  });
});
