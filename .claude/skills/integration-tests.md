# Skill: Integration Tests

Guia para escrever e executar testes de integração do `order-service`.

## Convenção de Nomenclatura

| Tipo | Sufixo | Fase Maven | Requer Docker |
|---|---|---|---|
| Unitário | `*Test.java` | `test` e `verify` | Não |
| Integração | `*IT.java` | apenas `verify` | Sim |

**Atenção:** nunca renomear `*IT.java` para `*Test.java` — o Maven Surefire tentaria executá-los sem Docker.

## Comandos

```bash
# Apenas unitários (sem Docker)
mvn test -pl order-service

# Unitários + integração (Docker Desktop deve estar rodando)
mvn verify -pl order-service
```

## Infraestrutura de Testes

`IntegrationTestBase` fornece para todas as subclasses `*IT`:

- **PostgreSQL** via Testcontainers — iniciado uma vez por JVM em bloco `static {}`  
  *(não usa `@Testcontainers`/`@Container` para evitar parada prematura entre classes `@Nested`)*
- **WireMock** in-process via `wiremock-spring-boot` (`@EnableWireMock`)
- **JWT mock** via `@MockBean JwtDecoder` — aceita qualquer Bearer token com todos os escopos
- **`cleanDatabase()`** no `@BeforeEach` — trunca todas as tabelas antes de cada teste
- **RestTemplate pré-configurado** com header `Authorization: Bearer test-token`

## Perfil de Teste (`application-test.yml`)

O perfil `test` desativa comportamentos que interferem nos testes:
- Resilience4j: limites altíssimos (1.000.000 req/s) para não throttlear requests locais
- Tracing OTLP: desabilitado (sem Jaeger em testes)
- SQL logging: habilitado para facilitar debug de falhas

## Estrutura de um Teste de Integração

```java
class OrderControllerIT extends IntegrationTestBase {

    @BeforeEach
    void suppressExceptionOnErrorStatus() {
        // Impede que RestTemplate lance exceção em 4xx/5xx
        restTemplate.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override public boolean hasError(ClientHttpResponse r) { return false; }
        });
    }

    @Nested
    class CreateOrder {
        @Test
        void should_return_201_with_location_header() { ... }
    }
}
```

## Padrão de Nomenclatura dos Testes

```
should_[resultado esperado]_when_[condição]
```

Exemplos:
- `should_return_201_with_location_header`
- `should_return_409_when_customer_already_has_an_active_order`
- `should_cancel_order_after_third_payment_rejection`

## Inserção Direta no Banco (casos especiais)

Para testar o endpoint de callback (que requer um pagamento em estado `PENDING`
que o fluxo normal nunca deixa persistido), use `jdbc.update()` com `CAST(? AS UUID)`:

```java
jdbc.update(
    "INSERT INTO orders (...) VALUES (CAST(? AS UUID), CAST(? AS UUID), ...)",
    orderId, customerId, Timestamp.from(now), Timestamp.from(now));
```

**Não usar** `?::uuid` — o parser JDBC não reconhece `?` como placeholder quando seguido de `::`.
