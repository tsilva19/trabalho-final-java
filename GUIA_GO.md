# Guia de Go — Lendo e Entendendo este Projeto

Este documento foi escrito para quem está começando em Go e quer entender o código do `order-service-go` de dentro para fora. Cada conceito da linguagem é explicado no momento em que aparece no projeto — sem teoria solta, sempre com o código real como referência.

---

## Sumário

1. [O que é Go e por que ele é diferente](#1-o-que-é-go-e-por-que-ele-é-diferente)
2. [Structs — o equivalente às classes](#2-structs--o-equivalente-às-classes)
3. [Métodos — comportamento nas structs](#3-métodos--comportamento-nas-structs)
4. [Interfaces — o mecanismo mais importante do projeto](#4-interfaces--o-mecanismo-mais-importante-do-projeto)
5. [Tratamento de erros — sem exceções](#5-tratamento-de-erros--sem-exceções)
6. [Goroutines e canais — concorrência simples](#6-goroutines-e-canais--concorrência-simples)
7. [context.Context — passando informações entre camadas](#7-contextcontext--passando-informações-entre-camadas)
8. [Pacotes e visibilidade — maiúscula vs minúscula](#8-pacotes-e-visibilidade--maiúscula-vs-minúscula)
9. [A Arquitetura Hexagonal em Go](#9-a-arquitetura-hexagonal-em-go)
10. [Camada de Domínio — o coração](#10-camada-de-domínio--o-coração)
11. [Camada de Aplicação — casos de uso](#11-camada-de-aplicação--casos-de-uso)
12. [Camada de Infraestrutura — o mundo externo](#12-camada-de-infraestrutura--o-mundo-externo)
13. [O main.go — injeção de dependências manual](#13-o-maingo--injeção-de-dependências-manual)
14. [Testes em Go](#14-testes-em-go)
15. [Mapa mental do fluxo completo](#15-mapa-mental-do-fluxo-completo)

---

## 1. O que é Go e por que ele é diferente

Go (ou Golang) é uma linguagem compilada criada pelo Google em 2009. Algumas coisas que surpreendem quem vem do Java:

| Java | Go |
|---|---|
| Classes com herança | Structs com composição |
| Exceções (try/catch) | Retorno de erro como valor |
| Interfaces declaradas explicitamente (`implements`) | Interfaces implícitas (duck typing) |
| JVM (bytecode) | Compilado para binário nativo |
| Spring cuida da DI, ciclo de vida, etc. | Você faz tudo no `main.go` |
| `null` | `nil` |
| Threads gerenciadas pela JVM | Goroutines (centenas de milhares simultâneas) |

A filosofia de Go é: **menos magia, mais clareza**. O que o Spring faz "por baixo dos panos" de forma automática, Go faz explicitamente — e isso é proposital.

---

## 2. Structs — o equivalente às classes

Em Java você escreve uma classe. Em Go você escreve uma `struct`.

**Java:**
```java
public class Order {
    private UUID id;
    private UUID customerId;
    private OrderStatus status;
}
```

**Go — arquivo `internal/domain/model/order.go`:**
```go
type Order struct {
    id              uuid.UUID
    customerID      uuid.UUID
    items           []*OrderItem
    status          OrderStatus
    paymentAttempts int
    createdAt       time.Time
    updatedAt       time.Time
    version         int
}
```

Os campos estão em **minúscula** — isso significa que são privados ao pacote (explicado na seção 8). Não existe `private`, `public`, `protected` como palavras-chave — a capitalização faz esse trabalho.

### Como criar uma instância

Em Java você usa `new Order(...)`. Em Go existe uma convenção: uma **função construtora** que retorna um ponteiro para a struct:

```go
// CreateOrder é a função fábrica — análoga ao construtor em Java
func CreateOrder(customerID uuid.UUID) *Order {
    now := time.Now().UTC()
    return &Order{           // & significa "endereço de" = retorna ponteiro
        id:         uuid.New(),
        customerID: customerID,
        items:      make([]*OrderItem, 0),  // slice vazio, não nil
        status:     OrderStatusPending,
        createdAt:  now,
        updatedAt:  now,
    }
}
```

O `&Order{...}` cria a struct na memória e devolve um **ponteiro** (`*Order`). Trabalhar com ponteiros em Go não é perigoso como em C — o garbage collector cuida da memória.

### Ponteiro vs valor

```go
var o Order   // valor — cópia independente
var p *Order  // ponteiro — referência ao mesmo objeto

p = &o        // & pega o endereço de o
*p            // * desreferencia o ponteiro (acessa o valor)
```

No projeto, quase sempre usamos `*Order` (ponteiro) porque:
1. Queremos que as mudanças de estado (como `o.status = OrderStatusConfirmed`) sejam visíveis em todo lugar
2. É mais eficiente que copiar a struct inteira

---

## 3. Métodos — comportamento nas structs

Em Java, métodos ficam dentro da classe. Em Go, métodos são definidos **fora** da struct mas associados a ela via **receiver**:

```go
// (o *Order) é o receiver — equivale ao "this" do Java
func (o *Order) Confirm() error {
    if err := o.requireCanTransitionTo(OrderStatusConfirmed); err != nil {
        return err
    }
    if len(o.items) == 0 {
        return &domainerrors.InvalidOrderStateError{
            OrderID: o.id,
            Reason:  "cannot confirm an order with no items",
        }
    }
    o.status = OrderStatusConfirmed
    o.touch()
    return nil
}
```

O `*Order` no receiver significa que o método pode **modificar** a struct (acessa o ponteiro original). Se fosse `(o Order)` sem asterisco, o método receberia uma cópia — alterações não persistiriam.

### Getters

Em Java, getters são `getStatus()`. Em Go, a convenção é simplesmente `Status()`:

```go
func (o *Order) ID() uuid.UUID        { return o.id }
func (o *Order) Status() OrderStatus  { return o.status }
func (o *Order) Version() int         { return o.version }
```

---

## 4. Interfaces — o mecanismo mais importante do projeto

Esta é a parte mais importante para entender a arquitetura. Em Java, uma interface é declarada explicitamente:

```java
// Java
public class CreateOrderService implements CreateOrderUseCase { ... }
```

Em Go, **não existe `implements`**. Uma struct implementa uma interface automaticamente se tiver todos os métodos que ela exige. Isso se chama **duck typing implícito**.

### Interface de caso de uso (porta de entrada)

Arquivo `internal/domain/port/in/usecases.go`:
```go
type CreateOrderUseCase interface {
    CreateOrder(ctx context.Context, cmd CreateOrderCommand) (*model.Order, error)
}
```

### Implementação (serviço de aplicação)

Arquivo `internal/application/usecase/create_order.go`:
```go
type CreateOrderService struct {
    orderRepo       portout.OrderRepository
    customerService portout.CustomerServicePort
}

func (s *CreateOrderService) CreateOrder(ctx context.Context, cmd portin.CreateOrderCommand) (*model.Order, error) {
    // implementação...
}
```

`CreateOrderService` implementa `CreateOrderUseCase` **sem declarar isso em nenhum lugar**. O compilador Go verifica isso sozinho. Se o método sumir ou a assinatura mudar, o código não compila.

### Verificação em tempo de compilação

O projeto usa um truque elegante para verificar a implementação:

```go
// Esta linha diz: "verifique que *CreateOrderService implementa CreateOrderUseCase"
// Se não implementar, o compilador dará erro AQUI, não em algum lugar obscuro
var _ portin.CreateOrderUseCase = (*CreateOrderService)(nil)
```

O `_` (underscore) descarta o valor — só queremos o efeito de verificação.

### Por que isso é poderoso?

O handler HTTP não conhece `CreateOrderService`. Ele só conhece a interface:

```go
// OrderHandler depende da INTERFACE, não da implementação
type OrderHandler struct {
    createOrder  portin.CreateOrderUseCase  // interface!
    // ...
}
```

Isso significa que nos testes você pode passar uma implementação falsa (stub) em vez da real — sem frameworks como Mockito. Só implemente a interface:

```go
// Stub para teste
type stubCreateOrder struct{}

func (s *stubCreateOrder) CreateOrder(ctx context.Context, cmd portin.CreateOrderCommand) (*model.Order, error) {
    return model.CreateOrder(cmd.CustomerID), nil
}
```

---

## 5. Tratamento de erros — sem exceções

Em Java, você lança e captura exceções. Em Go, funções retornam o erro como **segundo valor de retorno**:

```go
// Em Go, a convenção é: (valor_útil, error)
func (s *CreateOrderService) CreateOrder(ctx context.Context, cmd portin.CreateOrderCommand) (*model.Order, error) {
    
    // Validar cliente — pode retornar erro
    if err := s.customerService.ValidateActive(ctx, cmd.CustomerID); err != nil {
        return nil, err  // propaga o erro, retorna nil para o Order
    }

    // Verificar pedido duplicado
    active, err := s.orderRepo.ExistsActiveOrderForCustomer(ctx, cmd.CustomerID)
    if err != nil {
        return nil, err
    }
    if active {
        return nil, &domainerrors.DuplicateActiveOrderError{CustomerID: cmd.CustomerID}
    }

    // Tudo ok — salva e retorna o pedido
    return s.orderRepo.Save(ctx, model.CreateOrder(cmd.CustomerID))
}
```

O padrão `if err != nil { return nil, err }` parece verboso no início, mas é intencional: **cada ponto de falha é explícito e visível no código**.

### Erros tipados (como exceções específicas)

O projeto define erros como structs que implementam a interface `error`:

```go
// internal/domain/errors/errors.go
type InvalidOrderStateError struct {
    OrderID uuid.UUID
    Reason  string
}

// Implementar a interface error: basta ter o método Error() string
func (e *InvalidOrderStateError) Error() string {
    return fmt.Sprintf("invalid order state for order %s: %s", e.OrderID, e.Reason)
}
```

Para verificar o **tipo** do erro (como `catch (InvalidOrderStateException e)` no Java):

```go
// Em vez de try/catch, usamos errors.As
var target *domainerrors.InvalidOrderStateError
if errors.As(err, &target) {
    // target agora tem acesso a target.OrderID e target.Reason
    fmt.Println("Pedido com problema:", target.OrderID)
}
```

### Como os erros viram respostas HTTP

Arquivo `internal/infrastructure/adapter/in/web/problem.go` mapeia erros de domínio para HTTP:

```go
func WriteError(w http.ResponseWriter, err error) {
    var notFound *domainerrors.OrderNotFoundError
    var conflict *domainerrors.InvalidOrderStateError
    var blocked *domainerrors.CustomerBlockedError

    switch {
    case errors.As(err, &notFound):
        writeProblem(w, http.StatusNotFound, "order-not-found", err.Error(), nil)
    case errors.As(err, &conflict):
        writeProblem(w, http.StatusConflict, "invalid-order-state", err.Error(), nil)
    case errors.As(err, &blocked):
        writeProblem(w, http.StatusUnprocessableEntity, "customer-blocked", err.Error(), nil)
    default:
        writeProblem(w, http.StatusInternalServerError, "internal-error", "unexpected error", nil)
    }
}
```

---

## 6. Goroutines e canais — concorrência simples

### Goroutines

Uma goroutine é uma função que executa de forma **concorrente**, sem bloquear quem a chamou. É como uma thread leve — você pode ter milhões delas.

No projeto, as notificações são enviadas de forma assíncrona (fire-and-forget):

```go
// InitiatePayment — após salvar tudo, notifica sem bloquear o response HTTP
go s.notifyIfTerminal(savedOrder)

// Esta função roda em paralelo com o retorno do pagamento ao cliente
func (s *InitiatePaymentService) notifyIfTerminal(order *model.Order) {
    ctx := context.Background()
    switch order.Status() {
    case model.OrderStatusPaid:
        s.notification.NotifyOrderPaid(ctx, order.CustomerID(), order.ID())
    case model.OrderStatusCancelled:
        s.notification.NotifyOrderCancelled(ctx, order.CustomerID(), order.ID())
    }
}
```

A palavra-chave `go` antes de uma chamada de função inicia uma goroutine. O código continua na linha seguinte imediatamente, sem esperar a função terminar.

### Canal (channel) para graceful shutdown

O `main.go` usa um canal para aguardar o sinal de encerramento (Ctrl+C):

```go
// Cria um canal que recebe sinais do sistema operacional
done := make(chan os.Signal, 1)
signal.Notify(done, os.Interrupt, syscall.SIGINT, syscall.SIGTERM)

// Inicia o servidor HTTP em uma goroutine separada
go func() {
    slog.Info("server started", "port", cfg.ServerPort)
    if err := srv.ListenAndServe(); err != nil && err != http.ErrServerClosed {
        slog.Error("server error", "error", err)
        os.Exit(1)
    }
}()

// O main bloqueia aqui, esperando um sinal de encerramento
<-done
// Ctrl+C foi pressionado — o código abaixo executa
slog.Info("server shutting down")
```

`<-done` bloqueia a execução até que algo seja enviado para o canal `done`. Quando o SO envia SIGINT, o `signal.Notify` coloca o sinal no canal e o programa continua.

---

## 7. context.Context — passando informações entre camadas

Em Java, você injeta beans via Spring. Em Go, informações transversais (timeout, cancelamento, IDs de correlação) são passadas via `context.Context` — um parâmetro explícito que aparece em quase todas as funções:

```go
// Toda função que faz I/O recebe context como PRIMEIRO parâmetro
func (s *CreateOrderService) CreateOrder(ctx context.Context, cmd CreateOrderCommand) (*model.Order, error)
func (r *OrderRepositoryAdapter) FindByID(ctx context.Context, id uuid.UUID) (*model.Order, error)
func (a *CustomerServiceAdapter) ValidateActive(ctx context.Context, customerID uuid.UUID) error
```

### O que o context carrega?

**1. Deadline/Timeout:** se a requisição HTTP tiver um timeout, o context é cancelado e todas as operações de I/O dependentes (banco, HTTP externo) são interrompidas automaticamente.

**2. Cancelamento:** se o cliente fechar a conexão, o context é cancelado — evita trabalho desnecessário.

**3. Valores arbitrários:** o middleware de correlação ID injeta um valor no context:

```go
// middleware.go — injeta o ID no context
ctx := context.WithValue(r.Context(), CorrelationIDKey, correlationID)

// Qualquer função downstream pode recuperar:
id := ctx.Value(CorrelationIDKey).(string)
```

### Convenção: context é sempre o primeiro parâmetro

Esta é uma regra forte em Go — não é opcional. O context é sempre `ctx context.Context` e sempre vem primeiro.

---

## 8. Pacotes e visibilidade — maiúscula vs minúscula

Em Go, não existem modificadores de acesso (`public`, `private`, `protected`). A capitalização do nome define a visibilidade:

| Nome começa com | Visibilidade |
|---|---|
| Maiúscula (`Order`, `CreateOrder`) | Exportado — visível fora do pacote |
| Minúscula (`touch`, `newOrderItem`) | Não exportado — privado ao pacote |

### Exemplo no projeto

```go
// order.go
type Order struct {
    id         uuid.UUID    // privado — só o pacote model acessa
    customerID uuid.UUID    // privado
    status     OrderStatus  // privado
}

// Getter público — exportado para outros pacotes
func (o *Order) Status() OrderStatus { return o.status }

// Método privado — só usado dentro do pacote model
func (o *Order) touch() {
    o.updatedAt = time.Now().UTC()
}
```

```go
// order_item.go
// newOrderItem com 'n' minúsculo — não exportado
// Só o pacote model pode chamar, evitando criação indevida
func newOrderItem(orderID uuid.UUID, productID, productName string, quantity int) (*OrderItem, error) {
    // ...
}

// ReconstituteOrderItem com 'R' maiúsculo — exportado
// O adaptador de persistência precisa recriar itens ao ler do banco
func ReconstituteOrderItem(orderID uuid.UUID, productID, productName string, quantity int, price *Money) *OrderItem {
    // ...
}
```

### Pacotes no projeto

```
internal/                    ← 'internal' é especial: só este módulo pode importar
├── domain/
│   ├── errors/              ← package errors
│   ├── model/               ← package model
│   └── port/
│       ├── in/              ← package in
│       └── out/             ← package out
├── application/
│   └── usecase/             ← package usecase
└── infrastructure/
    ├── adapter/
    │   ├── in/web/          ← package web
    │   └── out/
    │       ├── http/        ← package httpadapter (alias no import)
    │       └── persistence/ ← package persistence
    └── config/              ← package config
```

A pasta `internal/` é uma convenção do Go — código dentro dela **não pode ser importado por módulos externos**. É uma proteção automática da implementação.

---

## 9. A Arquitetura Hexagonal em Go

A arquitetura hexagonal resolve um problema central: **como isolar o domínio de negócio de detalhes técnicos (banco, HTTP, frameworks)?**

A resposta: **interfaces**. O domínio define o que precisa. A infraestrutura implementa.

```
                    ┌─────────────────────────────────────┐
   HTTP Request ──► │  INFRASTRUCTURE (web, persistence)  │
                    │  ┌───────────────────────────────┐  │
                    │  │  APPLICATION (use cases)       │  │
                    │  │  ┌─────────────────────────┐  │  │
                    │  │  │  DOMAIN (model, ports)  │  │  │
                    │  │  └─────────────────────────┘  │  │
                    │  └───────────────────────────────┘  │
                    └─────────────────────────────────────┘

  Regra: dependências apontam sempre para DENTRO
  domain não importa application nem infrastructure
  application não importa infrastructure
```

### Como Go implementa isso

No Java, o Spring gerencia isso com anotações. Em Go, o `main.go` **monta tudo explicitamente**:

```go
// main.go — a única função que conhece as implementações concretas

// 1. Repositórios (implementações de portout.OrderRepository)
orderRepo := persistence.NewOrderRepository(pool)

// 2. Serviços externos (implementações de portout.CustomerServicePort etc.)
customerSvc := httpadapter.NewCustomerServiceAdapter(cfg.WiremockURL)

// 3. Caso de uso recebe INTERFACES, não implementações concretas
createOrder := usecase.NewCreateOrderService(orderRepo, customerSvc)
//                                            ↑            ↑
//                           portout.OrderRepository   portout.CustomerServicePort

// 4. Handler recebe INTERFACE do caso de uso
orderHandler := web.NewOrderHandler(createOrder, ...)
//                                  ↑
//                     portin.CreateOrderUseCase
```

O `CreateOrderService` nunca viu `persistence.OrderRepositoryAdapter` — só viu a interface `portout.OrderRepository`. Isso é a injeção de dependências sem framework.

---

## 10. Camada de Domínio — o coração

O domínio contém as **regras de negócio** — o que o sistema FAZ, independente de como é armazenado ou exposto.

### Value Object: Money

Um Value Object é um tipo imutável que representa um conceito. Em Java, `BigDecimal` é usado para dinheiro. Em Go, usamos `big.Rat` (fração racional, precisão perfeita):

```go
// money.go
type Money struct {
    amount   *big.Rat  // precisão exata, sem float imprecisão
    currency string    // "BRL", "USD", etc.
}

// Money é imutável — operações retornam NOVOS valores
func (m Money) Add(other Money) (Money, error) {
    if m.currency != other.currency {
        return Money{}, fmt.Errorf("currency mismatch: %s vs %s", m.currency, other.currency)
    }
    result := new(big.Rat).Add(m.amount, other.amount)
    return Money{amount: result, currency: m.currency}, nil  // novo Money
}
```

Note que `Add` retorna `(Money, error)` — dois valores. Isso é idiomático em Go.

### Máquina de estados (FSM) com map

```go
// order_status.go
type OrderStatus string

const (
    OrderStatusPending        OrderStatus = "PENDING"
    OrderStatusConfirmed      OrderStatus = "CONFIRMED"
    OrderStatusPaymentPending OrderStatus = "PAYMENT_PENDING"
    OrderStatusPaid           OrderStatus = "PAID"
    OrderStatusCancelled      OrderStatus = "CANCELLED"
)

// Transições válidas definidas em um map — fácil de ler e modificar
var orderTransitions = map[OrderStatus][]OrderStatus{
    OrderStatusPending:        {OrderStatusConfirmed, OrderStatusCancelled},
    OrderStatusConfirmed:      {OrderStatusPaymentPending, OrderStatusCancelled},
    OrderStatusPaymentPending: {OrderStatusPaid, OrderStatusConfirmed}, // CONFIRMED = rejeição
}

func (s OrderStatus) CanTransitionTo(next OrderStatus) bool {
    allowed, ok := orderTransitions[s]
    if !ok {
        return false
    }
    for _, a := range allowed {
        if a == next {
            return true
        }
    }
    return false
}
```

### Agregado: Order

O `Order` é o **agregado raiz** — ele controla tudo relacionado ao pedido. Nenhum código externo pode modificar o estado diretamente; tem que passar pelos métodos:

```go
// ERRADO — o campo é privado, Go não compila
order.status = OrderStatusConfirmed

// CERTO — passa pela validação do método
err := order.Confirm()
```

---

## 11. Camada de Aplicação — casos de uso

Os casos de uso orquestram o domínio. Cada um tem uma responsabilidade única.

### Fluxo do ConfirmOrder

```go
func (s *ConfirmOrderService) ConfirmOrder(ctx context.Context, cmd portin.ConfirmOrderCommand) (*model.Order, error) {
    
    // Passo 1: Idempotência — já processou esta chave antes?
    if cached, found, err := s.idempotency.FindResult(ctx, cmd.IdempotencyKey); err != nil {
        return nil, err
    } else if found {
        // Já processou — retorna o resultado anterior sem reprocessar
        return s.orderRepo.FindByID(ctx, mustParseUUID(cached))
    }

    // Passo 2: Carregar o pedido
    order, err := s.orderRepo.FindByID(ctx, cmd.OrderID)
    if err != nil { return nil, err }
    if order == nil {
        return nil, &domainerrors.OrderNotFoundError{ID: cmd.OrderID}
    }

    // Passo 3: Buscar preço atual de cada item no catálogo
    for _, item := range order.Items() {
        details, err := s.catalogService.GetProduct(ctx, item.ProductID())
        if err != nil { return nil, err }
        _ = order.ApplyItemPrice(item.ProductID(), details.Price)
    }

    // Passo 4: Transição de estado (domínio valida: ≥1 item, status PENDING)
    if err := order.Confirm(); err != nil { return nil, err }

    // Passo 5: Persistir e registrar idempotência
    saved, err := s.orderRepo.Save(ctx, order)
    if err != nil { return nil, err }
    _ = s.idempotency.SaveResult(ctx, cmd.IdempotencyKey, saved.ID().String())

    return saved, nil
}
```

O serviço não sabe se `orderRepo` usa PostgreSQL, MySQL, ou um mapa em memória. Ele fala a língua das interfaces.

---

## 12. Camada de Infraestrutura — o mundo externo

### Adaptador de Persistência (sem ORM)

Em Java, o Hibernate gera SQL por você. Em Go, escrevemos SQL direto com `pgx`:

```go
// order_repository.go
func (r *OrderRepositoryAdapter) FindByID(ctx context.Context, id uuid.UUID) (*model.Order, error) {
    
    // QueryRow executa e retorna exatamente uma linha
    row := r.pool.QueryRow(ctx, `
        SELECT id, customer_id, status, payment_attempts, created_at, updated_at, version
        FROM orders WHERE id=$1`, id)

    var (
        orderID, customerID  uuid.UUID
        statusStr            string
        paymentAttempts      int
        createdAt, updatedAt time.Time
        version              int
    )
    
    // Scan mapeia as colunas para as variáveis locais
    if err := row.Scan(&orderID, &customerID, &statusStr,
        &paymentAttempts, &createdAt, &updatedAt, &version); err != nil {
        
        if errors.Is(err, pgx.ErrNoRows) {
            return nil, nil  // não encontrado — nil, nil (sem erro)
        }
        return nil, err
    }

    // Reconstitui o agregado a partir dos dados brutos do banco
    return model.ReconstituteOrder(orderID, customerID, items,
        model.OrderStatus(statusStr), paymentAttempts, createdAt, updatedAt, version), nil
}
```

### Transação explícita

```go
func (r *OrderRepositoryAdapter) Save(ctx context.Context, order *model.Order) (*model.Order, error) {
    
    // Inicia a transação
    tx, err := r.pool.Begin(ctx)
    if err != nil { return nil, err }
    
    // defer garante rollback se algo der errado (equivale ao finally do Java)
    defer func() { _ = tx.Rollback(ctx) }()

    // ... operações dentro da transação ...

    // Só commita se tudo correu bem
    if err := tx.Commit(ctx); err != nil {
        return nil, &domainerrors.ConcurrentModificationError{OrderID: order.ID(), Cause: err}
    }
    // Após Commit, o Rollback no defer é inofensivo (já commitou)

    return r.FindByID(ctx, order.ID())
}
```

O `defer` é um mecanismo do Go que garante a execução do bloco quando a função encerra — seja por retorno normal ou por pânico.

### Middleware HTTP

```go
// middleware.go — cada middleware é uma função que recebe e retorna http.Handler
func Logger(next http.Handler) http.Handler {
    return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
        start := time.Now()
        ww := middleware.NewWrapResponseWriter(w, r.ProtoMajor)
        
        next.ServeHTTP(ww, r)  // chama o próximo middleware/handler
        
        slog.Info("http request",
            "method", r.Method,
            "path", r.URL.Path,
            "status", ww.Status(),
            "duration_ms", time.Since(start).Milliseconds(),
        )
    })
}
```

O padrão `func(next http.Handler) http.Handler` é o padrão de **middleware em cadeia** — cada middleware embrulha o próximo, como cebolas.

### JWT opcional com closure

```go
// JWTAuth retorna uma função de middleware (closure)
func JWTAuth(jwksURL string) func(http.Handler) http.Handler {
    
    // Se não há URL de JWT configurada, retorna middleware que não faz nada
    if jwksURL == "" {
        return func(next http.Handler) http.Handler { return next }
    }

    // Caso contrário, configura o cache de chaves e retorna o middleware real
    cache := jwk.NewCache(context.Background())
    // ...
    
    return func(next http.Handler) http.Handler {
        return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
            // valida o token...
        })
    }
}
```

`jwksURL` é capturado pelo closure — a função interna "lembra" da variável mesmo após `JWTAuth` retornar.

---

## 13. O main.go — injeção de dependências manual

O `main.go` é o ponto central onde tudo se conecta. Em Java com Spring, isso acontece automaticamente via `@Autowired`. Em Go, você faz explicitamente:

```go
func main() {
    // 1. Configuração
    cfg, err := config.Load()
    if err != nil { os.Exit(1) }

    // 2. Banco de dados
    pool, err := connectDB(cfg.DatabaseURL)
    defer pool.Close()

    // 3. Migrations automáticas na inicialização
    runMigrations(cfg.DatabaseURL)

    // 4. Repositórios (camada de saída — persistência)
    orderRepo    := persistence.NewOrderRepository(pool)
    paymentRepo  := persistence.NewPaymentRepository(pool)
    idempotencyRepo := persistence.NewIdempotencyRepository(pool)

    // 5. Adaptadores HTTP (camada de saída — serviços externos)
    customerSvc    := httpadapter.NewCustomerServiceAdapter(cfg.WiremockURL)
    catalogSvc     := httpadapter.NewCatalogServiceAdapter(cfg.WiremockURL)
    paymentGateway := httpadapter.NewPaymentGatewayAdapter(cfg.WiremockURL)
    notificationSvc := httpadapter.NewNotificationServiceAdapter(cfg.WiremockURL)

    // 6. Casos de uso (recebem interfaces, não implementações)
    createOrder     := usecase.NewCreateOrderService(orderRepo, customerSvc)
    confirmOrder    := usecase.NewConfirmOrderService(orderRepo, catalogSvc, idempotencyRepo)
    initiatePayment := usecase.NewInitiatePaymentService(
        orderRepo, paymentRepo, paymentGateway, notificationSvc, idempotencyRepo)

    // 7. Handlers HTTP (recebem interfaces dos casos de uso)
    orderHandler   := web.NewOrderHandler(createOrder, addItem, confirmOrder, cancelOrder, getOrder, listOrders)
    paymentHandler := web.NewPaymentHandler(initiatePayment, getPayment, processCallback)

    // 8. Roteador
    r := chi.NewRouter()
    r.Use(web.CorrelationID)
    r.Use(web.Logger)
    r.Use(web.JWTAuth(cfg.JWKSEndpoint))

    r.Route("/api/v1/orders", func(r chi.Router) {
        r.Post("/", orderHandler.CreateOrder)
        // ...
    })
}
```

Este é o **único arquivo** que importa as implementações concretas. Todo o resto do código só fala com interfaces.

---

## 14. Testes em Go

### Testes unitários — sem framework

```go
// order_test.go
// O arquivo termina em _test.go — Go sabe que é teste
// O pacote é model_test (externo) — só acessa exportados

func TestOrder_Confirm_failsWithNoItems(t *testing.T) {
    o := model.CreateOrder(uuid.New())
    
    // Tenta confirmar sem itens
    err := o.Confirm()
    
    // Verifica que o erro é do tipo certo
    var target *domainerrors.InvalidOrderStateError
    assert.ErrorAs(t, err, &target)
}
```

Rodar: `go test ./internal/domain/model/...`

### Stubs manuais (sem Mockito)

```go
// create_order_test.go
type stubOrderRepo struct {
    hasActive bool
}

// Implementa portout.OrderRepository com comportamento controlado
func (s *stubOrderRepo) ExistsActiveOrderForCustomer(_ context.Context, _ uuid.UUID) (bool, error) {
    return s.hasActive, nil
}

func (s *stubOrderRepo) Save(_ context.Context, order *model.Order) (*model.Order, error) {
    return order, nil
}

// No teste:
func TestCreateOrder_failsWhenDuplicateActive(t *testing.T) {
    svc := usecase.NewCreateOrderService(
        &stubOrderRepo{hasActive: true},  // stub com pedido ativo
        &stubCustomerSvc{active: true},
    )
    
    _, err := svc.CreateOrder(context.Background(), portin.CreateOrderCommand{
        CustomerID: uuid.New(),
    })
    
    var target *domainerrors.DuplicateActiveOrderError
    assert.ErrorAs(t, err, &target)
}
```

### Testes de integração com Testcontainers

```go
// order_integration_test.go
func TestFullOrderFlow(t *testing.T) {
    // Sobe um PostgreSQL REAL em Docker
    ctx := context.Background()
    pgContainer, _ := postgres.Run(ctx, "postgres:16-alpine",
        postgres.WithDatabase("testdb"),
        postgres.WithUsername("test"),
        postgres.WithPassword("test"),
        testcontainers.WithWaitStrategy(wait.ForLog("database system is ready")),
    )
    defer pgContainer.Terminate(ctx)

    connStr, _ := pgContainer.ConnectionString(ctx)
    
    // Roda migrations no banco de teste
    runMigrations(connStr)
    
    // Cria os componentes reais (não stubs) mas com banco de teste
    pool, _ := pgxpool.New(ctx, connStr)
    orderRepo := persistence.NewOrderRepository(pool)
    
    // ... testa o fluxo completo ...
}
```

---

## 15. Mapa mental do fluxo completo

Veja o que acontece quando chega um `POST /api/v1/orders`:

```
Cliente HTTP
    │
    │  POST /api/v1/orders
    │  Body: {"customerId": "uuid-do-cliente"}
    │  Authorization: Bearer <token>
    ▼
[chi Router]
    │ Aplica middlewares em ordem:
    │   1. RequestID    — gera ID único para a requisição
    │   2. Recoverer   — captura panics, retorna 500
    │   3. CorrelationID — injeta X-Correlation-ID no context
    │   4. Logger      — loga método, path, status, duração
    │   5. JWTAuth     — valida token JWT contra Keycloak
    ▼
[OrderHandler.CreateOrder]  ← infrastructure/adapter/in/web/order_handler.go
    │ 1. Decodifica JSON body → CreateOrderRequest
    │ 2. Valida campos
    │ 3. Chama o caso de uso via INTERFACE
    ▼
[CreateOrderService.CreateOrder]  ← application/usecase/create_order.go
    │ Recebe CreateOrderCommand{CustomerID: uuid}
    │ 1. Chama customerService.ValidateActive(ctx, customerID)
    │       ↓
    │    [CustomerServiceAdapter]  ← infrastructure/adapter/out/http/
    │       GET http://wiremock:8080/customers/{id}
    │       Circuit Breaker protege a chamada
    │       Se 404 → CustomerNotFoundError
    │       Se BLOCKED → CustomerBlockedError
    │
    │ 2. Chama orderRepo.ExistsActiveOrderForCustomer(ctx, customerID)
    │       ↓
    │    [OrderRepositoryAdapter]  ← infrastructure/adapter/out/persistence/
    │       SELECT EXISTS(...) FROM orders WHERE customer_id=$1 AND status IN (...)
    │       Retorna true/false
    │
    │ 3. Se ativo → DuplicateActiveOrderError
    │ 4. model.CreateOrder(customerID) — cria agregado PENDING
    │ 5. orderRepo.Save(ctx, order)
    │       ↓
    │    [OrderRepositoryAdapter]
    │       BEGIN TRANSACTION
    │       INSERT INTO orders (...)
    │       COMMIT
    │
    │ 6. Retorna *model.Order
    ▼
[OrderHandler.CreateOrder — continuação]
    │ dto.ToOrderResponse(order) — converte Order para DTO de resposta
    │ w.WriteHeader(201)
    │ json.Encode(response)
    ▼
Cliente recebe: 201 Created
{
  "id": "...",
  "customerId": "...",
  "status": "PENDING",
  "items": [],
  "totalAmount": {"amount": "0.00", "currency": "BRL"},
  "createdAt": "..."
}
```

---

## Conceitos-chave para fixar

| Conceito | Onde aparece no projeto | Analogia Java |
|---|---|---|
| `struct` | `Order`, `Money`, `CreateOrderService` | `class` |
| Receiver `(o *Order)` | Todos os métodos | `this` |
| Interface implícita | `CreateOrderUseCase`, `OrderRepository` | `interface` + `implements` |
| `error` como retorno | Toda função que pode falhar | `throws Exception` |
| `errors.As` | `problem.go`, testes | `catch (SpecificException e)` |
| `defer` | `tx.Rollback`, `rows.Close` | `finally` |
| Goroutine `go func()` | Notificações, servidor HTTP | `new Thread(...).start()` |
| Channel `<-done` | Graceful shutdown | `CountDownLatch` |
| `context.Context` | Primeiro parâmetro em todo I/O | `ThreadLocal` + timeout |
| Maiúscula/minúscula | Todos os arquivos | `public`/`private` |
| `internal/` | Toda a aplicação | módulo privado |
| `make(chan T, 1)` | Canal com buffer de 1 | `BlockingQueue(1)` |
| `nil` | Retorno "não encontrado" | `null` |

---

## Por onde começar a ler o código

Se você quer entender o projeto lendo o código, esta é a ordem recomendada:

1. **`internal/domain/model/order_status.go`** — entenda a FSM (10 linhas de mapa)
2. **`internal/domain/model/order.go`** — o agregado principal, as regras de estado
3. **`internal/domain/port/in/usecases.go`** — o que o sistema oferece (contratos de entrada)
4. **`internal/domain/port/out/ports.go`** — do que o sistema depende (contratos de saída)
5. **`internal/application/usecase/create_order.go`** — o caso de uso mais simples
6. **`internal/application/usecase/confirm_order.go`** — idempotência e preço no momento da confirmação
7. **`internal/infrastructure/adapter/out/persistence/order_repository.go`** — SQL direto, transação, reconstituição
8. **`internal/infrastructure/adapter/in/web/order_handler.go`** — HTTP → caso de uso → resposta
9. **`cmd/server/main.go`** — como tudo se conecta

Depois de ler nessa ordem, o resto do código vai se encaixar naturalmente.
