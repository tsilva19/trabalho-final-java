package httpadapter

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"math/big"
	"net/http"
	"time"

	"github.com/sony/gobreaker/v2"
	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
)

type productResponse struct {
	ID     string `json:"id"`
	Name   string `json:"name"`
	Status string `json:"status"`
	Price  struct {
		Amount   float64 `json:"amount"`
		Currency string  `json:"currency"`
	} `json:"price"`
}

type CatalogServiceAdapter struct {
	client  *http.Client
	baseURL string
	cb      *gobreaker.CircuitBreaker[any]
}

func NewCatalogServiceAdapter(baseURL string) portout.CatalogServicePort {
	cb := gobreaker.NewCircuitBreaker[any](gobreaker.Settings{
		Name:        "catalog-service",
		MaxRequests: 3,
		Interval:    30 * time.Second,
		Timeout:     10 * time.Second,
		ReadyToTrip: func(counts gobreaker.Counts) bool {
			return counts.ConsecutiveFailures >= 5
		},
	})
	return &CatalogServiceAdapter{
		client:  &http.Client{Timeout: 5 * time.Second},
		baseURL: baseURL,
		cb:      cb,
	}
}

func (a *CatalogServiceAdapter) GetProduct(ctx context.Context, productID string) (*portout.ProductDetails, error) {
	result, err := a.cb.Execute(func() (any, error) {
		req, err := http.NewRequestWithContext(ctx, http.MethodGet,
			fmt.Sprintf("%s/products/%s", a.baseURL, productID), nil)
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
			return nil, &domainerrors.ProductNotFoundError{ID: productID}
		case http.StatusUnprocessableEntity:
			return nil, &domainerrors.ProductUnavailableError{ID: productID}
		case http.StatusOK:
			// continue
		default:
			body, _ := io.ReadAll(resp.Body)
			return nil, fmt.Errorf("catalog service error %d: %s", resp.StatusCode, string(body))
		}

		var pr productResponse
		if err := json.NewDecoder(resp.Body).Decode(&pr); err != nil {
			return nil, fmt.Errorf("failed to decode product response: %w", err)
		}

		if pr.Status == "UNAVAILABLE" {
			return nil, &domainerrors.ProductUnavailableError{ID: productID}
		}

		rat := new(big.Rat).SetFloat64(pr.Price.Amount)
		price, err := model.NewMoney(rat, pr.Price.Currency)
		if err != nil {
			return nil, err
		}

		return &portout.ProductDetails{ID: pr.ID, Name: pr.Name, Price: price}, nil
	})

	if err != nil {
		switch err.(type) {
		case *domainerrors.ProductNotFoundError, *domainerrors.ProductUnavailableError:
			return nil, err
		default:
			slog.Error("catalog service unavailable", "error", err)
			return nil, fmt.Errorf("catalog service unavailable: %w", err)
		}
	}
	return result.(*portout.ProductDetails), nil
}
