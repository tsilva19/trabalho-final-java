package usecase

import (
	"context"

	"github.com/google/uuid"
	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portin "github.com/marketplace/order-service-go/internal/domain/port/in"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
)

type GetPaymentService struct {
	paymentRepo portout.PaymentRepository
}

func NewGetPaymentService(repo portout.PaymentRepository) *GetPaymentService {
	return &GetPaymentService{paymentRepo: repo}
}

var _ portin.GetPaymentUseCase = (*GetPaymentService)(nil)

func (s *GetPaymentService) GetPayment(ctx context.Context, id uuid.UUID) (*model.Payment, error) {
	payment, err := s.paymentRepo.FindByID(ctx, id)
	if err != nil {
		return nil, err
	}
	if payment == nil {
		return nil, &domainerrors.PaymentNotFoundError{ID: id}
	}
	return payment, nil
}
