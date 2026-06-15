package model_test

import (
	"testing"

	"github.com/google/uuid"
	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
	"github.com/marketplace/order-service-go/internal/domain/model"
	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

func newOrder() *model.Order {
	return model.CreateOrder(uuid.New())
}

func TestOrder_Create_isPending(t *testing.T) {
	o := newOrder()
	assert.Equal(t, model.OrderStatusPending, o.Status())
	assert.Empty(t, o.Items())
	assert.Equal(t, 0, o.PaymentAttempts())
}

func TestOrder_AddItem_succeeds(t *testing.T) {
	o := newOrder()
	err := o.AddItem("P1", "Product One", 2)
	require.NoError(t, err)
	assert.Len(t, o.Items(), 1)
	assert.Equal(t, "P1", o.Items()[0].ProductID())
	assert.Equal(t, 2, o.Items()[0].Quantity())
}

func TestOrder_AddItem_incrementsExisting(t *testing.T) {
	o := newOrder()
	_ = o.AddItem("P1", "Product One", 2)
	err := o.AddItem("P1", "Product One", 3)
	require.NoError(t, err)
	assert.Len(t, o.Items(), 1)
	assert.Equal(t, 5, o.Items()[0].Quantity())
}

func TestOrder_AddItem_failsWhenNotPending(t *testing.T) {
	o := newOrder()
	_ = o.AddItem("P1", "P", 1)
	price, _ := model.NewMoneyFromString("10.00", "BRL")
	_ = o.ApplyItemPrice("P1", price)
	_ = o.Confirm()

	err := o.AddItem("P2", "Product Two", 1)
	var target *domainerrors.InvalidOrderStateError
	assert.ErrorAs(t, err, &target)
}

func TestOrder_Confirm_transitionsToPending(t *testing.T) {
	o := newOrder()
	_ = o.AddItem("P1", "P", 1)
	price, _ := model.NewMoneyFromString("10.00", "BRL")
	_ = o.ApplyItemPrice("P1", price)

	err := o.Confirm()
	require.NoError(t, err)
	assert.Equal(t, model.OrderStatusConfirmed, o.Status())
}

func TestOrder_Confirm_failsWithNoItems(t *testing.T) {
	o := newOrder()
	err := o.Confirm()
	var target *domainerrors.InvalidOrderStateError
	assert.ErrorAs(t, err, &target)
}

func TestOrder_StartPayment_transitionsToPaymentPending(t *testing.T) {
	o := newOrder()
	_ = o.AddItem("P1", "P", 1)
	price, _ := model.NewMoneyFromString("10.00", "BRL")
	_ = o.ApplyItemPrice("P1", price)
	_ = o.Confirm()

	err := o.StartPayment()
	require.NoError(t, err)
	assert.Equal(t, model.OrderStatusPaymentPending, o.Status())
}

func TestOrder_MarkPaid(t *testing.T) {
	o := newOrder()
	_ = o.AddItem("P1", "P", 1)
	price, _ := model.NewMoneyFromString("10.00", "BRL")
	_ = o.ApplyItemPrice("P1", price)
	_ = o.Confirm()
	_ = o.StartPayment()

	err := o.MarkPaid()
	require.NoError(t, err)
	assert.Equal(t, model.OrderStatusPaid, o.Status())
}

func TestOrder_RejectPayment_returnsToConfirmed(t *testing.T) {
	o := newOrder()
	_ = o.AddItem("P1", "P", 1)
	price, _ := model.NewMoneyFromString("10.00", "BRL")
	_ = o.ApplyItemPrice("P1", price)
	_ = o.Confirm()
	_ = o.StartPayment()

	err := o.RejectPayment()
	require.NoError(t, err)
	assert.Equal(t, model.OrderStatusConfirmed, o.Status())
	assert.Equal(t, 1, o.PaymentAttempts())
}

func TestOrder_RejectPayment_cancelledAfterThreeAttempts(t *testing.T) {
	o := newOrder()
	_ = o.AddItem("P1", "P", 1)
	price, _ := model.NewMoneyFromString("10.00", "BRL")
	_ = o.ApplyItemPrice("P1", price)

	for i := 0; i < model.MaxPaymentAttempts; i++ {
		_ = o.Confirm()
		_ = o.StartPayment()
		_ = o.RejectPayment()
		if i < model.MaxPaymentAttempts-1 {
			_ = o.ApplyItemPrice("P1", price)
		}
	}

	assert.Equal(t, model.OrderStatusCancelled, o.Status())
	assert.Equal(t, model.MaxPaymentAttempts, o.PaymentAttempts())
}

func TestOrder_Cancel_fromPending(t *testing.T) {
	o := newOrder()
	err := o.Cancel()
	require.NoError(t, err)
	assert.Equal(t, model.OrderStatusCancelled, o.Status())
}

func TestOrder_Cancel_paidOrderFails(t *testing.T) {
	o := newOrder()
	_ = o.AddItem("P1", "P", 1)
	price, _ := model.NewMoneyFromString("10.00", "BRL")
	_ = o.ApplyItemPrice("P1", price)
	_ = o.Confirm()
	_ = o.StartPayment()
	_ = o.MarkPaid()

	err := o.Cancel()
	var target *domainerrors.InvalidOrderStateError
	assert.ErrorAs(t, err, &target)
}

func TestOrder_Cancel_paymentPendingFails(t *testing.T) {
	o := newOrder()
	_ = o.AddItem("P1", "P", 1)
	price, _ := model.NewMoneyFromString("10.00", "BRL")
	_ = o.ApplyItemPrice("P1", price)
	_ = o.Confirm()
	_ = o.StartPayment()

	err := o.Cancel()
	var target *domainerrors.InvalidOrderStateError
	assert.ErrorAs(t, err, &target)
}

func TestOrder_TotalAmount(t *testing.T) {
	o := newOrder()
	_ = o.AddItem("P1", "P1", 2)
	_ = o.AddItem("P2", "P2", 3)
	price1, _ := model.NewMoneyFromString("10.00", "BRL")
	price2, _ := model.NewMoneyFromString("5.00", "BRL")
	_ = o.ApplyItemPrice("P1", price1)
	_ = o.ApplyItemPrice("P2", price2)

	total := o.TotalAmount()
	assert.Equal(t, "35.00", total.AmountString())
}

