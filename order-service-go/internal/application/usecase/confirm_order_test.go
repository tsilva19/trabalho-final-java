package usecase_test

import (
	"context"
	"testing"

	"github.com/google/uuid"
	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portin "github.com/marketplace/order-service-go/internal/domain/port/in"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
	"github.com/marketplace/order-service-go/internal/application/usecase"
	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

// ── Stubs ────────────────────────────────────────────────────────────────────

type stubOrderRepoWithOrder struct {
	order *model.Order
}

func (s *stubOrderRepoWithOrder) Save(_ context.Context, o *model.Order) (*model.Order, error) {
	s.order = o
	return o, nil
}
func (s *stubOrderRepoWithOrder) FindByID(_ context.Context, _ uuid.UUID) (*model.Order, error) {
	return s.order, nil
}
func (s *stubOrderRepoWithOrder) ExistsActiveOrderForCustomer(_ context.Context, _ uuid.UUID) (bool, error) {
	return false, nil
}
func (s *stubOrderRepoWithOrder) FindByCustomerID(_ context.Context, _ uuid.UUID) ([]*model.Order, error) {
	return nil, nil
}

type stubCatalogSvc struct {
	price model.Money
	err   error
}

func (s *stubCatalogSvc) GetProduct(_ context.Context, productID string) (*portout.ProductDetails, error) {
	if s.err != nil {
		return nil, s.err
	}
	return &portout.ProductDetails{ID: productID, Name: "Test Product", Price: s.price}, nil
}

type stubIdempotencyRepo struct {
	stored map[string]string
}

func newStubIdempotency() *stubIdempotencyRepo {
	return &stubIdempotencyRepo{stored: make(map[string]string)}
}

func (s *stubIdempotencyRepo) FindResult(_ context.Context, key string) (string, bool, error) {
	v, ok := s.stored[key]
	return v, ok, nil
}
func (s *stubIdempotencyRepo) SaveResult(_ context.Context, key, result string) error {
	s.stored[key] = result
	return nil
}
func (s *stubIdempotencyRepo) IsAlreadyProcessed(_ context.Context, key string) (bool, error) {
	_, ok := s.stored[key]
	return ok, nil
}

// ── Tests ────────────────────────────────────────────────────────────────────

func pendingOrderWithItem() *model.Order {
	o := model.CreateOrder(uuid.New())
	_ = o.AddItem("P1", "Product One", 2)
	return o
}

func TestConfirmOrder_should_confirm_when_order_is_pending(t *testing.T) {
	order := pendingOrderWithItem()
	repo := &stubOrderRepoWithOrder{order: order}
	price, _ := model.NewMoneyFromString("10.00", "BRL")
	catalog := &stubCatalogSvc{price: price}
	idempotency := newStubIdempotency()

	svc := usecase.NewConfirmOrderService(repo, catalog, idempotency)
	result, err := svc.ConfirmOrder(context.Background(), portin.ConfirmOrderCommand{
		OrderID:        order.ID(),
		IdempotencyKey: uuid.New().String(),
	})

	require.NoError(t, err)
	assert.Equal(t, model.OrderStatusConfirmed, result.Status())
	assert.Equal(t, "10.00", result.Items()[0].UnitPrice().AmountString())
}

func TestConfirmOrder_should_return_cached_on_duplicate_key(t *testing.T) {
	order := pendingOrderWithItem()
	price, _ := model.NewMoneyFromString("10.00", "BRL")
	_ = order.ApplyItemPrice("P1", price)
	_ = order.Confirm()

	repo := &stubOrderRepoWithOrder{order: order}
	idempotency := newStubIdempotency()
	_ = idempotency.SaveResult(context.Background(), "my-key", order.ID().String())

	svc := usecase.NewConfirmOrderService(repo, &stubCatalogSvc{price: price}, idempotency)
	result, err := svc.ConfirmOrder(context.Background(), portin.ConfirmOrderCommand{
		OrderID:        order.ID(),
		IdempotencyKey: "my-key",
	})

	require.NoError(t, err)
	assert.Equal(t, model.OrderStatusConfirmed, result.Status())
}

func TestConfirmOrder_should_fail_when_product_unavailable(t *testing.T) {
	order := pendingOrderWithItem()
	repo := &stubOrderRepoWithOrder{order: order}
	catalog := &stubCatalogSvc{err: &domainerrors.ProductUnavailableError{ID: "P1"}}

	svc := usecase.NewConfirmOrderService(repo, catalog, newStubIdempotency())
	_, err := svc.ConfirmOrder(context.Background(), portin.ConfirmOrderCommand{
		OrderID:        order.ID(),
		IdempotencyKey: uuid.New().String(),
	})

	var target *domainerrors.ProductUnavailableError
	assert.ErrorAs(t, err, &target)
}
