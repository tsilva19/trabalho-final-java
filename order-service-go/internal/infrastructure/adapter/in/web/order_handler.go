package web

import (
	"encoding/json"
	"net/http"

	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"
	portin "github.com/marketplace/order-service-go/internal/domain/port/in"
	"github.com/marketplace/order-service-go/internal/infrastructure/adapter/in/web/dto"
)

type OrderHandler struct {
	createOrder  portin.CreateOrderUseCase
	addItem      portin.AddItemUseCase
	confirmOrder portin.ConfirmOrderUseCase
	cancelOrder  portin.CancelOrderUseCase
	getOrder     portin.GetOrderUseCase
	listOrders   portin.ListOrdersByCustomerUseCase
}

func NewOrderHandler(
	create portin.CreateOrderUseCase,
	add portin.AddItemUseCase,
	confirm portin.ConfirmOrderUseCase,
	cancel portin.CancelOrderUseCase,
	get portin.GetOrderUseCase,
	list portin.ListOrdersByCustomerUseCase,
) *OrderHandler {
	return &OrderHandler{
		createOrder:  create,
		addItem:      add,
		confirmOrder: confirm,
		cancelOrder:  cancel,
		getOrder:     get,
		listOrders:   list,
	}
}

// POST /api/v1/orders
func (h *OrderHandler) CreateOrder(w http.ResponseWriter, r *http.Request) {
	var req dto.CreateOrderRequest
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		WriteValidationError(w, "request body could not be parsed")
		return
	}
	if req.CustomerID == "" {
		WriteValidationError(w, "customerId is required")
		return
	}
	customerID, err := uuid.Parse(req.CustomerID)
	if err != nil {
		WriteValidationError(w, "customerId must be a valid UUID")
		return
	}

	order, err := h.createOrder.CreateOrder(r.Context(), portin.CreateOrderCommand{CustomerID: customerID})
	if err != nil {
		WriteError(w, err)
		return
	}

	w.Header().Set("Location", "/api/v1/orders/"+order.ID().String())
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(http.StatusCreated)
	_ = json.NewEncoder(w).Encode(dto.ToOrderResponse(order))
}

// POST /api/v1/orders/{id}/items
func (h *OrderHandler) AddItem(w http.ResponseWriter, r *http.Request) {
	orderID, err := uuid.Parse(chi.URLParam(r, "id"))
	if err != nil {
		WriteValidationError(w, "id must be a valid UUID")
		return
	}

	var req dto.AddItemRequest
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		WriteValidationError(w, "request body could not be parsed")
		return
	}
	if req.ProductID == "" {
		WriteValidationError(w, "productId is required")
		return
	}
	if req.ProductName == "" {
		WriteValidationError(w, "productName is required")
		return
	}
	if req.Quantity <= 0 {
		WriteValidationError(w, "quantity must be positive")
		return
	}

	order, err := h.addItem.AddItem(r.Context(), portin.AddItemCommand{
		OrderID:     orderID,
		ProductID:   req.ProductID,
		ProductName: req.ProductName,
		Quantity:    req.Quantity,
	})
	if err != nil {
		WriteError(w, err)
		return
	}

	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(dto.ToOrderResponse(order))
}

// POST /api/v1/orders/{id}/confirm
func (h *OrderHandler) ConfirmOrder(w http.ResponseWriter, r *http.Request) {
	orderID, err := uuid.Parse(chi.URLParam(r, "id"))
	if err != nil {
		WriteValidationError(w, "id must be a valid UUID")
		return
	}

	idempotencyKey := r.Header.Get("Idempotency-Key")
	if idempotencyKey == "" {
		WriteValidationError(w, "Idempotency-Key header is required")
		return
	}

	order, err := h.confirmOrder.ConfirmOrder(r.Context(), portin.ConfirmOrderCommand{
		OrderID:        orderID,
		IdempotencyKey: idempotencyKey,
	})
	if err != nil {
		WriteError(w, err)
		return
	}

	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(dto.ToOrderResponse(order))
}

// DELETE /api/v1/orders/{id}
func (h *OrderHandler) CancelOrder(w http.ResponseWriter, r *http.Request) {
	orderID, err := uuid.Parse(chi.URLParam(r, "id"))
	if err != nil {
		WriteValidationError(w, "id must be a valid UUID")
		return
	}

	order, err := h.cancelOrder.CancelOrder(r.Context(), portin.CancelOrderCommand{OrderID: orderID})
	if err != nil {
		WriteError(w, err)
		return
	}

	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(dto.ToOrderResponse(order))
}

// GET /api/v1/orders/{id}
func (h *OrderHandler) GetOrder(w http.ResponseWriter, r *http.Request) {
	orderID, err := uuid.Parse(chi.URLParam(r, "id"))
	if err != nil {
		WriteValidationError(w, "id must be a valid UUID")
		return
	}

	order, err := h.getOrder.GetOrder(r.Context(), orderID)
	if err != nil {
		WriteError(w, err)
		return
	}

	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(dto.ToOrderResponse(order))
}

// GET /api/v1/orders?customerId=...
func (h *OrderHandler) ListByCustomer(w http.ResponseWriter, r *http.Request) {
	customerIDStr := r.URL.Query().Get("customerId")
	if customerIDStr == "" {
		WriteValidationError(w, "customerId query parameter is required")
		return
	}
	customerID, err := uuid.Parse(customerIDStr)
	if err != nil {
		WriteValidationError(w, "customerId must be a valid UUID")
		return
	}

	orders, err := h.listOrders.ListByCustomer(r.Context(), customerID)
	if err != nil {
		WriteError(w, err)
		return
	}

	responses := make([]dto.OrderResponse, 0, len(orders))
	for _, o := range orders {
		responses = append(responses, dto.ToOrderResponse(o))
	}

	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(responses)
}
