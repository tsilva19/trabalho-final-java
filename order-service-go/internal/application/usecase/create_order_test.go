package usecase_test

import (
	"context"
	"testing"

	"github.com/google/uuid"
	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portin "github.com/marketplace/order-service-go/internal/domain/port/in"
	"github.com/marketplace/order-service-go/internal/application/usecase"
	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

// ── Stubs ────────────────────────────────────────────────────────────────────

type stubOrderRepo struct {
	saved  *model.Order
	exists bool
}

func (s *stubOrderRepo) Save(_ context.Context, o *model.Order) (*model.Order, error) {
	s.saved = o
	return o, nil
}
func (s *stubOrderRepo) FindByID(_ context.Context, _ uuid.UUID) (*model.Order, error) {
	return s.saved, nil
}
func (s *stubOrderRepo) ExistsActiveOrderForCustomer(_ context.Context, _ uuid.UUID) (bool, error) {
	return s.exists, nil
}
func (s *stubOrderRepo) FindByCustomerID(_ context.Context, _ uuid.UUID) ([]*model.Order, error) {
	return nil, nil
}

type stubCustomerSvc struct {
	err error
}

func (s *stubCustomerSvc) ValidateActive(_ context.Context, _ uuid.UUID) error {
	return s.err
}

// ── Tests ────────────────────────────────────────────────────────────────────

func TestCreateOrder_should_create_order_when_customer_is_active(t *testing.T) {
	repo := &stubOrderRepo{}
	svc := usecase.NewCreateOrderService(repo, &stubCustomerSvc{})

	customerID := uuid.New()
	order, err := svc.CreateOrder(context.Background(), portin.CreateOrderCommand{CustomerID: customerID})

	require.NoError(t, err)
	assert.Equal(t, customerID, order.CustomerID())
	assert.Equal(t, model.OrderStatusPending, order.Status())
}

func TestCreateOrder_should_fail_when_customer_is_blocked(t *testing.T) {
	blockedErr := &domainerrors.CustomerBlockedError{ID: uuid.New()}
	svc := usecase.NewCreateOrderService(&stubOrderRepo{}, &stubCustomerSvc{err: blockedErr})

	_, err := svc.CreateOrder(context.Background(), portin.CreateOrderCommand{CustomerID: uuid.New()})

	var target *domainerrors.CustomerBlockedError
	assert.ErrorAs(t, err, &target)
}

func TestCreateOrder_should_fail_when_customer_has_active_order(t *testing.T) {
	repo := &stubOrderRepo{exists: true}
	svc := usecase.NewCreateOrderService(repo, &stubCustomerSvc{})

	_, err := svc.CreateOrder(context.Background(), portin.CreateOrderCommand{CustomerID: uuid.New()})

	var target *domainerrors.DuplicateActiveOrderError
	assert.ErrorAs(t, err, &target)
}
