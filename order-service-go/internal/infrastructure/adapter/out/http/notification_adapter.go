package httpadapter

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"log/slog"
	"net/http"
	"time"

	"github.com/google/uuid"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
)

type notificationRequest struct {
	CustomerID string `json:"customerId"`
	OrderID    string `json:"orderId"`
	Event      string `json:"event"`
}

type NotificationServiceAdapter struct {
	client  *http.Client
	baseURL string
}

func NewNotificationServiceAdapter(baseURL string) portout.NotificationServicePort {
	return &NotificationServiceAdapter{
		client:  &http.Client{Timeout: 3 * time.Second},
		baseURL: baseURL,
	}
}

func (a *NotificationServiceAdapter) NotifyOrderPaid(ctx context.Context, customerID, orderID uuid.UUID) {
	a.sendNotification(ctx, customerID, orderID, "ORDER_PAID")
}

func (a *NotificationServiceAdapter) NotifyOrderCancelled(ctx context.Context, customerID, orderID uuid.UUID) {
	a.sendNotification(ctx, customerID, orderID, "ORDER_CANCELLED")
}

func (a *NotificationServiceAdapter) sendNotification(ctx context.Context, customerID, orderID uuid.UUID, event string) {
	payload := notificationRequest{
		CustomerID: customerID.String(),
		OrderID:    orderID.String(),
		Event:      event,
	}
	body, _ := json.Marshal(payload)

	req, err := http.NewRequestWithContext(ctx, http.MethodPost,
		fmt.Sprintf("%s/notifications", a.baseURL), bytes.NewReader(body))
	if err != nil {
		slog.Warn("failed to build notification request", "error", err, "event", event)
		return
	}
	req.Header.Set("Content-Type", "application/json")

	resp, err := a.client.Do(req)
	if err != nil {
		slog.Warn("notification delivery failed", "error", err, "event", event)
		return
	}
	defer resp.Body.Close()

	if resp.StatusCode >= 300 {
		slog.Warn("notification service returned error", "status", resp.StatusCode, "event", event)
	}
}
