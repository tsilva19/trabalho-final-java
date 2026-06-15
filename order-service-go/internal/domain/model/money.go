package model

import (
	"fmt"
	"math/big"
	"regexp"
)

var currencyRe = regexp.MustCompile(`^[A-Z]{3}$`)

// Money is an immutable value object representing a monetary amount.
type Money struct {
	amount   *big.Rat
	currency string
}

var ZeroBRL = Money{amount: new(big.Rat), currency: "BRL"}

func NewMoney(amount *big.Rat, currency string) (Money, error) {
	if !currencyRe.MatchString(currency) {
		return Money{}, fmt.Errorf("currency must be an ISO 4217 code: %s", currency)
	}
	if amount.Sign() < 0 {
		return Money{}, fmt.Errorf("money amount cannot be negative")
	}
	return Money{amount: new(big.Rat).Set(amount), currency: currency}, nil
}

func NewMoneyFromFloat(amount float64, currency string) (Money, error) {
	r := new(big.Rat).SetFloat64(amount)
	return NewMoney(r, currency)
}

func NewMoneyFromString(amount string, currency string) (Money, error) {
	r, ok := new(big.Rat).SetString(amount)
	if !ok {
		return Money{}, fmt.Errorf("invalid amount: %s", amount)
	}
	return NewMoney(r, currency)
}

func (m Money) Add(other Money) (Money, error) {
	if m.currency != other.currency {
		return Money{}, fmt.Errorf("currency mismatch: %s vs %s", m.currency, other.currency)
	}
	result := new(big.Rat).Add(m.amount, other.amount)
	return Money{amount: result, currency: m.currency}, nil
}

func (m Money) Multiply(factor int) (Money, error) {
	if factor < 0 {
		return Money{}, fmt.Errorf("multiplication factor cannot be negative: %d", factor)
	}
	result := new(big.Rat).Mul(m.amount, new(big.Rat).SetInt64(int64(factor)))
	return Money{amount: result, currency: m.currency}, nil
}

func (m Money) IsZero() bool {
	return m.amount.Sign() == 0
}

func (m Money) Amount() *big.Rat { return new(big.Rat).Set(m.amount) }
func (m Money) Currency() string { return m.currency }

// AmountFloat64 returns the amount as a float64 (used for JSON/DB serialisation).
func (m Money) AmountFloat64() float64 {
	f, _ := m.amount.Float64()
	return f
}

// AmountString returns the amount as a decimal string with 2 decimal places.
func (m Money) AmountString() string {
	f, _ := m.amount.Float64()
	return fmt.Sprintf("%.2f", f)
}

func (m Money) Equal(other Money) bool {
	return m.currency == other.currency && m.amount.Cmp(other.amount) == 0
}

func (m Money) String() string {
	return fmt.Sprintf("%s %s", m.currency, m.AmountString())
}
