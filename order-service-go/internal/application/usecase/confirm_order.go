package usecase

import (
	"context"

	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portin "github.com/marketplace/order-service-go/internal/domain/port/in"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
)

type ConfirmOrderService struct {
	orderRepo      portout.OrderRepository
	catalogService portout.CatalogServicePort
	idempotency    portout.IdempotencyRepository
}

func NewConfirmOrderService(
	repo portout.OrderRepository,
	catalog portout.CatalogServicePort,
	idempotency portout.IdempotencyRepository,
) *ConfirmOrderService {
	return &ConfirmOrderService{orderRepo: repo, catalogService: catalog, idempotency: idempotency}
}

var _ portin.ConfirmOrderUseCase = (*ConfirmOrderService)(nil)

// ConfirmOrder steps:
// 1. Return early if idempotency key was already processed.
// 2. Load order — must be PENDING.
// 3. Defensive check: order already CONFIRMED without matching key.
// 4. Snapshot prices from Catalog Service.
// 5. PENDING → CONFIRMED (domain enforces ≥1 item).
// 6. Persist and record idempotency entry.
func (s *ConfirmOrderService) ConfirmOrder(ctx context.Context, cmd portin.ConfirmOrderCommand) (*model.Order, error) {
	// 1. Idempotency check
	if cached, found, err := s.idempotency.FindResult(ctx, cmd.IdempotencyKey); err != nil {
		return nil, err
	} else if found {
		cachedOrder, err := s.orderRepo.FindByID(ctx, mustParseUUID(cached))
		if err != nil {
			return nil, err
		}
		if cachedOrder == nil {
			return nil, &domainerrors.OrderNotFoundError{ID: mustParseUUID(cached)}
		}
		return cachedOrder, nil
	}

	// 2. Load order
	order, err := s.orderRepo.FindByID(ctx, cmd.OrderID)
	if err != nil {
		return nil, err
	}
	if order == nil {
		return nil, &domainerrors.OrderNotFoundError{ID: cmd.OrderID}
	}

	// 3. Defensive idempotency
	if order.Status() == model.OrderStatusConfirmed {
		_ = s.idempotency.SaveResult(ctx, cmd.IdempotencyKey, order.ID().String())
		return order, nil
	}

	// 4. Snapshot prices
	for _, item := range order.Items() {
		details, err := s.catalogService.GetProduct(ctx, item.ProductID())
		if err != nil {
			return nil, err
		}
		if err := order.ApplyItemPrice(item.ProductID(), details.Price); err != nil {
			return nil, err
		}
	}

	// 5. State transition
	if err := order.Confirm(); err != nil {
		return nil, err
	}

	// 6. Persist
	saved, err := s.orderRepo.Save(ctx, order)
	if err != nil {
		return nil, err
	}
	_ = s.idempotency.SaveResult(ctx, cmd.IdempotencyKey, saved.ID().String())

	return saved, nil
}
