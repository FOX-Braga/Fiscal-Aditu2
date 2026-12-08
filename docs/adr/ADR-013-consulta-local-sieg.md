# ADR-013 — Verificação local da API direta do SIEG

**Status:** Aceita  
**Data:** 08/12/2026

## Contexto

O painel de demonstração tem um fluxo de integrações e o acesso à consulta de NSUs foi validado separadamente. A API Java ainda não oferece a operação com autenticação e autorização por empresa.

## Decisão

Disponibilizar um adaptador temporário no Vite de desenvolvimento, limitado ao loopback e a requisições da própria aplicação. A consulta é iniciada pelo operador na tela Integrações. O servidor usa um token de leitura do OpenBao para acessar `kv/SIEG`, gera o JWT do SIEG e executa `consultar-nsu`. O navegador recebe o resultado da conexão, sem credenciais nem o intervalo fiscal. A operação não altera o inventário da demonstração.

Chamar o SIEG no navegador foi descartado por exigir que a chave chegasse ao cliente. A integração de produção permanece no backend e segue o ADR-011.

## Consequências

O fluxo depende de um token de leitura válido, do OpenBao local desbloqueado e de acesso HTTPS ao SIEG. O build de produção não disponibiliza o adaptador. A consulta real continua limitada ao diagnóstico da conexão até existir autorização por empresa no backend.
