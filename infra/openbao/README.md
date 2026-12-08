# OpenBao local

Na raiz do repositório, com as senhas locais de PostgreSQL e RabbitMQ preenchidas no `.env`, execute `docker compose up -d`. O volume `openbao-data` preserva o estado do cofre. A interface é acessível em `http://127.0.0.1:8200/ui/`.

Na primeira abertura, inicialize o cofre, guarde as chaves de desbloqueio e o token administrativo no gerenciador de senhas do escritório, desbloqueie e entre na interface. Em reinicializações, use as chaves existentes para desbloquear.

Para cadastrar a credencial de teste do SIEG, habilite um mecanismo KV versão 2 no caminho `fiscal-audit`. Crie o segredo `development/integrations/sieg` com o campo `token`. A configuração do projeto usa a referência `SIEG_SECRET_REF=fiscal-audit/development/integrations/sieg`. O cadastramento prepara o cofre para o futuro conector, que ainda precisa de contrato e autenticação implementados e validados.

A API para clientes SIEG pode exigir JWT e chave de API na mesma operação. A URL de homologação e o tipo de credencial precisam ser confirmados para o acesso contratado. [Autenticação da API SIEG](https://integracoes.sieg.com/clientes-sieg/docs/autenticacao).
