# Skill: Payment Flow

Fluxo completo de pagamento do `order-service` — do início ao callback.

## Visão Geral

O `order-service` implementa dois modelos de resposta do gateway:

| Modelo | Descrição | Ambiente |
|---|---|---|
| **Síncrono** | Gateway responde `APPROVED`/`REJECTED` diretamente no `POST /payments` | WireMock (padrão) |
| **Assíncrono** | Gateway responde `PENDING` e depois chama o callback | Produção (real) |

## Fluxo Síncrono (WireMock)

```
POST /api/v1/payments
    │
    ▼
InitiatePaymentService
    ├── verifica idempotência (Idempotency-Key)
    ├── carrega Order (deve estar CONFIRMED)
    ├── order.startPayment() → PAYMENT_PENDING
    ├── paymentGatewayPort.requestPayment() → WireMock POST /payments
    │       ├── APPROVED → payment.approve() + order.markPaid() → PAID
    │       └── REJECTED → payment.reject() + order.rejectPayment()
    │               ├── tentativas < 3 → volta a CONFIRMED
    │               └── tentativas = 3 → CANCELLED (auto-cancelamento)
    └── salva Payment + Order numa transação
        notifica fire-and-forget
```

## Fluxo Assíncrono (callback)

```
POST /api/v1/payments
    → gateway retorna PENDING
    → order permanece PAYMENT_PENDING

POST /api/v1/payments/{paymentId}/callback
    → ProcessPaymentCallbackService
    → APPROVED: payment.approve() + order.markPaid()
    → REJECTED: payment.reject() + order.rejectPayment()
```

## Idempotência

- `POST /payments` requer header `Idempotency-Key` (UUID)
- `POST /payments/{id}/callback` requer header `Idempotency-Key` (UUID)
- Mesma chave → retorna resultado anterior sem reprocessar, sem cobrar duas vezes
- Chaves diferentes → nova tentativa de pagamento (limitada a 3)

## Auto-cancelamento após 3 Rejeições

```java
// Em Order.rejectPayment():
paymentAttempts++;
if (paymentAttempts >= MAX_PAYMENT_ATTEMPTS) {   // MAX = 3
    status = OrderStatus.CANCELLED;
} else {
    status = OrderStatus.CONFIRMED;               // permite nova tentativa
}
```

## Circuit Breaker no Gateway

Se o gateway retornar 5xx (ou timeout), o `PaymentGatewayAdapter` lança `PaymentGatewayException`:
- A transação faz rollback — `Order` permanece `CONFIRMED`
- A tentativa de pagamento **não é contabilizada** (o banco não persiste o `Payment`)
- A resposta HTTP ao cliente é `502 Bad Gateway`
- O Circuit Breaker abre após 30% de falhas e aguarda 30s para tentar novamente

## Endpoints

| Método | Path | Requer |
|---|---|---|
| `POST` | `/api/v1/payments` | `payments:write` + `Idempotency-Key` |
| `GET` | `/api/v1/payments/{id}` | `payments:read` |
| `POST` | `/api/v1/payments/{id}/callback` | `payments:write` + `Idempotency-Key` |

## Status do Pagamento

| Status | Significado |
|---|---|
| `PENDING` | Aguardando resposta do gateway (somente no fluxo assíncrono) |
| `APPROVED` | Gateway aprovou — pedido vai para `PAID` |
| `REJECTED` | Gateway rejeitou — pedido volta a `CONFIRMED` ou vai a `CANCELLED` |
