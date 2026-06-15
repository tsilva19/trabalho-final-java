package dto

type CreateOrderRequest struct {
	CustomerID string `json:"customerId"`
}

type AddItemRequest struct {
	ProductID   string `json:"productId"`
	ProductName string `json:"productName"`
	Quantity    int    `json:"quantity"`
}

type InitiatePaymentRequest struct {
	OrderID string `json:"orderId"`
}

type PaymentCallbackRequest struct {
	GatewayPaymentID string `json:"gatewayPaymentId"`
	Status           string `json:"status"`
}
