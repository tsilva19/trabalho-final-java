# Skill: Domain Modeling

Guia de referência rápida para o modelo de domínio do `order-service`.

## Agregados

| Classe | Papel |
|---|---|
| `Order` | Agregado raiz — encapsula o ciclo de vida completo do pedido |
| `OrderItem` | Entidade filho de `Order` — um produto com quantidade e preço |
| `Payment` | Entidade filho de `Order` — uma tentativa de pagamento no gateway |

## Value Objects

| Classe | Invariante |
|---|---|
| `Money` | Imutável; escala 2 casas; valida ISO 4217 (`[A-Z]{3}`); rejeita operações entre moedas diferentes |
| `OrderId` | Wrapper tipado em torno de `UUID` |
| `CustomerId` | Wrapper tipado em torno de `UUID` |
| `PaymentId` | Wrapper tipado em torno de `UUID` |

## Máquina de Estados do Pedido

```
PENDING → CONFIRMED → PAYMENT_PENDING → PAID
       ↘            ↘                ↘
      CANCELLED   CANCELLED        CANCELLED (3ª rejeição)
```

- `PENDING` → `CONFIRMED`: via `order.confirm()` — requer ≥ 1 item com preço aplicado
- `PENDING` → `CANCELLED`: via `order.cancel()`
- `CONFIRMED` → `PAYMENT_PENDING`: via `order.startPayment()`
- `CONFIRMED` → `CANCELLED`: via `order.cancel()`
- `PAYMENT_PENDING` → `PAID`: via `order.markPaid()`
- `PAYMENT_PENDING` → `CONFIRMED`: via `order.rejectPayment()` — se tentativas < 3
- `PAYMENT_PENDING` → `CANCELLED`: via `order.rejectPayment()` — se tentativas = 3

## Regras de Invariante

- Pedido `CANCELLED` é imutável — qualquer operação lança `InvalidOrderStateException`
- Pedido `PAID` não pode ser cancelado
- Pedido em `PAYMENT_PENDING` não pode ser cancelado diretamente
- Máximo 3 tentativas de pagamento (`Order.MAX_PAYMENT_ATTEMPTS = 3`)
- Produto duplicado incrementa quantidade — nunca cria `OrderItem` duplicado

## Exceções de Domínio

| Exceção | HTTP |
|---|---|
| `OrderNotFoundException` | 404 |
| `PaymentNotFoundException` | 404 |
| `CustomerNotFoundException` | 404 |
| `ProductNotFoundException` | 404 |
| `InvalidOrderStateException` | 409 |
| `DuplicateActiveOrderException` | 409 |
| `OrderConcurrentModificationException` | 409 |
| `CustomerBlockedException` | 422 |
| `ProductUnavailableException` | 422 |
| `PaymentGatewayException` | 502 |
