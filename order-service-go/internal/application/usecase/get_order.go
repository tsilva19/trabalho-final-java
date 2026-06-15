package usecase

import (
	"context"

	"github.com/google/uuid"
	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portin "github.com/marketplace/order-service-go/internal/domain/port/in"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
)

type GetOrderService struct {
	orderRepo portout.OrderRepository
}

func NewGetOrderService(repo portout.OrderRepository) *GetOrderService {
	return &GetOrderService{orderRepo: repo}
}

var _ portin.GetOrderUseCase = (*GetOrderService)(nil)

func (s *GetOrderService) GetOrder(ctx context.Context, id uuid.UUID) (*model.Order, error) {
	order, err := s.orderRepo.FindByID(ctx, id)
	if err != nil {
		return nil, err
	}
	if order == nil {
		return nil, &domainerrors.OrderNotFoundError{ID: id}
	}
	return order, nil
}

type ListOrdersByCustomerService struct {
	orderRepo portout.OrderRepository
}

func NewListOrdersByCustomerService(repo portout.OrderRepository) *ListOrdersByCustomerService {
	return &ListOrdersByCustomerService{orderRepo: repo}
}

var _ portin.ListOrdersByCustomerUseCase = (*ListOrdersByCustomerService)(nil)

func (s *ListOrdersByCustomerService) ListByCustomer(ctx context.Context, customerID uuid.UUID) ([]*model.Order, error) {
	return s.orderRepo.FindByCustomerID(ctx, customerID)
}
