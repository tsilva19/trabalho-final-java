package model_test

import (
	"math/big"
	"testing"

	"github.com/marketplace/order-service-go/internal/domain/model"
	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

func TestNewMoney_valid(t *testing.T) {
	m, err := model.NewMoney(new(big.Rat).SetFloat64(10.50), "BRL")
	require.NoError(t, err)
	assert.Equal(t, "BRL", m.Currency())
	assert.Equal(t, "10.50", m.AmountString())
}

func TestNewMoney_negativeFails(t *testing.T) {
	_, err := model.NewMoney(new(big.Rat).SetFloat64(-1), "BRL")
	assert.Error(t, err)
}

func TestNewMoney_invalidCurrencyFails(t *testing.T) {
	_, err := model.NewMoney(new(big.Rat).SetFloat64(10), "br")
	assert.Error(t, err)
}

func TestMoney_Add_sameCurrency(t *testing.T) {
	a, _ := model.NewMoneyFromString("10.00", "BRL")
	b, _ := model.NewMoneyFromString("5.50", "BRL")
	result, err := a.Add(b)
	require.NoError(t, err)
	assert.Equal(t, "15.50", result.AmountString())
}

func TestMoney_Add_differentCurrencyFails(t *testing.T) {
	a, _ := model.NewMoneyFromString("10.00", "BRL")
	b, _ := model.NewMoneyFromString("5.00", "USD")
	_, err := a.Add(b)
	assert.Error(t, err)
}

func TestMoney_Multiply(t *testing.T) {
	m, _ := model.NewMoneyFromString("5.00", "BRL")
	result, err := m.Multiply(3)
	require.NoError(t, err)
	assert.Equal(t, "15.00", result.AmountString())
}

func TestMoney_Multiply_negativeFactorFails(t *testing.T) {
	m, _ := model.NewMoneyFromString("5.00", "BRL")
	_, err := m.Multiply(-1)
	assert.Error(t, err)
}

func TestMoney_Equal(t *testing.T) {
	a, _ := model.NewMoneyFromString("10.00", "BRL")
	b, _ := model.NewMoneyFromString("10.00", "BRL")
	assert.True(t, a.Equal(b))
}

func TestMoney_IsZero(t *testing.T) {
	assert.True(t, model.ZeroBRL.IsZero())
	m, _ := model.NewMoneyFromString("0.01", "BRL")
	assert.False(t, m.IsZero())
}
