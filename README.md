# Order Service — Plataforma de Pedidos E-commerce

Backend de gerenciamento do ciclo de vida de pedidos para um marketplace, implementado em **Go** com **Clean Architecture / Hexagonal Architecture**. Todos os serviços externos são simulados via WireMock.

Desenvolvido com o auxílio da ferramenta de inteligência artificial **[Claude Code](https://claude.ai/code)** da Anthropic.

---

## Stack

| Camada | Tecnologia |
|---|---|
| Linguagem | Go 1.25 |
| Router HTTP | [chi](https://github.com/go-chi/chi) |
| Banco de dados | PostgreSQL 16 + pgx/v5 |
| Migrations | golang-migrate |
| JWT | lestrrat-go/jwx/v2 |
| Circuit Breaker | sony/gobreaker/v2 |
| Testes unitários | testify |
| Testes integração | testcontainers-go |
| Mock HTTP externo | WireMock (Docker) |

---

## Estrutura do Projeto

```
.
├── docker/                             # Configurações dos serviços de suporte
├── wiremock/                           # Stubs dos serviços externos
├── docker-compose.yml
├── order-service-go/                   # Código-fonte da aplicação Go
│   ├── cmd/
│   │   └── server/
│   │       └── main.go                # Entry point: wiring de dependências, router, graceful shutdown
│   ├── internal/
│   │   ├── domain/
│   │   │   ├── errors/
│   │   │   │   └── errors.go          # Erros de domínio tipados (RFC 7807)
│   │   │   ├── model/
│   │   │   │   ├── order.go           # Agregado Order (raiz)
│   │   │   │   ├── order_item.go      # Entidade OrderItem
│   │   │   │   ├── order_status.go    # FSM OrderStatus
│   │   │   │   ├── payment.go         # Agregado Payment
│   │   │   │   ├── payment_status.go  # FSM PaymentStatus
│   │   │   │   └── money.go           # Value Object Money
│   │   │   └── port/
│   │   │       ├── in/
│   │   │       │   └── usecases.go    # Interfaces de entrada (use cases)
│   │   │       └── out/
│   │   │           └── ports.go       # Interfaces de saída (repos, serviços externos)
│   │   ├── application/
│   │   │   └── usecase/
│   │   │       ├── create_order.go
│   │   │       ├── add_item.go
│   │   │       ├── confirm_order.go
│   │   │       ├── cancel_order.go
│   │   │       ├── get_order.go
│   │   │       ├── initiate_payment.go
│   │   │       ├── get_payment.go
│   │   │       └── process_callback.go
│   │   └── infrastructure/
│   │       ├── adapter/
│   │       │   ├── in/web/
│   │       │   │   ├── order_handler.go      # Handlers REST de pedidos
│   │       │   │   ├── payment_handler.go    # Handlers REST de pagamentos
│   │       │   │   ├── middleware.go         # CorrelationID, Logger, JWTAuth
│   │       │   │   ├── problem.go            # RFC 7807 Problem Details
│   │       │   │   └── dto/
│   │       │   │       ├── request.go
│   │       │   │       └── response.go
│   │       │   └── out/
│   │       │       ├── http/
│   │       │       │   ├── customer_adapter.go
│   │       │       │   ├── catalog_adapter.go
│   │       │       │   ├── payment_gateway_adapter.go
│   │       │       │   └── notification_adapter.go
│   │       │       └── persistence/
│   │       │           ├── order_repository.go
│   │       │           ├── payment_repository.go
│   │       │           └── idempotency_repository.go
│   │       └── config/
│   │           └── config.go
│   ├── migrations/                    # golang-migrate SQL files
│   ├── bruno/                         # Coleção Bruno para testes de API
│   │   ├── environments/local.bru
│   │   ├── auth/
│   │   ├── orders/
│   │   ├── payments/
│   │   ├── cenarios-de-erro/
│   │   └── saude/
│   ├── test/integration/
│   ├── Dockerfile
│   └── .env.example
```

**Regra de dependência:** `domain` não importa nada de `application` ou `infrastructure`. As dependências sempre apontam para dentro.

---

## Modelo de Estados do Pedido

```
PENDING → CONFIRMED → PAYMENT_PENDING → PAID
                   ↘               ↘
                  CANCELLED      CANCELLED (após 3 rejeições)
```

| Transição | Trigger |
|---|---|
| PENDING → CONFIRMED | `POST /orders/{id}/confirm` (requer ≥1 item) |
| PENDING → CANCELLED | `DELETE /orders/{id}` |
| CONFIRMED → PAYMENT_PENDING | `POST /payments` |
| CONFIRMED → CANCELLED | `DELETE /orders/{id}` |
| PAYMENT_PENDING → PAID | callback APPROVED |
| PAYMENT_PENDING → CONFIRMED | callback REJECTED (tentativas < 3) |
| PAYMENT_PENDING → CANCELLED | callback REJECTED (tentativas = 3) |

---

## Regras de Negócio

1. **Cliente ativo:** validado via WireMock antes de criar pedido
2. **Um pedido ativo por cliente:** rejeita se já existir em PENDING/CONFIRMED/PAYMENT_PENDING
3. **Preço no momento da confirmação:** busca preço do produto no WireMock ao confirmar, não ao adicionar item
4. **Produto duplicado:** incrementa quantidade, nunca cria item duplicado
5. **Idempotência:** confirmação, pagamento e callback são idempotentes via `Idempotency-Key`
6. **Concorrência:** Optimistic Locking via campo `version` nas tabelas `orders` e `payments`
7. **Máximo 3 tentativas de pagamento:** cancela automaticamente após 3 rejeições
8. **Pedido cancelado:** imutável — nenhuma operação permitida
9. **Pedido pago:** não pode ser cancelado

---

## API REST

Base: `http://localhost:8080/api/v1`

### Pedidos

```
POST   /orders                          Criar pedido
POST   /orders/{id}/items               Adicionar item
POST   /orders/{id}/confirm             Confirmar pedido   [Idempotency-Key]
DELETE /orders/{id}                     Cancelar pedido
GET    /orders/{id}                     Buscar pedido
GET    /orders?customerId={uuid}        Listar pedidos do cliente
```

### Pagamentos

```
POST   /payments                        Iniciar pagamento  [Idempotency-Key]
GET    /payments/{id}                   Buscar pagamento
POST   /payments/{id}/callback          Callback do gateway [Idempotency-Key]
```

### Saúde

```
GET    /health                          Liveness probe (sem autenticação)
```

Todas as respostas de erro seguem **RFC 7807 (Problem Details)**.

---

## Variáveis de Ambiente

```bash
cd order-service-go
cp .env.example .env
```

| Variável | Padrão | Descrição |
|---|---|---|
| `DB_HOST` | `localhost` | Host do PostgreSQL |
| `DB_PORT` | `5432` | Porta do PostgreSQL |
| `DB_USERNAME` | `order_user` | Usuário do banco |
| `DB_PASSWORD` | `secret` | Senha do banco |
| `DB_NAME` | `orderdb` | Nome do banco |
| `DATABASE_URL` | — | URL completa (sobrescreve as anteriores) |
| `WIREMOCK_BASE_URL` | `http://localhost:9090` | Base URL dos serviços mockados |
| `JWT_ISSUER_URI` | — | Issuer do Keycloak (vazio = sem JWT) |
| `SERVER_PORT` | `8080` | Porta do servidor HTTP |

---

## Como Iniciar a Aplicação

### Pré-requisitos

| Ferramenta | Versão mínima |
|---|---|
| Go | 1.25 |
| Docker Desktop | 24.x |

### 1. Subir a infraestrutura

```bash
# Da raiz do repositório
docker compose up -d
```

| Serviço | Porta |
|---|---|
| PostgreSQL | 5432 |
| WireMock | 9090 |
| Keycloak | 8180 |

### 2. Rodar o servidor

```bash
cd order-service-go
cp .env.example .env

export $(cat .env | xargs)
go run ./cmd/server
```

O servidor inicia na porta **8080** e aplica as migrations automaticamente.

### 3. Verificar saúde

```bash
curl -s http://localhost:8080/health
# {"status":"UP"}
```

### 4. Via Docker (opcional)

```bash
cd order-service-go
docker build -t order-service-go:local .

docker run --rm \
  --network trabalho-final-java_marketplace-net \
  -p 8080:8080 \
  -e DB_HOST=postgres \
  -e DB_USERNAME=order_user \
  -e DB_PASSWORD=secret \
  -e DB_NAME=orderdb \
  -e WIREMOCK_BASE_URL=http://wiremock:8080 \
  order-service-go:local
```

---

## Como Rodar os Testes

### Testes Unitários

Sem dependências externas — rodam completamente em memória:

```bash
cd order-service-go

# Rodar todos os testes unitários
go test ./internal/... -v

# Com cobertura
go test ./internal/... -cover -coverprofile=coverage.out
go tool cover -html=coverage.out -o coverage.html
```

| Pacote | O que testa |
|---|---|
| `internal/domain/model` | Money (aritmética, validação), Order (FSM completo, regras de negócio) |
| `internal/application/usecase` | CreateOrder, ConfirmOrder, InitiatePayment, ProcessCallback (com stubs) |

### Testes de Integração

Usam **Testcontainers** — o Docker deve estar rodando. O PostgreSQL real é iniciado automaticamente:

```bash
cd order-service-go

# Rodar testes de integração
go test ./test/integration/... -v -timeout 120s

# Rodar tudo (unitários + integração)
go test ./... -v -timeout 120s
```

Cobertura dos testes de integração:

- Fluxo completo: criar → adicionar item → confirmar → pagar (gateway aprova)
- Cancelamento de pedido
- Rejeição de pedido duplicado (409)
- Listagem de pedidos por cliente
- Callback de pagamento rejeitado (retorno a CONFIRMED)

---

## Testando com Bruno

A coleção está em `order-service-go/bruno/`. Abra essa pasta no Bruno como uma coleção existente.

### Configuração inicial

1. Abra o Bruno e clique em **Open Collection**
2. Selecione a pasta `order-service-go/bruno/`
3. No canto superior direito, selecione o environment **local**

O environment `local` já vem pré-configurado com todas as variáveis necessárias:

![Variáveis de ambiente no Bruno](img/variaveis.png)

| Variável | Valor padrão |
|---|---|
| `baseUrl` | `http://localhost:8080` |
| `keycloakUrl` | `http://localhost:8180` |
| `clientId` | `order-service-client` |
| `clientSecret` | `order-service-secret` *(secret)* |
| `customerId` | `550e8400-e29b-41d4-a716-446655440000` |
| `token` | *(preenchido automaticamente)* |
| `orderId` | *(preenchido automaticamente)* |
| `paymentId` | *(preenchido automaticamente)* |

### Fluxo principal (happy path)

Os scripts `post-response` salvam automaticamente `token`, `orderId` e `paymentId` — não é necessário copiar IDs manualmente. O `Idempotency-Key` é gerado automaticamente via script `pre-request`.

---

**Passo 1 — Obter Token JWT** (`auth/01-obter-token-jwt`)

Autentica no Keycloak com `client_credentials` e salva o `access_token` na variável `token`.

![Obter Token JWT](img/token.png)

---

**Passo 2 — Criar Pedido** (`orders/01-criar-pedido`)

Cria um novo pedido em status `PENDING`. O `orderId` é salvo automaticamente.

![Criar Pedido](img/cria-pedido.png)

---

**Passo 3 — Adicionar Item** (`orders/02-adicionar-item`)

Adiciona PROD-001 (Tênis Running X500, quantidade 2). O preço ainda não é aplicado — isso ocorre na confirmação.

![Adicionar Item 1](img/adciona-item1-pedido.png)

---

**Passo 4 — Adicionar Segundo Item** (`orders/02b-adicionar-segundo-item`)

Adiciona PROD-002 (Mochila Sport 30L, quantidade 1).

![Adicionar Item 2](img/adciona-item2-pedido.png)

---

**Passo 5 — Confirmar Pedido** (`orders/03-confirmar-pedido`)

O serviço busca o preço atual de cada item no WireMock e trava os valores no pedido. Status vai para `CONFIRMED`.

![Confirmar Pedido](img/confirma-pedido.png)

---

**Passo 6 — Iniciar Pagamento** (`payments/01-iniciar-pagamento`)

O WireMock aprova o pagamento. O pedido transita automaticamente para `PAID`.

![Iniciar Pagamento](img/inici-pagamento.png)

---

**Passo 7 — Verificar Status Final** (`orders/05-listar-pedidos-cliente`)

Confirma que o pedido está em `PAID` com os preços e totais calculados.

![Verificar Status Final](img/verifica-status-pagamento.png)

### Cenários de erro

| Requisição | Comportamento esperado |
|---|---|
| Cliente Bloqueado | `422` — customerId `bbbbbbbb-...` bloqueado no WireMock |
| Cliente Não Encontrado | `404` — customerId `cccccccc-...` inexistente no WireMock |
| Pedido Duplicado | `409` — já existe pedido ativo para o mesmo `customerId` |
| Produto Indisponível | `422` — adicione `PROD-UNAVAIL` e tente confirmar |

### Testando rejeição de pagamento (3 tentativas)

1. Crie e confirme um pedido normalmente
2. Use **Iniciar Pagamento (Forçar Rejeição)** — o WireMock sempre rejeita o `orderId` especial `99999999-9999-9999-9999-999999999999`
3. Na 1ª e 2ª rejeição: pedido retorna para `CONFIRMED`
4. Na 3ª rejeição: pedido vai para `CANCELLED` automaticamente

### Modo sem JWT (desenvolvimento local)

Deixe `JWT_ISSUER_URI` vazio no `.env` — o middleware JWT é desativado e nenhuma requisição precisa de token:

```bash
# order-service-go/.env
# JWT_ISSUER_URI=   ← comentar ou deixar vazio
```

---

## Ferramentas de suporte

| Ferramenta | URL | Credenciais |
|---|---|---|
| Keycloak Admin | http://localhost:8180 | `admin` / `admin` |
| WireMock Admin | http://localhost:9090/__admin | — |

---

## Encerrando o ambiente

```bash
# Para os containers
docker compose down

# Para e apaga volumes (banco zerado na próxima subida)
docker compose down -v
```
