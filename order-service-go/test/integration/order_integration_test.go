package integration_test

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/go-chi/chi/v5"
	chimiddleware "github.com/go-chi/chi/v5/middleware"
	"github.com/golang-migrate/migrate/v4"
	_ "github.com/golang-migrate/migrate/v4/database/postgres"
	_ "github.com/golang-migrate/migrate/v4/source/file"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5/pgxpool"
	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
	"github.com/testcontainers/testcontainers-go"
	"github.com/testcontainers/testcontainers-go/modules/postgres"
	"github.com/testcontainers/testcontainers-go/wait"

	"github.com/marketplace/order-service-go/internal/application/usecase"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
	"github.com/marketplace/order-service-go/internal/infrastructure/adapter/in/web"
	"github.com/marketplace/order-service-go/internal/infrastructure/adapter/in/web/dto"
	"github.com/marketplace/order-service-go/internal/infrastructure/adapter/out/persistence"
)

// ── WireMock stubs via in-process HTTP server ─────────────────────────────

type fakeExternalService struct {
	customerStatus string
	productPrice   float64
	gatewayStatus  string
}

type customerServiceStub struct{ active bool }

func (s *customerServiceStub) ValidateActive(_ context.Context, _ uuid.UUID) error {
	if !s.active {
		return fmt.Errorf("customer blocked")
	}
	return nil
}

type catalogServiceStub struct{ price model.Money }

func (s *catalogServiceStub) GetProduct(_ context.Context, productID string) (*portout.ProductDetails, error) {
	return &portout.ProductDetails{ID: productID, Name: "Test Product", Price: s.price}, nil
}

type gatewayStub struct{ status model.PaymentStatus }

func (s *gatewayStub) RequestPayment(_ context.Context, _ uuid.UUID, _ model.Money) (*portout.PaymentGatewayResponse, error) {
	return &portout.PaymentGatewayResponse{
		GatewayPaymentID: "gw-" + uuid.New().String(),
		Status:           s.status,
	}, nil
}

type notificationStub struct{}

func (s *notificationStub) NotifyOrderPaid(_ context.Context, _, _ uuid.UUID)      {}
func (s *notificationStub) NotifyOrderCancelled(_ context.Context, _, _ uuid.UUID) {}

// ── Test setup ────────────────────────────────────────────────────────────

type testApp struct {
	server     *httptest.Server
	pool       *pgxpool.Pool
	gateway    *gatewayStub
	customerID uuid.UUID
}

func setupTestApp(t *testing.T) *testApp {
	t.Helper()

	ctx := context.Background()

	pgContainer, err := postgres.RunContainer(ctx,
		testcontainers.WithImage("postgres:16-alpine"),
		postgres.WithDatabase("testdb"),
		postgres.WithUsername("testuser"),
		postgres.WithPassword("testpass"),
		testcontainers.WithWaitStrategy(
			wait.ForLog("database system is ready to accept connections").
				WithOccurrence(2).
				WithStartupTimeout(30*time.Second),
		),
	)
	require.NoError(t, err)
	t.Cleanup(func() { _ = pgContainer.Terminate(ctx) })

	connStr, err := pgContainer.ConnectionString(ctx, "sslmode=disable")
	require.NoError(t, err)

	pool, err := pgxpool.New(ctx, connStr)
	require.NoError(t, err)
	t.Cleanup(pool.Close)

	m, err := migrate.New("file://../../migrations", connStr)
	require.NoError(t, err)
	err = m.Up()
	require.True(t, err == nil || err == migrate.ErrNoChange)

	// Repos
	orderRepo := persistence.NewOrderRepository(pool)
	paymentRepo := persistence.NewPaymentRepository(pool)
	idempotencyRepo := persistence.NewIdempotencyRepository(pool)

	// Stubs
	price, _ := model.NewMoneyFromString("25.00", "BRL")
	gateway := &gatewayStub{status: model.PaymentStatusApproved}

	// Use cases
	createOrder := usecase.NewCreateOrderService(orderRepo, &customerServiceStub{active: true})
	addItem := usecase.NewAddItemService(orderRepo)
	confirmOrder := usecase.NewConfirmOrderService(orderRepo, &catalogServiceStub{price: price}, idempotencyRepo)
	cancelOrder := usecase.NewCancelOrderService(orderRepo, &notificationStub{})
	getOrder := usecase.NewGetOrderService(orderRepo)
	listOrders := usecase.NewListOrdersByCustomerService(orderRepo)
	initiatePayment := usecase.NewInitiatePaymentService(orderRepo, paymentRepo, gateway, &notificationStub{}, idempotencyRepo)
	getPayment := usecase.NewGetPaymentService(paymentRepo)
	processCallback := usecase.NewProcessPaymentCallbackService(paymentRepo, orderRepo, &notificationStub{}, idempotencyRepo)

	orderHandler := web.NewOrderHandler(createOrder, addItem, confirmOrder, cancelOrder, getOrder, listOrders)
	paymentHandler := web.NewPaymentHandler(initiatePayment, getPayment, processCallback)

	r := chi.NewRouter()
	r.Use(chimiddleware.RequestID)
	r.Route("/api/v1", func(r chi.Router) {
		r.Route("/orders", func(r chi.Router) {
			r.Post("/", orderHandler.CreateOrder)
			r.Get("/", orderHandler.ListByCustomer)
			r.Get("/{id}", orderHandler.GetOrder)
			r.Post("/{id}/items", orderHandler.AddItem)
			r.Post("/{id}/confirm", orderHandler.ConfirmOrder)
			r.Delete("/{id}", orderHandler.CancelOrder)
		})
		r.Route("/payments", func(r chi.Router) {
			r.Post("/", paymentHandler.InitiatePayment)
			r.Get("/{id}", paymentHandler.GetPayment)
			r.Post("/{id}/callback", paymentHandler.ProcessCallback)
		})
	})

	server := httptest.NewServer(r)
	t.Cleanup(server.Close)

	return &testApp{
		server:     server,
		pool:       pool,
		gateway:    gateway,
		customerID: uuid.New(),
	}
}

// ── Helpers ───────────────────────────────────────────────────────────────

func (a *testApp) post(t *testing.T, path string, body any, headers map[string]string) *http.Response {
	t.Helper()
	b, _ := json.Marshal(body)
	req, _ := http.NewRequest(http.MethodPost, a.server.URL+path, bytes.NewReader(b))
	req.Header.Set("Content-Type", "application/json")
	for k, v := range headers {
		req.Header.Set(k, v)
	}
	resp, err := http.DefaultClient.Do(req)
	require.NoError(t, err)
	return resp
}

func (a *testApp) get(t *testing.T, path string) *http.Response {
	t.Helper()
	resp, err := http.Get(a.server.URL + path)
	require.NoError(t, err)
	return resp
}

func (a *testApp) delete(t *testing.T, path string) *http.Response {
	t.Helper()
	req, _ := http.NewRequest(http.MethodDelete, a.server.URL+path, nil)
	resp, err := http.DefaultClient.Do(req)
	require.NoError(t, err)
	return resp
}

func decodeJSON(t *testing.T, body io.ReadCloser, v any) {
	t.Helper()
	defer body.Close()
	require.NoError(t, json.NewDecoder(body).Decode(v))
}

// ── Tests ─────────────────────────────────────────────────────────────────

func TestIntegration_FullOrderFlow(t *testing.T) {
	app := setupTestApp(t)

	// 1. Create order
	resp := app.post(t, "/api/v1/orders", map[string]string{"customerId": app.customerID.String()}, nil)
	assert.Equal(t, http.StatusCreated, resp.StatusCode)

	var orderResp dto.OrderResponse
	decodeJSON(t, resp.Body, &orderResp)
	assert.Equal(t, "PENDING", orderResp.Status)
	orderID := orderResp.ID

	// 2. Add item
	resp = app.post(t, "/api/v1/orders/"+orderID+"/items", map[string]any{
		"productId": "prod-1", "productName": "Widget", "quantity": 2,
	}, nil)
	assert.Equal(t, http.StatusOK, resp.StatusCode)

	decodeJSON(t, resp.Body, &orderResp)
	assert.Len(t, orderResp.Items, 1)

	// 3. Confirm
	resp = app.post(t, "/api/v1/orders/"+orderID+"/confirm", nil,
		map[string]string{"Idempotency-Key": uuid.New().String()})
	assert.Equal(t, http.StatusOK, resp.StatusCode)
	decodeJSON(t, resp.Body, &orderResp)
	assert.Equal(t, "CONFIRMED", orderResp.Status)
	assert.Equal(t, "25.00", orderResp.Items[0].UnitPrice.Amount)

	// 4. Initiate payment (gateway approves)
	app.gateway.status = model.PaymentStatusApproved
	resp = app.post(t, "/api/v1/payments", map[string]string{"orderId": orderID},
		map[string]string{"Idempotency-Key": uuid.New().String()})
	assert.Equal(t, http.StatusCreated, resp.StatusCode)

	var paymentResp dto.PaymentResponse
	decodeJSON(t, resp.Body, &paymentResp)
	assert.Equal(t, "APPROVED", paymentResp.Status)

	// 5. Get order — should be PAID
	resp = app.get(t, "/api/v1/orders/"+orderID)
	assert.Equal(t, http.StatusOK, resp.StatusCode)
	decodeJSON(t, resp.Body, &orderResp)
	assert.Equal(t, "PAID", orderResp.Status)
}

func TestIntegration_CancelOrder(t *testing.T) {
	app := setupTestApp(t)

	resp := app.post(t, "/api/v1/orders", map[string]string{"customerId": app.customerID.String()}, nil)
	require.Equal(t, http.StatusCreated, resp.StatusCode)

	var orderResp dto.OrderResponse
	decodeJSON(t, resp.Body, &orderResp)

	resp = app.delete(t, "/api/v1/orders/"+orderResp.ID)
	assert.Equal(t, http.StatusOK, resp.StatusCode)
	decodeJSON(t, resp.Body, &orderResp)
	assert.Equal(t, "CANCELLED", orderResp.Status)
}

func TestIntegration_DuplicateActiveOrderReturns409(t *testing.T) {
	app := setupTestApp(t)

	resp := app.post(t, "/api/v1/orders", map[string]string{"customerId": app.customerID.String()}, nil)
	require.Equal(t, http.StatusCreated, resp.StatusCode)
	resp.Body.Close()

	resp = app.post(t, "/api/v1/orders", map[string]string{"customerId": app.customerID.String()}, nil)
	assert.Equal(t, http.StatusConflict, resp.StatusCode)
	resp.Body.Close()
}

func TestIntegration_ListOrdersByCustomer(t *testing.T) {
	app := setupTestApp(t)

	// Create and cancel one order so we can create another
	resp := app.post(t, "/api/v1/orders", map[string]string{"customerId": app.customerID.String()}, nil)
	require.Equal(t, http.StatusCreated, resp.StatusCode)
	var or1 dto.OrderResponse
	decodeJSON(t, resp.Body, &or1)
	app.delete(t, "/api/v1/orders/"+or1.ID).Body.Close()

	// Create a second order
	resp = app.post(t, "/api/v1/orders", map[string]string{"customerId": app.customerID.String()}, nil)
	require.Equal(t, http.StatusCreated, resp.StatusCode)
	resp.Body.Close()

	resp = app.get(t, "/api/v1/orders?customerId="+app.customerID.String())
	assert.Equal(t, http.StatusOK, resp.StatusCode)

	var orders []dto.OrderResponse
	decodeJSON(t, resp.Body, &orders)
	assert.Len(t, orders, 2)
}

func TestIntegration_PaymentCallback(t *testing.T) {
	app := setupTestApp(t)
	app.gateway.status = model.PaymentStatusRejected

	// Create + confirm order
	resp := app.post(t, "/api/v1/orders", map[string]string{"customerId": app.customerID.String()}, nil)
	require.Equal(t, http.StatusCreated, resp.StatusCode)
	var or dto.OrderResponse
	decodeJSON(t, resp.Body, &or)

	app.post(t, "/api/v1/orders/"+or.ID+"/items", map[string]any{
		"productId": "p1", "productName": "Item", "quantity": 1,
	}, nil).Body.Close()

	app.post(t, "/api/v1/orders/"+or.ID+"/confirm", nil,
		map[string]string{"Idempotency-Key": uuid.New().String()}).Body.Close()

	// Initiate payment — gateway rejects
	resp = app.post(t, "/api/v1/payments", map[string]string{"orderId": or.ID},
		map[string]string{"Idempotency-Key": uuid.New().String()})
	require.Equal(t, http.StatusCreated, resp.StatusCode)
	var pr dto.PaymentResponse
	decodeJSON(t, resp.Body, &pr)
	assert.Equal(t, "REJECTED", pr.Status)

	// Order should be back to CONFIRMED
	resp = app.get(t, "/api/v1/orders/"+or.ID)
	decodeJSON(t, resp.Body, &or)
	assert.Equal(t, "CONFIRMED", or.Status)
}
