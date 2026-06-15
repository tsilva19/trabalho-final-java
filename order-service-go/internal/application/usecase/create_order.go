package usecase

import (
	"context"

	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portin "github.com/marketplace/order-service-go/internal/domain/port/in"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
)

type CreateOrderService struct {
	orderRepo       portout.OrderRepository
	customerService portout.CustomerServicePort
}

func NewCreateOrderService(repo portout.OrderRepository, svc portout.CustomerServicePort) *CreateOrderService {
	return &CreateOrderService{orderRepo: repo, customerService: svc}
}

var _ portin.CreateOrderUseCase = (*CreateOrderService)(nil)

// CreateOrder enforces:
// 1. Customer must be ACTIVE (via CustomerServicePort).
// 2. Customer must have no active order (PENDING, CONFIRMED, PAYMENT_PENDING).
// 3. Creates and persists a new PENDING order.
func (s *CreateOrderService) CreateOrder(ctx context.Context, cmd portin.CreateOrderCommand) (*model.Order, error) {
	if err := s.customerService.ValidateActive(ctx, cmd.CustomerID); err != nil {
		return nil, err
	}

	active, err := s.orderRepo.ExistsActiveOrderForCustomer(ctx, cmd.CustomerID)
	if err != nil {
		return nil, err
	}
	if active {
		return nil, &domainerrors.DuplicateActiveOrderError{CustomerID: cmd.CustomerID}
	}

	return s.orderRepo.Save(ctx, model.CreateOrder(cmd.CustomerID))
}
