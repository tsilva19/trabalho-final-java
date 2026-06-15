package dto

import (
	"time"

	"github.com/marketplace/order-service-go/internal/domain/model"
)

type MoneyResponse struct {
	Amount   string `json:"amount"`
	Currency string `json:"currency"`
}

type OrderItemResponse struct {
	ProductID   string         `json:"productId"`
	ProductName string         `json:"productName"`
	Quantity    int            `json:"quantity"`
	UnitPrice   *MoneyResponse `json:"unitPrice,omitempty"`
	Subtotal    *MoneyResponse `json:"subtotal,omitempty"`
}

type OrderResponse struct {
	ID              string              `json:"id"`
	CustomerID      string              `json:"customerId"`
	Status          string              `json:"status"`
	Items           []OrderItemResponse `json:"items"`
	TotalAmount     MoneyResponse       `json:"totalAmount"`
	PaymentAttempts int                 `json:"paymentAttempts"`
	CreatedAt       time.Time           `json:"createdAt"`
	UpdatedAt       time.Time           `json:"updatedAt"`
}

type PaymentResponse struct {
	ID               string        `json:"id"`
	OrderID          string        `json:"orderId"`
	Amount           MoneyResponse `json:"amount"`
	Status           string        `json:"status"`
	GatewayPaymentID string        `json:"gatewayPaymentId,omitempty"`
	CreatedAt        time.Time     `json:"createdAt"`
	UpdatedAt        time.Time     `json:"updatedAt"`
}

func ToOrderResponse(order *model.Order) OrderResponse {
	items := make([]OrderItemResponse, 0, len(order.Items()))
	for _, item := range order.Items() {
		ir := OrderItemResponse{
			ProductID:   item.ProductID(),
			ProductName: item.ProductName(),
			Quantity:    item.Quantity(),
		}
		if item.UnitPrice() != nil {
			ir.UnitPrice = &MoneyResponse{
				Amount:   item.UnitPrice().AmountString(),
				Currency: item.UnitPrice().Currency(),
			}
		}
		if sub := item.Subtotal(); sub != nil {
			ir.Subtotal = &MoneyResponse{
				Amount:   sub.AmountString(),
				Currency: sub.Currency(),
			}
		}
		items = append(items, ir)
	}

	total := order.TotalAmount()
	return OrderResponse{
		ID:         order.ID().String(),
		CustomerID: order.CustomerID().String(),
		Status:     string(order.Status()),
		Items:      items,
		TotalAmount: MoneyResponse{
			Amount:   total.AmountString(),
			Currency: total.Currency(),
		},
		PaymentAttempts: order.PaymentAttempts(),
		CreatedAt:       order.CreatedAt(),
		UpdatedAt:       order.UpdatedAt(),
	}
}

func ToPaymentResponse(payment *model.Payment) PaymentResponse {
	return PaymentResponse{
		ID:      payment.ID().String(),
		OrderID: payment.OrderID().String(),
		Amount: MoneyResponse{
			Amount:   payment.Amount().AmountString(),
			Currency: payment.Amount().Currency(),
		},
		Status:           string(payment.Status()),
		GatewayPaymentID: payment.GatewayPaymentID(),
		CreatedAt:        payment.CreatedAt(),
		UpdatedAt:        payment.UpdatedAt(),
	}
}
