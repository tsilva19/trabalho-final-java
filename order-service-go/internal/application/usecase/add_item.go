package usecase

import (
	"context"

	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portin "github.com/marketplace/order-service-go/internal/domain/port/in"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
)

type AddItemService struct {
	orderRepo portout.OrderRepository
}

func NewAddItemService(repo portout.OrderRepository) *AddItemService {
	return &AddItemService{orderRepo: repo}
}

var _ portin.AddItemUseCase = (*AddItemService)(nil)

// AddItem adds a product to a PENDING order.
// If the productID already exists the quantity is incremented.
// Unit price is NOT applied here — it is snapshotted at confirmation time.
func (s *AddItemService) AddItem(ctx context.Context, cmd portin.AddItemCommand) (*model.Order, error) {
	order, err := s.orderRepo.FindByID(ctx, cmd.OrderID)
	if err != nil {
		return nil, err
	}
	if order == nil {
		return nil, &domainerrors.OrderNotFoundError{ID: cmd.OrderID}
	}

	if err := order.AddItem(cmd.ProductID, cmd.ProductName, cmd.Quantity); err != nil {
		return nil, err
	}

	return s.orderRepo.Save(ctx, order)
}
