package web

import (
	"encoding/json"
	"net/http"

	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portin "github.com/marketplace/order-service-go/internal/domain/port/in"
	"github.com/marketplace/order-service-go/internal/infrastructure/adapter/in/web/dto"
)

type PaymentHandler struct {
	initiatePayment  portin.InitiatePaymentUseCase
	getPayment       portin.GetPaymentUseCase
	processCallback  portin.ProcessPaymentCallbackUseCase
}

func NewPaymentHandler(
	initiate portin.InitiatePaymentUseCase,
	get portin.GetPaymentUseCase,
	callback portin.ProcessPaymentCallbackUseCase,
) *PaymentHandler {
	return &PaymentHandler{
		initiatePayment: initiate,
		getPayment:      get,
		processCallback: callback,
	}
}

// POST /api/v1/payments
func (h *PaymentHandler) InitiatePayment(w http.ResponseWriter, r *http.Request) {
	idempotencyKey := r.Header.Get("Idempotency-Key")
	if idempotencyKey == "" {
		WriteValidationError(w, "Idempotency-Key header is required")
		return
	}

	var req dto.InitiatePaymentRequest
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		WriteValidationError(w, "request body could not be parsed")
		return
	}
	if req.OrderID == "" {
		WriteValidationError(w, "orderId is required")
		return
	}
	orderID, err := uuid.Parse(req.OrderID)
	if err != nil {
		WriteValidationError(w, "orderId must be a valid UUID")
		return
	}

	payment, err := h.initiatePayment.InitiatePayment(r.Context(), portin.InitiatePaymentCommand{
		OrderID:        orderID,
		IdempotencyKey: idempotencyKey,
	})
	if err != nil {
		WriteError(w, err)
		return
	}

	w.Header().Set("Location", "/api/v1/payments/"+payment.ID().String())
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(http.StatusCreated)
	_ = json.NewEncoder(w).Encode(dto.ToPaymentResponse(payment))
}

// GET /api/v1/payments/{id}
func (h *PaymentHandler) GetPayment(w http.ResponseWriter, r *http.Request) {
	paymentID, err := uuid.Parse(chi.URLParam(r, "id"))
	if err != nil {
		WriteValidationError(w, "id must be a valid UUID")
		return
	}

	payment, err := h.getPayment.GetPayment(r.Context(), paymentID)
	if err != nil {
		WriteError(w, err)
		return
	}

	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(dto.ToPaymentResponse(payment))
}

// POST /api/v1/payments/{id}/callback
func (h *PaymentHandler) ProcessCallback(w http.ResponseWriter, r *http.Request) {
	paymentID, err := uuid.Parse(chi.URLParam(r, "id"))
	if err != nil {
		WriteValidationError(w, "id must be a valid UUID")
		return
	}

	idempotencyKey := r.Header.Get("Idempotency-Key")
	if idempotencyKey == "" {
		WriteValidationError(w, "Idempotency-Key header is required")
		return
	}

	var req dto.PaymentCallbackRequest
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		WriteValidationError(w, "request body could not be parsed")
		return
	}
	if req.GatewayPaymentID == "" {
		WriteValidationError(w, "gatewayPaymentId is required")
		return
	}
	status := model.PaymentStatus(req.Status)
	if status != model.PaymentStatusApproved && status != model.PaymentStatusRejected {
		WriteValidationError(w, "status must be APPROVED or REJECTED")
		return
	}

	if err := h.processCallback.ProcessCallback(r.Context(), portin.ProcessCallbackCommand{
		PaymentID:        paymentID,
		GatewayPaymentID: req.GatewayPaymentID,
		CallbackStatus:   status,
		IdempotencyKey:   idempotencyKey,
	}); err != nil {
		WriteError(w, err)
		return
	}

	w.WriteHeader(http.StatusNoContent)
}
