# Skill: WireMock Mappings

Referência dos stubs de serviços externos usados em desenvolvimento e testes.

## Base URL

- **Docker Compose (dev):** `http://localhost:9090` (mapeado de `wiremock:8080`)
- **Testes de integração:** servidor WireMock in-process via `wiremock-spring-boot`
- **Admin UI:** `http://localhost:9090/__admin`

## Arquivos de Mapeamento

Os stubs ficam em `wiremock/mappings/`. Cada arquivo `.json` define um ou mais stubs.

## Customer Service — `GET /customers/{id}`

| UUID do cliente | Comportamento |
|---|---|
| `aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa` | Cliente ativo → `200 ACTIVE` |
| `bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb` | Cliente bloqueado → `200 BLOCKED` |
| `cccccccc-cccc-cccc-cccc-cccccccccccc` | Não encontrado → `404` |
| Qualquer outro UUID | Cliente ativo → `200 ACTIVE` (catch-all) |

```json
{ "id": "...", "name": "...", "email": "...", "status": "ACTIVE" }
```

## Catalog Service — `GET /products/{id}`

| Product ID | Comportamento |
|---|---|
| `PROD-001` | Disponível — Tênis Running X500, BRL 199,90 |
| `PROD-002` | Disponível — Mochila Sport 30L, BRL 49,90 |
| `PROD-UNAVAIL` | Indisponível → `422` |
| Qualquer outro ID | Disponível — produto genérico, BRL 99,90 |

```json
{ "id": "...", "name": "...", "status": "AVAILABLE", "price": { "amount": 199.90, "currency": "BRL" } }
```

## Payment Gateway — `POST /payments`

Responde de forma síncrona (sem callback assíncrono no ambiente padrão).

```json
{ "gatewayPaymentId": "GW-...", "status": "APPROVED" }
```

Para testar rejeição, sobrescreva o stub via Admin UI ou nos testes com `stubPaymentRejected()`.

## Notification Service — `POST /notifications`

Responde sempre `204 No Content`. Fire-and-forget — falhas são ignoradas pelo Circuit Breaker.

## Stubs nos Testes de Integração

A classe `IntegrationTestBase` fornece métodos helper para sobrescrever os stubs padrão:

```java
stubCustomerBlocked(customerId);      // força 200 BLOCKED
stubCustomerNotFound(customerId);     // força 404
stubProductUnavailable422(productId); // força 422
stubPaymentRejected();                // força REJECTED
stubPaymentGatewayServerError();      // força 500 (testa Circuit Breaker)
```

Os stubs específicos têm prioridade 1; os catch-all têm prioridade 10.
