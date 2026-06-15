# Plataforma de Pedidos — E-commerce (order-service)

## Visão Geral
Backend de pedidos para marketplace. Apenas o `order-service` é implementado; todos os outros serviços são simulados via WireMock.

**Data de entrega:** 19/06/2026 às 23:55  
**Repositório:** GitHub público

---

## Stack Técnica

| Camada | Tecnologia |
|---|---|
| Linguagem | Java 21 |
| Framework | Spring Boot 3.x |
| Persistência | PostgreSQL + Spring Data JPA + Hibernate |
| Migrations | Flyway |
| Segurança | Spring Security + OAuth2 Resource Server (JWT) |
| HTTP Client | Spring WebClient (WebFlux) |
| Resiliência | Resilience4j (Circuit Breaker, Retry, Bulkhead) |
| Observabilidade | Micrometer + OpenTelemetry + Logback (JSON) |
| Testes | JUnit 5 + Testcontainers + WireMock |
| Mutation Testing | Pitest (MSI mínimo 75% no domínio) |
| Documentação API | SpringDoc OpenAPI 3.1 |
| Containerização | Docker + Docker Compose |
| CI/CD | GitHub Actions |

---

## Arquitetura: Clean Architecture / Hexagonal

```
order-service/src/main/java/br/com/marketplace/orderservice/
├── domain/
│   ├── model/          # Entidades, Value Objects, Enums de estado
│   ├── port/
│   │   ├── in/         # Use case interfaces (portas de entrada)
│   │   └── out/        # Repository e client interfaces (portas de saída)
│   └── exception/      # Exceções de domínio
├── application/
│   └── usecase/        # Implementações dos casos de uso
├── infrastructure/
│   ├── adapter/
│   │   ├── in/
│   │   │   └── web/    # Controllers REST, DTOs de request/response, mappers
│   │   └── out/
│   │       ├── persistence/   # JPA entities, repositories, mappers
│   │       └── http/          # WebClient adapters para WireMock
│   └── config/         # Beans de configuração Spring
└── OrderServiceApplication.java
```

**Regra absoluta:** o pacote `domain` não pode importar nada de `infrastructure` ou `application`. Dependências sempre apontam para dentro.

---

## Modelo de Estados do Pedido

```
PENDING → CONFIRMED → PAYMENT_PENDING → PAID
                   ↘               ↘
                  CANCELLED      CANCELLED (após 3 rejeições)
```

Transições válidas:
- `PENDING` → `CONFIRMED` (via `POST /orders/{id}/confirm`, requer ≥1 item)
- `PENDING` → `CANCELLED` (via `DELETE /orders/{id}`)
- `CONFIRMED` → `PAYMENT_PENDING` (via `POST /payments`)
- `CONFIRMED` → `CANCELLED` (via `DELETE /orders/{id}`)
- `PAYMENT_PENDING` → `PAID` (via callback com status APPROVED)
- `PAYMENT_PENDING` → `CONFIRMED` (via callback com status REJECTED, se tentativas < 3)
- `PAYMENT_PENDING` → `CANCELLED` (via callback com status REJECTED, se tentativas = 3)

---

## Regras de Negócio Críticas (nunca ignorar)

1. **Cliente ativo:** validar via WireMock antes de criar pedido
2. **Um pedido ativo por cliente:** rejeitar se já existir pedido em PENDING, CONFIRMED ou PAYMENT_PENDING
3. **Preço no momento da confirmação:** buscar preço do produto no WireMock ao confirmar, não ao adicionar item
4. **Produto duplicado:** incrementar quantidade, nunca criar item duplicado
5. **Idempotência:** confirmação, pagamento e callback são idempotentes (usar `Idempotency-Key` header)
6. **Concorrência:** usar Optimistic Locking (`@Version`) em `Order`
7. **Máximo 3 tentativas de pagamento:** cancelar automaticamente após 3 rejeições
8. **Pedido cancelado:** imutável — nenhuma operação permitida
9. **Pedido pago:** não pode ser cancelado

---

## Serviços Externos (WireMock)

Base URL: `http://wiremock:8080`

| Serviço | Endpoints |
|---|---|
| Customer Service | `GET /customers/{id}` |
| Catalog Service | `GET /products/{id}` |
| Payment Gateway | `POST /payments` |
| Notification Service | `POST /notifications` |

Circuit Breaker via Resilience4j em todos os clientes HTTP.

---

## Padrões de Código

### Nomenclatura
- Entidades de domínio: `Order`, `OrderItem`, `Payment`
- Value Objects: `OrderId`, `CustomerId`, `Money`
- Use Cases (porta in): `CreateOrderUseCase`, `ConfirmOrderUseCase`
- Use Cases (impl): `CreateOrderService`, `ConfirmOrderService`
- Controllers: `OrderController`, `PaymentController`
- JPA Entities: `OrderJpaEntity`, `OrderItemJpaEntity`

### Erros
- Sempre retornar RFC 7807 (Problem Details for HTTP APIs)
- Exceções de domínio: `OrderNotFoundException`, `InvalidOrderStateException`, `CustomerBlockedException`
- Handler global: `GlobalExceptionHandler` com `@RestControllerAdvice`

### Testes
- Unitários: sem Spring context, sem banco, sem HTTP real
- Integração: `@SpringBootTest` + Testcontainers (PostgreSQL) + WireMock via Testcontainers
- Nomear: `should_[resultado]_when_[condição]`

---

## Variáveis de Ambiente (.env)

```
DB_URL=jdbc:postgresql://postgres:5432/orderdb
DB_USERNAME=order_user
DB_PASSWORD=secret
WIREMOCK_BASE_URL=http://wiremock:8080
JWT_ISSUER_URI=http://keycloak:8080/realms/marketplace
```

---

## Comandos Úteis

```bash
# Subir ambiente completo
docker-compose up -d

# Rodar testes unitários
./mvnw test -pl order-service

# Rodar testes de integração
./mvnw verify -pl order-service

# Rodar Pitest (mutation testing)
./mvnw test-compile org.pitest:pitest-maven:mutationCoverage -pl order-service

# Ver Swagger UI
http://localhost:8080/swagger-ui.html
```
