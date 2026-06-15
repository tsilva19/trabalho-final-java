package web

import (
	"encoding/json"
	"net/http"

	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
)

// ProblemDetail follows RFC 7807.
type ProblemDetail struct {
	Type     string         `json:"type"`
	Title    string         `json:"title"`
	Status   int            `json:"status"`
	Detail   string         `json:"detail"`
	Extra    map[string]any `json:"-"`
}

func (p ProblemDetail) MarshalJSON() ([]byte, error) {
	m := map[string]any{
		"type":   p.Type,
		"title":  p.Title,
		"status": p.Status,
		"detail": p.Detail,
	}
	for k, v := range p.Extra {
		m[k] = v
	}
	return json.Marshal(m)
}

func writeProblem(w http.ResponseWriter, status int, slug, detail string, extra map[string]any) {
	p := ProblemDetail{
		Type:   "/errors/" + slug,
		Title:  slugToTitle(slug),
		Status: status,
		Detail: detail,
		Extra:  extra,
	}
	w.Header().Set("Content-Type", "application/problem+json")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(p)
}

func WriteError(w http.ResponseWriter, err error) {
	switch e := err.(type) {
	case *domainerrors.OrderNotFoundError:
		writeProblem(w, http.StatusNotFound, "order-not-found", e.Error(),
			map[string]any{"orderId": e.ID})
	case *domainerrors.PaymentNotFoundError:
		writeProblem(w, http.StatusNotFound, "payment-not-found", e.Error(),
			map[string]any{"paymentId": e.ID})
	case *domainerrors.CustomerNotFoundError:
		writeProblem(w, http.StatusNotFound, "customer-not-found", e.Error(),
			map[string]any{"customerId": e.ID})
	case *domainerrors.ProductNotFoundError:
		writeProblem(w, http.StatusNotFound, "product-not-found", e.Error(),
			map[string]any{"productId": e.ID})
	case *domainerrors.CustomerBlockedError:
		writeProblem(w, http.StatusUnprocessableEntity, "customer-blocked", e.Error(),
			map[string]any{"customerId": e.ID})
	case *domainerrors.ProductUnavailableError:
		writeProblem(w, http.StatusUnprocessableEntity, "product-unavailable", e.Error(),
			map[string]any{"productId": e.ID})
	case *domainerrors.InvalidOrderStateError:
		writeProblem(w, http.StatusConflict, "invalid-order-state", e.Error(),
			map[string]any{"orderId": e.OrderID})
	case *domainerrors.DuplicateActiveOrderError:
		writeProblem(w, http.StatusConflict, "duplicate-active-order", e.Error(),
			map[string]any{"customerId": e.CustomerID})
	case *domainerrors.ConcurrentModificationError:
		writeProblem(w, http.StatusConflict, "concurrent-modification", e.Error(),
			map[string]any{"orderId": e.OrderID})
	case *domainerrors.PaymentGatewayError:
		writeProblem(w, http.StatusBadGateway, "payment-gateway-error",
			"The payment gateway is temporarily unavailable. Please retry.", nil)
	default:
		writeProblem(w, http.StatusInternalServerError, "internal-error",
			"An unexpected error occurred. Please contact support.", nil)
	}
}

func WriteValidationError(w http.ResponseWriter, detail string) {
	writeProblem(w, http.StatusBadRequest, "validation-error", detail, nil)
}

func slugToTitle(slug string) string {
	result := make([]byte, 0, len(slug))
	capitalise := true
	for i := 0; i < len(slug); i++ {
		c := slug[i]
		if c == '-' {
			result = append(result, ' ')
			capitalise = true
			continue
		}
		if capitalise {
			if c >= 'a' && c <= 'z' {
				c -= 32
			}
			capitalise = false
		}
		result = append(result, c)
	}
	return string(result)
}
