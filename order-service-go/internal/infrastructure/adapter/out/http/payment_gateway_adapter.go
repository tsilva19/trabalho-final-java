package httpadapter

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"time"

	"github.com/google/uuid"
	"github.com/sony/gobreaker/v2"
	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
)

type paymentGatewayRequest struct {
	OrderID  string  `json:"orderId"`
	Amount   float64 `json:"amount"`
	Currency string  `json:"currency"`
}

type paymentGatewayResponse struct {
	GatewayPaymentID string `json:"gatewayPaymentId"`
	Status           string `json:"status"`
}

type PaymentGatewayAdapter struct {
	client  *http.Client
	baseURL string
	cb      *gobreaker.CircuitBreaker[any]
}

func NewPaymentGatewayAdapter(baseURL string) portout.PaymentGatewayPort {
	// No retry for payment gateway — retrying can cause double-charges.
	cb := gobreaker.NewCircuitBreaker[any](gobreaker.Settings{
		Name:        "payment-gateway",
		MaxRequests: 2,
		Interval:    60 * time.Second,
		Timeout:     30 * time.Second,
		ReadyToTrip: func(counts gobreaker.Counts) bool {
			return counts.ConsecutiveFailures >= 3
		},
	})
	return &PaymentGatewayAdapter{
		client:  &http.Client{Timeout: 10 * time.Second},
		baseURL: baseURL,
		cb:      cb,
	}
}

func (a *PaymentGatewayAdapter) RequestPayment(ctx context.Context, orderID uuid.UUID, amount model.Money) (*portout.PaymentGatewayResponse, error) {
	result, err := a.cb.Execute(func() (any, error) {
		payload := paymentGatewayRequest{
			OrderID:  orderID.String(),
			Amount:   amount.AmountFloat64(),
			Currency: amount.Currency(),
		}
		body, _ := json.Marshal(payload)

		req, err := http.NewRequestWithContext(ctx, http.MethodPost,
			fmt.Sprintf("%s/payments", a.baseURL), bytes.NewReader(body))
		if err != nil {
			return nil, err
		}
		req.Header.Set("Content-Type", "application/json")

		resp, err := a.client.Do(req)
		if err != nil {
			return nil, err
		}
		defer resp.Body.Close()

		respBody, _ := io.ReadAll(resp.Body)

		if resp.StatusCode < 200 || resp.StatusCode >= 300 {
			return nil, &domainerrors.PaymentGatewayError{
				Message: fmt.Sprintf("gateway returned %d: %s", resp.StatusCode, string(respBody)),
			}
		}

		var gwResp paymentGatewayResponse
		if err := json.Unmarshal(respBody, &gwResp); err != nil {
			return nil, &domainerrors.PaymentGatewayError{Message: "invalid gateway response: " + err.Error()}
		}
		if gwResp.GatewayPaymentID == "" {
			return nil, &domainerrors.PaymentGatewayError{Message: "gateway returned empty gatewayPaymentId"}
		}

		status := model.PaymentStatus(gwResp.Status)
		if status != model.PaymentStatusApproved && status != model.PaymentStatusRejected {
			return nil, &domainerrors.PaymentGatewayError{Message: "unknown gateway status: " + gwResp.Status}
		}

		return &portout.PaymentGatewayResponse{
			GatewayPaymentID: gwResp.GatewayPaymentID,
			Status:           status,
		}, nil
	})

	if err != nil {
		switch err.(type) {
		case *domainerrors.PaymentGatewayError:
			return nil, err
		default:
			slog.Error("payment gateway circuit open", "error", err)
			return nil, &domainerrors.PaymentGatewayError{Message: "payment gateway unavailable (circuit open): " + err.Error()}
		}
	}
	return result.(*portout.PaymentGatewayResponse), nil
}
