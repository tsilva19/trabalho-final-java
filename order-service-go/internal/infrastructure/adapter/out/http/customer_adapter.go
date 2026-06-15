package httpadapter

import (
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
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
)

type customerResponse struct {
	ID     string `json:"id"`
	Status string `json:"status"`
}

type CustomerServiceAdapter struct {
	client  *http.Client
	baseURL string
	cb      *gobreaker.CircuitBreaker[any]
}

func NewCustomerServiceAdapter(baseURL string) portout.CustomerServicePort {
	cb := gobreaker.NewCircuitBreaker[any](gobreaker.Settings{
		Name:        "customer-service",
		MaxRequests: 3,
		Interval:    30 * time.Second,
		Timeout:     10 * time.Second,
		ReadyToTrip: func(counts gobreaker.Counts) bool {
			return counts.ConsecutiveFailures >= 5
		},
	})
	return &CustomerServiceAdapter{
		client:  &http.Client{Timeout: 5 * time.Second},
		baseURL: baseURL,
		cb:      cb,
	}
}

func (a *CustomerServiceAdapter) ValidateActive(ctx context.Context, customerID uuid.UUID) error {
	_, err := a.cb.Execute(func() (any, error) {
		req, err := http.NewRequestWithContext(ctx, http.MethodGet,
			fmt.Sprintf("%s/customers/%s", a.baseURL, customerID), nil)
		if err != nil {
			return nil, err
		}

		resp, err := a.client.Do(req)
		if err != nil {
			return nil, err
		}
		defer resp.Body.Close()

		switch resp.StatusCode {
		case http.StatusNotFound:
			return nil, &domainerrors.CustomerNotFoundError{ID: customerID}
		case http.StatusOK:
			// continue
		default:
			body, _ := io.ReadAll(resp.Body)
			return nil, fmt.Errorf("customer service error %d: %s", resp.StatusCode, string(body))
		}

		var cr customerResponse
		if err := json.NewDecoder(resp.Body).Decode(&cr); err != nil {
			return nil, fmt.Errorf("failed to decode customer response: %w", err)
		}

		if cr.Status == "BLOCKED" {
			return nil, &domainerrors.CustomerBlockedError{ID: customerID}
		}

		return nil, nil
	})

	// Unwrap CB error to domain errors
	if err != nil {
		switch err.(type) {
		case *domainerrors.CustomerNotFoundError, *domainerrors.CustomerBlockedError:
			return err
		default:
			slog.Error("customer service unavailable", "error", err)
			return fmt.Errorf("customer service unavailable: %w", err)
		}
	}
	return nil
}
