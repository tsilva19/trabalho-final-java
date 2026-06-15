# Architecture Documentation — Plataforma de Pedidos E-commerce

## 1. Decomposição do Domínio

### Serviços Identificados

| Serviço | Responsabilidade | Implementado? |
|---|---|---|
| **order-service** | Ciclo de vida completo do pedido: criação, itens, confirmação, cancelamento, estado | ✅ Implementado |
| **customer-service** | Cadastro e status de clientes (ativo, bloqueado, inexistente) | ❌ Simulado via WireMock |
| **catalog-service** | Catálogo de produtos, disponibilidade e preço atual | ❌ Simulado via WireMock |
| **payment-gateway** | Processamento de pagamentos externos, aprovação e rejeição | ❌ Simulado via WireMock |
| **notification-service** | Envio de notificações ao cliente (e-mail, push) | ❌ Simulado via WireMock |

---

## 2. Bounded Contexts

```
┌─────────────────────────────┐     ┌──────────────────────────┐
│       ORDER CONTEXT         │     │    CUSTOMER CONTEXT      │
│                             │     │                          │
│  Order, OrderItem, Payment  │────▶│  Customer (status, id)   │
│  OrderStatus, PaymentStatus │     │                          │
└─────────────────────────────┘     └──────────────────────────┘
             │
             ▼
┌─────────────────────────────┐     ┌──────────────────────────┐
│      CATALOG CONTEXT        │     │    PAYMENT CONTEXT       │
│                             │     │                          │
│  Product (id, price, stock) │     │  PaymentId, Status,      │
│                             │     │  GatewayResponse         │
└─────────────────────────────┘     └──────────────────────────┘
```

### Relacionamentos entre Contextos

- **Order → Customer:** Conformist. O `order-service` consume o contrato do `customer-service` sem influenciá-lo. Usa Anti-Corruption Layer (CustomerServiceAdapter) para isolar o domínio interno.
- **Order → Catalog:** Conformist. Consulta preço e disponibilidade no momento da confirmação. ACL via `CatalogServiceAdapter`.
- **Order → Payment Gateway:** Customer/Supplier. O `order-service` define o contrato de callback (webhook) que o gateway deve chamar.
- **Order → Notification:** Published Language. Envia eventos de domínio (`ORDER_PAID`, `ORDER_CANCELLED`) para notificação. Fire-and-forget.

---

## 3. Arquitetura do order-service

### Clean Architecture / Hexagonal

```
┌─────────────────────────────────────────────────────────────┐
│                     INFRASTRUCTURE                          │
│                                                             │
│  ┌──────────────┐  ┌──────────────────────────────────────┐ │
│  │  REST API    │  │           OUT ADAPTERS               │ │
│  │  Controllers │  │  ┌──────────┐  ┌───────────────────┐ │ │
│  │  (Spring MVC)│  │  │ JPA      │  │  WebClient        │ │ │
│  └──────┬───────┘  │  │ Adapters │  │  (WireMock)       │ │ │
│         │          │  └────┬─────┘  └────────┬──────────┘ │ │
│  ┌──────▼──────────────────────────────────────────────┐   │ │
│  │                    APPLICATION                      │   │ │
│  │                                                     │   │ │
│  │  CreateOrderService   ConfirmOrderService           │   │ │
│  │  AddItemService       InitiatePaymentService        │   │ │
│  │  ProcessCallbackService  CancelOrderService         │   │ │
│  └──────────────────────┬──────────────────────────────┘   │ │
│                         │                                   │ │
│  ┌──────────────────────▼──────────────────────────────┐   │ │
│  │                      DOMAIN                         │   │ │
│  │                                                     │   │ │
│  │  Order  OrderItem  Payment  Money  OrderStatus      │   │ │
│  │  port/in (use case interfaces)                      │   │ │
│  │  port/out (repository + service interfaces)         │   │ │
│  └─────────────────────────────────────────────────────┘   │ │
└─────────────────────────────────────────────────────────────┘
```

---

## 4. Comunicação entre Serviços

### Contratos de API (Síncrono — HTTP REST)

#### Customer Service
```
GET /customers/{customerId}
200: { "id": "...", "name": "...", "status": "ACTIVE" }
422: { "title": "Customer Blocked", "status": 422 }
404: { "title": "Customer Not Found", "status": 404 }
```

#### Catalog Service
```
GET /products/{productId}
200: { "id": "...", "name": "...", "price": 99.90, "currency": "BRL", "status": "AVAILABLE" }
422: { "title": "Product Unavailable", "status": 422 }
404: { "title": "Product Not Found", "status": 404 }
```

#### Payment Gateway
```
POST /payments
Body: { "orderId": "...", "amount": 99.90, "currency": "BRL" }
200: { "paymentId": "...", "status": "APPROVED" | "REJECTED" }
503: gateway instável

Callback (recebido pelo order-service):
POST /api/v1/payments/{paymentId}/callback
Body: { "status": "APPROVED" | "REJECTED", "reason": "..." }
```

#### Notification Service
```
POST /notifications
Body: { "customerId": "...", "event": "ORDER_PAID", "orderId": "..." }
202: { "notificationId": "...", "status": "QUEUED" }
```

---

## 5. Decisões de Design (ADRs)

### ADR-001: Optimistic Locking para Controle de Concorrência

**Contexto:** Dois processos podem tentar modificar o mesmo pedido simultaneamente (ex: confirmação dupla, callback duplicado).

**Decisão:** Usar `@Version` (Optimistic Locking via JPA/Hibernate) na entidade `Order` e `Payment`.

**Justificativa:** Pedidos têm baixa contenção — a maioria das operações é em pedidos distintos. Pessimistic Locking causaria lock de banco desnecessário e reduziria throughput. O Optimistic Locking detecta conflito somente quando ocorre e retorna HTTP 409 (Conflict) com mensagem clara para retry.

**Trade-off:** Em cenários de altíssima contenção no mesmo pedido, pode haver mais retries. Aceitável para o contexto de e-commerce.

---

### ADR-002: Preço Calculado no Momento da Confirmação

**Contexto:** Produtos têm preços dinâmicos — podem mudar entre a adição do item e a confirmação do pedido.

**Decisão:** Armazenar o preço do item somente na confirmação, buscando o valor atual do Catalog Service.

**Justificativa:** Garante que o cliente paga o preço correto no momento do commit. O preço no carrinho (PENDING) é indicativo — o preço final é definido na confirmação, comportamento padrão de e-commerces.

**Trade-off:** O cliente pode ver o preço mudando entre adicionar e confirmar. Mitigado por exibir aviso na UI (fora do escopo deste serviço).

---

### ADR-003: Idempotência via Idempotency-Key Header

**Contexto:** Operações de mutação podem ser reenviadas pelo cliente (retry, double-click, timeout).

**Decisão:** Suportar header `Idempotency-Key` em todos os endpoints POST. Resultado é armazenado por 24h e retornado sem reprocessamento.

**Justificativa:** Padrão amplamente adotado em APIs financeiras (Stripe, Adyen). Evita duplicação de pedidos e pagamentos sem necessidade de lógica complexa no cliente.

---

### ADR-004: Circuit Breaker em Todos os Clientes HTTP

**Contexto:** Serviços externos (especialmente o gateway de pagamento) podem ficar instáveis.

**Decisão:** Resilience4j Circuit Breaker em todos os adapters HTTP, com fallback para exceção de domínio específica.

**Justificativa:** Impede que a instabilidade de um serviço externo derrube o `order-service` inteiro. O Circuit Breaker isola a falha e permite degradação elegante (ex: retornar erro claro ao invés de timeout).

---

### ADR-005: Separação de JPA Entity e Domain Entity

**Contexto:** Misturar anotações JPA com lógica de domínio polui o modelo e cria acoplamento com a infraestrutura.

**Decisão:** Duas classes distintas — `Order` (domínio puro) e `OrderJpaEntity` (persistence model) — com mapper entre elas.

**Justificativa:** Permite evoluir o schema do banco independentemente do modelo de domínio. Facilita testes unitários do domínio sem precisar de contexto Spring ou banco de dados.

---

## 6. Observabilidade

```
order-service
    │
    ├── Logs (JSON estruturado, CorrelationID via MDC)
    │       └── correlationId propagado via header X-Correlation-ID
    │
    ├── Métricas (Micrometer → Prometheus → Grafana)
    │       └── /actuator/prometheus
    │
    └── Tracing (OpenTelemetry → Jaeger)
            └── spans para cada use case e chamada HTTP externa
```

---

## 7. Segurança

- **Autenticação:** JWT Bearer Token (OAuth2 Resource Server)
- **Autorização por escopo:**
  - `orders:write` → POST /orders, POST /orders/{id}/confirm, DELETE /orders/{id}, POST /orders/{id}/items
  - `orders:read` → GET /orders, GET /orders/{id}
  - `payments:write` → POST /payments, POST /payments/{id}/callback
  - `payments:read` → GET /payments/{id}
- **OWASP Top 10 aplicados:**
  - Input validation com Bean Validation (`@Valid`, `@NotNull`, `@NotBlank`)
  - Rate limiting via Spring Cloud Gateway ou filtro customizado
  - Security headers via Spring Security (`X-Content-Type-Options`, `X-Frame-Options`, etc.)
  - Sem exposição de stack trace em erros (RFC 7807 apenas)
