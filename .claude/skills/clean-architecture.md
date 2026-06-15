# Skill: Clean Architecture / Hexagonal

Regras de dependência e convenções de nomenclatura do `order-service`.

## Estrutura de Pacotes

```
br.com.marketplace.orderservice/
├── domain/
│   ├── model/          # Order, OrderItem, Payment, Money, OrderStatus, PaymentStatus
│   ├── port/
│   │   ├── in/         # Interfaces de caso de uso (portas de entrada)
│   │   └── out/        # Interfaces de repositório e serviço externo (portas de saída)
│   └── exception/      # Exceções de domínio puras
├── application/
│   └── usecase/        # Implementações dos casos de uso
└── infrastructure/
    ├── adapter/
    │   ├── in/web/     # Controllers REST, DTOs, mappers de request/response
    │   └── out/
    │       ├── persistence/  # JPA entities, Spring Data repositories, mappers
    │       └── http/         # WebClient adapters para serviços externos
    └── config/         # Beans Spring (@Configuration)
```

## Regra Absoluta de Dependência

```
infrastructure → application → domain
```

- `domain` NUNCA importa de `application` ou `infrastructure`
- `application` NUNCA importa de `infrastructure`
- Violações quebram a compilação se detectadas — verificar com ArchUnit se necessário

## Convenções de Nomenclatura

| Camada | Padrão | Exemplos |
|---|---|---|
| Porta de entrada | `*UseCase` | `CreateOrderUseCase`, `ConfirmOrderUseCase` |
| Porta de saída | `*Port` / `*Repository` | `CustomerServicePort`, `OrderRepository` |
| Impl. de use case | `*Service` | `CreateOrderService`, `CancelOrderService` |
| Controller | `*Controller` | `OrderController`, `PaymentController` |
| JPA Entity | `*JpaEntity` | `OrderJpaEntity`, `PaymentJpaEntity` |
| DTO de request | `*Request` | `CreateOrderRequest`, `AddItemRequest` |
| DTO de response | `*Response` | `OrderResponse`, `PaymentResponse` |
| Mapper web | `*WebMapper` | `OrderWebMapper` |
| Mapper JPA | `*PersistenceMapper` | `OrderPersistenceMapper` |

## Commands (portas de entrada)

Cada use case recebe um `record Command` como único parâmetro — sem tipos primitivos soltos:

```java
public interface CreateOrderUseCase {
    Order createOrder(Command command);
    record Command(CustomerId customerId) {}
}
```

## Fluxo Típico de uma Requisição

```
Controller → UseCase (interface) → Service (impl)
    → port/out (interface) → Adapter (impl JPA ou WebClient)
```
