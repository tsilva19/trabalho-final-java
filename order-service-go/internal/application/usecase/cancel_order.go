package usecase

import (
	"context"

	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portin "github.com/marketplace/order-service-go/internal/domain/port/in"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
)

type CancelOrderService struct {
	orderRepo    portout.OrderRepository
	notification portout.NotificationServicePort
}

func NewCancelOrderService(repo portout.OrderRepository, notification portout.NotificationServicePort) *CancelOrderService {
	return &CancelOrderService{orderRepo: repo, notification: notification}
}

var _ portin.CancelOrderUseCase = (*CancelOrderService)(nil)

func (s *CancelOrderService) CancelOrder(ctx context.Context, cmd portin.CancelOrderCommand) (*model.Order, error) {
	order, err := s.orderRepo.FindByID(ctx, cmd.OrderID)
	if err != nil {
		return nil, err
	}
	if order == nil {
		return nil, &domainerrors.OrderNotFoundError{ID: cmd.OrderID}
	}

	if err := order.Cancel(); err != nil {
		return nil, err
	}

	saved, err := s.orderRepo.Save(ctx, order)
	if err != nil {
		return nil, err
	}

	go s.notification.NotifyOrderCancelled(context.Background(), saved.CustomerID(), saved.ID())

	return saved, nil
}
