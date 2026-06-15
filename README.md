# Order Service — Plataforma de Pedidos E-commerce

Aplicação criada em conjunto com a inteligência artificial **Claude Code** da Anthropic, seguindo os princípios da Arquitetura Hexagonal. O projeto simula um backend de gerenciamento do ciclo de vida de pedidos para um marketplace, com todos os serviços externos simulados via WireMock.

---

## Pré-requisitos

| Ferramenta | Versão mínima |
|---|---|
| Docker Desktop | 24.x |
| Java JDK | 21 |
| Maven | 3.9 |
| Bruno ou Postman | qualquer |

---

## Subindo o ambiente

### 1. Suba a infraestrutura

```bash
docker compose down -v   # limpa estado anterior (opcional)
docker compose up -d
```

Aguarde todos os serviços ficarem saudáveis (~60 s na primeira vez):

```bash
docker compose ps
```

Todos devem aparecer como `healthy`.

> **O que `docker compose up -d` sobe?**
> O serviço `order-service` está marcado com `profiles: ["app"]` no `docker-compose.yml`, por isso ele **não sobe** com o comando simples acima. Apenas a infraestrutura de suporte é iniciada:
>
> | Serviço | Porta |
> |---|---|
> | PostgreSQL | 5432 |
> | WireMock | 9090 |
> | Keycloak | 8180 |
> | Prometheus | 9091 |
> | Grafana | 3000 |
> | Jaeger | 16686 |
>
> Isso é intencional: no fluxo de desenvolvimento você roda a aplicação localmente (próximo passo) para ter hot-reload e acesso fácil ao debugger.

### 2. Rode a aplicação localmente

```bash
mvn spring-boot:run -pl order-service
```

Ou pela sua IDE (IntelliJ, VS Code etc.) — sem configuração extra necessária.

A aplicação sobe na porta **8080** e conecta automaticamente ao banco e ao WireMock rodando no Docker.

> **Atenção — conflito de porta:** se você subir a aplicação dentro do Docker com `docker compose up -d --profile app`, ela já estará ocupando a porta **8080**. Tentar startá-la localmente ao mesmo tempo resultará em erro `Address already in use`. Use um modo ou outro, nunca os dois simultaneamente.

### 3. Confirme que está de pé

```bash
curl -s http://localhost:8080/actuator/health
```

Resposta esperada: `{"status":"UP",...}`

---

## Configurando Bruno ou Postman

### Variáveis de ambiente

Crie um **Environment** (Bruno: *Environments → New* / Postman: *Environments → Add*) com as variáveis abaixo:

| Variável | Valor inicial |
|---|---|
| `baseUrl` | `http://localhost:8080` |
| `keycloakUrl` | `http://localhost:8180` |
| `token` | *(deixe vazio — será preenchido automaticamente)* |

---

## Autenticação — obtendo o token JWT

![Obtendo o token JWT](img/token.png)

Crie uma requisição com as configurações abaixo. Após executar, copie o valor de `access_token` e cole na variável de ambiente `token`.

```
Método:       POST
URL:          {{keycloakUrl}}/realms/marketplace/protocol/openid-connect/token
Content-Type: application/x-www-form-urlencoded
```

**Body (form fields):**

| Chave | Valor |
|---|---|
| `grant_type` | `client_credentials` |
| `client_id` | `order-service-client` |
| `client_secret` | `order-service-secret` |

**Resposta esperada:**
```json
{
  "access_token": "eyJhbGci...",
  "expires_in": 300,
  "token_type": "Bearer",
  "scope": "orders:read orders:write payments:read payments:write"
}
```

> O token expira em **5 minutos**. Repita a requisição quando expirar.

**Como usar o token nas próximas requisições:**

Em todas as requisições da API, adicione o header:

```
Authorization: Bearer {{token}}
```

> No Postman: aba *Authorization → Bearer Token → `{{token}}`*
> No Bruno: aba *Auth → Bearer → `{{token}}`*

---

## Fluxo completo de negócio

Execute as requisições na ordem abaixo. Salve os IDs retornados nas variáveis de ambiente para usá-los nas próximas etapas.

---

### 1. Criar pedido

![Criar pedido](img/1.%20Criar%20pedido.png)

```
Método:        POST
URL:           {{baseUrl}}/api/v1/orders
Authorization: Bearer {{token}}
Content-Type:  application/json
```

**Body:**
```json
{
  "customerId": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"
}
```

**Resposta `201 Created`:**
```json
{
  "id": "...",
  "customerId": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
  "status": "PENDING",
  "items": [],
  "createdAt": "..."
}
```

> Salve o valor de `id` na variável `orderId`.

---

### 2. Adicionar item ao pedido

![Adicionar item 1 ao pedido](img/2.%20Adicionar%20item%201%20ao%20pedido.png)

![Adicionar item 2 ao pedido](img/2.%20Adicionar%20item%202%20ao%20pedido.png)

```
Método:        POST
URL:           {{baseUrl}}/api/v1/orders/{{orderId}}/items
Authorization: Bearer {{token}}
Content-Type:  application/json
```

**Body:**
```json
{
  "productId": "PROD-001",
  "productName": "Tênis Running X500",
  "quantity": 2
}
```

**Resposta `200 OK`** — retorna o pedido atualizado com o item incluído.

> Repita para adicionar mais itens (ex: `PROD-002`).

---

### 3. Confirmar pedido

![Confirmar pedido](img/3.%20Confirmar%20pedido.png)

O preço dos produtos é buscado no WireMock neste momento e travado no pedido.

```
Método:        POST
URL:           {{baseUrl}}/api/v1/orders/{{orderId}}/confirm
Authorization: Bearer {{token}}
Content-Type:  application/json
```

**Headers obrigatórios:**

| Header | Valor |
|---|---|
| `Idempotency-Key` | qualquer UUID único (ex: `550e8400-e29b-41d4-a716-446655440000`) |

**Sem body.**

**Resposta `200 OK`:**
```json
{
  "id": "...",
  "status": "CONFIRMED",
  ...
}
```

---

### 4. Iniciar pagamento

![Iniciar pagamento](img/4.%20Iniciar%20pagamento.png)

```
Método:        POST
URL:           {{baseUrl}}/api/v1/payments
Authorization: Bearer {{token}}
Content-Type:  application/json
```

**Headers obrigatórios:**

| Header | Valor |
|---|---|
| `Idempotency-Key` | outro UUID único diferente do anterior |

**Body:**
```json
{
  "orderId": "{{orderId}}"
}
```

**Resposta `201 Created`:**
```json
{
  "id": "...",
  "orderId": "...",
  "status": "APPROVED",
  "gatewayPaymentId": "GW-...",
  ...
}
```

> O WireMock responde de forma **síncrona** com `APPROVED`, então o pedido já vai direto para `PAID` nesta chamada. Não é necessário nenhum callback separado.

---

### 5. Verificar status final do pedido

![Verificar status final do pedido](img/5.%20Verificar%20status%20final%20do%20pedido.png)

```
Método:        GET
URL:           {{baseUrl}}/api/v1/orders/{{orderId}}
Authorization: Bearer {{token}}
```

**Resposta `200 OK`:**
```json
{
  "id": "...",
  "status": "PAID",
  ...
}
```

---

## Outras operações

### Cancelar pedido

Funciona nos estados `PENDING` e `CONFIRMED`. Pedido `PAID` não pode ser cancelado.

```
Método:        DELETE
URL:           {{baseUrl}}/api/v1/orders/{{orderId}}
Authorization: Bearer {{token}}
```

---

### Listar pedidos de um cliente

```
Método:        GET
URL:           {{baseUrl}}/api/v1/orders?customerId=aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa
Authorization: Bearer {{token}}
```

---

### Buscar pagamento por ID

```
Método:        GET
URL:           {{baseUrl}}/api/v1/payments/{{paymentId}}
Authorization: Bearer {{token}}
```

---

### Callback do gateway (uso avançado)

O endpoint de callback existe para gateways que respondem de forma assíncrona. Com o WireMock atual o fluxo é síncrono e **este endpoint não é chamado no fluxo normal**. Caso queira testá-lo manualmente:

```
Método:        POST
URL:           {{baseUrl}}/api/v1/payments/{{paymentId}}/callback
Authorization: Bearer {{token}}
Content-Type:  application/json
```

**Body:**
```json
{
  "gatewayPaymentId": "GW-MANUAL-TEST-001",
  "status": "APPROVED"
}
```

Para testar rejeição, use `"status": "REJECTED"`. Após **3 rejeições** (com `Idempotency-Key` diferentes em cada `POST /api/v1/payments`), o pedido é cancelado automaticamente.

---

## Cenários de teste via WireMock

### Clientes (campo `customerId` no corpo do pedido)

| UUID | Comportamento |
|---|---|
| Qualquer outro UUID | Cliente ativo — pedido criado normalmente |
| `bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb` | Cliente bloqueado → `422 Unprocessable Entity` |
| `cccccccc-cccc-cccc-cccc-cccccccccccc` | Cliente não encontrado → `404 Not Found` |

### Produtos (campo `productId` ao adicionar item)

| Produto | Comportamento |
|---|---|
| `PROD-001` | Disponível — Tênis Running X500, BRL 199,90 |
| `PROD-002` | Disponível — Mochila Sport 30L, BRL 49,90 |
| `PROD-UNAVAIL` | Indisponível → `422` ao confirmar o pedido |
| Qualquer outro ID | Disponível — produto genérico, BRL 99,90 |

---

## Swagger UI

Documentação interativa completa de todos os endpoints, schemas e exemplos.

**URL:** [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html)

1. Acesse a URL acima
2. Clique em **Authorize** (cadeado no canto superior direito)
3. Cole o valor do `access_token` no campo `bearer-jwt`
4. Clique em **Authorize** e use **Try it out** em qualquer endpoint

---

## Ferramentas de observabilidade

| Ferramenta | URL | Credenciais |
|---|---|---|
| Keycloak Admin | http://localhost:8180 | `admin` / `admin` |
| Jaeger (traces) | http://localhost:16686 | — |
| Grafana (dashboards) | http://localhost:3000 | `admin` / `admin` |
| Prometheus (métricas) | http://localhost:9091 | — |
| WireMock Admin | http://localhost:9090/__admin | — |

---

## Executando os testes

```bash
# Testes unitários (sem Docker)
mvn test -pl order-service

# Testes de integração (requer Docker Desktop rodando)
mvn verify -pl order-service
```

### Como os testes estão organizados

| Tipo | Localização | Convenção de nome | Quando rodam |
|---|---|---|---|
| Unitários | `domain/model/`, `application/usecase/` | `*Test.java` | `mvn test` e `mvn verify` |
| Integração | raiz do pacote de testes | `*IT.java` | apenas `mvn verify` |

Os testes de integração seguem o padrão `*IT.java` reconhecido pelo **Maven Failsafe Plugin**, que os executa somente na fase `verify`. Isso garante que `mvn test` rode exclusivamente os testes unitários — sem precisar do Docker ativo.

Os testes unitários usam `*Test.java`, reconhecidos pelo **Maven Surefire Plugin**, e não dependem de nenhuma infraestrutura externa.

> **Atenção:** não renomeie os arquivos `*IT.java` para `*Test.java` — isso faria o Maven Surefire tentar executá-los durante `mvn test`, falhando por falta de Docker.

---

## Encerrando o ambiente

```bash
# Para os containers (mantém dados do banco e Grafana)
docker compose down

# Para e apaga tudo, incluindo volumes (banco zerado na próxima subida)
docker compose down -v
```

---

## Como o backend funciona — Arquitetura Hexagonal

O projeto segue a **Arquitetura Hexagonal** (também chamada de Ports & Adapters ou Clean Architecture). A ideia central é simples: o domínio de negócio fica no centro e nunca sabe quem o chama nem quem o serve. Tudo ao redor dele são adaptadores intercambiáveis.

---

### As três camadas

```
┌────────────────────────────────────────────────────────────┐
│  INFRASTRUCTURE  (Spring, JPA, WebClient, REST controllers) │
│                                                            │
│   ┌──────────────────────────────────────────────────┐    │
│   │  APPLICATION  (Use Cases / Serviços de aplicação) │    │
│   │                                                  │    │
│   │   ┌──────────────────────────────────────────┐  │    │
│   │   │  DOMAIN  (Entidades, VOs, Regras puras)  │  │    │
│   │   └──────────────────────────────────────────┘  │    │
│   └──────────────────────────────────────────────────┘    │
└────────────────────────────────────────────────────────────┘
```

**Regra absoluta de dependência:** as setas sempre apontam para dentro. O `domain` não importa nada de `application` nem de `infrastructure`. O `application` não importa nada de `infrastructure`. Isso garante que o núcleo do negócio pode ser testado sem Spring, sem banco, sem HTTP.

---

### Camada 1 — Domain (o coração)

Localização: `domain/model/`, `domain/port/`, `domain/exception/`

#### Agregados

**`Order`** é o agregado principal. Ele encapsula toda a máquina de estados do pedido e não permite que nenhum código externo quebre suas invariantes:

```
PENDING → CONFIRMED → PAYMENT_PENDING → PAID
       ↘            ↘                ↘
      CANCELLED   CANCELLED        CANCELLED (3ª rejeição)
```

O `Order` expõe métodos de transição (`confirm()`, `startPayment()`, `markPaid()`, `rejectPayment()`, `cancel()`) que primeiro verificam se a transição é válida via `OrderStatus.canTransitionTo()` e lançam `InvalidOrderStateException` se não for.

**`Payment`** representa uma tentativa de pagamento junto ao gateway. Um pedido pode ter até 3 pagamentos (`MAX_PAYMENT_ATTEMPTS = 3`).

#### Value Objects

- **`Money`** — imutável, garante escala de 2 casas decimais, valida código de moeda ISO 4217 (`[A-Z]{3}`), lança exceção em operações entre moedas diferentes. Operações retornam novas instâncias.
- **`OrderId`, `CustomerId`, `PaymentId`** — wrappers tipados em torno de `UUID`. Evitam passar um `customerId` onde se espera um `orderId` em tempo de compilação.

#### Portas (Ports)

As portas são **interfaces Java puras** — zero Spring. Existem dois tipos:

| Tipo | Exemplos | Papel |
|---|---|---|
| **Portas de entrada** (`port/in`) | `CreateOrderUseCase`, `ConfirmOrderUseCase` | Definem o que o sistema pode fazer — contratos que os controllers chamam |
| **Portas de saída** (`port/out`) | `OrderRepository`, `CustomerServicePort`, `PaymentGatewayPort` | Definem o que o sistema precisa — contratos que a infraestrutura implementa |

O domínio depende das portas de saída apenas como interfaces. Quem as implementa (JPA, WebClient, WireMock) é detalhe de infraestrutura.

---

### Camada 2 — Application (orquestradores)

Localização: `application/usecase/`

Os serviços de aplicação implementam as portas de entrada e orquestram o fluxo de cada caso de uso. Conhecem o domínio e as portas de saída, mas não sabem nada sobre HTTP, JPA ou banco.

**Fluxo de criação de pedido (`CreateOrderService`):**
1. `customerServicePort.validateActive(customerId)` — valida cliente via WireMock
2. `orderRepository.existsActiveOrderForCustomer()` — garante "1 pedido ativo por cliente"
3. `Order.create(customerId)` — método de fábrica do domínio
4. `orderRepository.save(order)` — persiste

**Fluxo de confirmação (`ConfirmOrderService`):**
1. Verifica chave de idempotência — retorna resultado anterior se já processado
2. Para cada item: `catalogServicePort.getProduct()` — busca preço atual no WireMock
3. `order.applyItemPrice()` — trava o preço no momento da confirmação
4. `order.confirm()` — domínio valida: ≥ 1 item, estado PENDING
5. Salva e registra chave de idempotência

**Fluxo de pagamento (`InitiatePaymentService`):**
1. Verifica idempotência
2. Carrega `Order` — deve estar CONFIRMED
3. `paymentGatewayPort.requestPayment()` — chama WireMock sincronamente
4. `order.startPayment()` — CONFIRMED → PAYMENT_PENDING
5. Se APPROVED: `payment.approve()` + `order.markPaid()`  
   Se REJECTED: `payment.reject()` + `order.rejectPayment()` (auto-cancela na 3ª rejeição)
6. Salva `Payment` e `Order` numa mesma transação
7. Notificação fire-and-forget via `NotificationServicePort`

---

### Camada 3 — Infrastructure (adaptadores)

Localização: `infrastructure/adapter/`

É onde vivem todas as dependências externas. Implementa as portas definidas pelo domínio.

#### Adaptadores de entrada — REST

Os controllers (`OrderController`, `PaymentController`) são finos: recebem o request, traduzem para o comando do caso de uso, delegam, mapeiam a resposta de domínio para um DTO e retornam o HTTP.

O `GlobalExceptionHandler` intercepta exceções de domínio e as transforma em respostas **RFC 7807** (Problem Details):

| Exceção | HTTP |
|---|---|
| `OrderNotFoundException` | 404 |
| `InvalidOrderStateException` | 409 |
| `CustomerBlockedException` | 422 |
| `DuplicateActiveOrderException` | 409 |

#### Adaptadores de saída — Persistência

`OrderPersistenceAdapter` converte entre entidades de domínio (`Order`) e entidades JPA (`OrderJpaEntity`) via mapper. A entidade JPA tem `@Version` para **Optimistic Locking** — se dois requests tentarem modificar o mesmo pedido ao mesmo tempo, o segundo lança `409 Conflict`.

O banco tem índices estratégicos: `idx_orders_customer_active` é um índice **parcial** (apenas pedidos ativos), que se mantém pequeno à medida que pedidos concluídos se acumulam. `idx_payments_order_pending_unique` é um UNIQUE parcial que garante **no banco** que só pode existir um pagamento PENDING por pedido.

#### Adaptadores de saída — HTTP (WireMock)

`CustomerServiceAdapter`, `CatalogServiceAdapter`, `PaymentGatewayAdapter` e `NotificationServiceAdapter` usam **Spring WebClient** com **Resilience4j**:

```
WebClient call
    → Rate Limiter   (rejeita se muitas requisições simultâneas)
    → Bulkhead       (limita concorrência)
    → Retry          (tenta novamente em falhas transientes)
    → Circuit Breaker (abre o circuito após X falhas consecutivas)
```

Se o circuito estiver aberto, `PaymentGatewayException` é lançada e a transação faz rollback — o pedido permanece `CONFIRMED` e a tentativa de pagamento não é contabilizada.

---

### Mecanismos transversais

#### Idempotência

As operações `confirm` e `initiate payment` aceitam o header `Idempotency-Key` (UUID). O `IdempotencyService` persiste a chave + resultado na tabela `idempotency_keys`. Se o mesmo UUID chegar novamente (retry, falha de rede), o resultado anterior é retornado diretamente — sem reprocessar, sem cobrar duas vezes.

#### Autenticação JWT

O `SecurityConfig` configura o Spring Security como **OAuth2 Resource Server**. Cada request precisa de um `Bearer` token emitido pelo Keycloak com os scopes `orders:read`, `orders:write`, `payments:read`, `payments:write`. O Spring valida a assinatura contra a chave pública do Keycloak automaticamente.

#### Observabilidade

- **Micrometer + Prometheus** — métricas de negócio (`order_created_total`, `payment_initiated_total`) e de infraestrutura (JVM, pool de conexões, circuit breaker)
- **OpenTelemetry + Jaeger** — traces distribuídos: cada request recebe um `trace-id` que atravessa controllers, use cases e chamadas HTTP
- **`CorrelationIdFilter`** — injeta `X-Correlation-ID` em todo response para rastreamento nos logs

---

### Fluxo completo de uma requisição

```
Bruno/Postman
    │
    │  POST /api/v1/orders   (+ Bearer token)
    ▼
[SecurityConfig]        valida JWT, extrai scopes
    ▼
[OrderController]       desserializa JSON → CreateOrderRequest
    ▼
[CreateOrderUseCase]    (interface de domínio — porta de entrada)
    ▼
[CreateOrderService]    orquestra:
    ├── CustomerServiceAdapter → WireMock GET /customers/{id}
    │                            (Rate Limiter → Bulkhead → Retry → Circuit Breaker)
    ├── OrderRepository.existsActiveOrderForCustomer() → PostgreSQL
    ├── Order.create(customerId) → novo agregado PENDING
    └── OrderRepository.save(order) → PostgreSQL
    ▼
[OrderController]       Order → OrderResponse (via OrderWebMapper)
    ▼
HTTP 201 Created   { "id": "...", "status": "PENDING", ... }
```

O domínio nunca viu HTTP, nunca viu JPA, nunca viu WireMock. Ele apenas recebeu um `CustomerId` e devolveu um `Order`. Essa separação é a essência da arquitetura hexagonal.

---

## Sobre o projeto

Este projeto foi desenvolvido com o auxílio da ferramenta de inteligência artificial **[Claude Code](https://claude.ai/code)**, da Anthropic, utilizada como assistente de programação ao longo de toda a implementação — desde a estruturação da arquitetura hexagonal até a configuração do ambiente de infraestrutura.
