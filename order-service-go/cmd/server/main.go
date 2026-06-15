package main

import (
	"context"
	"fmt"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"github.com/go-chi/chi/v5"
	chimiddleware "github.com/go-chi/chi/v5/middleware"
	"github.com/golang-migrate/migrate/v4"
	_ "github.com/golang-migrate/migrate/v4/database/postgres"
	_ "github.com/golang-migrate/migrate/v4/source/file"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/marketplace/order-service-go/internal/application/usecase"
	"github.com/marketplace/order-service-go/internal/infrastructure/adapter/in/web"
	httpadapter "github.com/marketplace/order-service-go/internal/infrastructure/adapter/out/http"
	"github.com/marketplace/order-service-go/internal/infrastructure/adapter/out/persistence"
	"github.com/marketplace/order-service-go/internal/infrastructure/config"
)

func main() {
	setupLogger()

	cfg, err := config.Load()
	if err != nil {
		slog.Error("failed to load config", "error", err)
		os.Exit(1)
	}

	pool, err := connectDB(cfg.DatabaseURL)
	if err != nil {
		slog.Error("failed to connect to database", "error", err)
		os.Exit(1)
	}
	defer pool.Close()

	if err := runMigrations(cfg.DatabaseURL); err != nil {
		slog.Error("failed to run migrations", "error", err)
		os.Exit(1)
	}

	// Repositories
	orderRepo := persistence.NewOrderRepository(pool)
	paymentRepo := persistence.NewPaymentRepository(pool)
	idempotencyRepo := persistence.NewIdempotencyRepository(pool)

	// External adapters
	customerSvc := httpadapter.NewCustomerServiceAdapter(cfg.WiremockURL)
	catalogSvc := httpadapter.NewCatalogServiceAdapter(cfg.WiremockURL)
	paymentGateway := httpadapter.NewPaymentGatewayAdapter(cfg.WiremockURL)
	notificationSvc := httpadapter.NewNotificationServiceAdapter(cfg.WiremockURL)

	// Use cases
	createOrder := usecase.NewCreateOrderService(orderRepo, customerSvc)
	addItem := usecase.NewAddItemService(orderRepo)
	confirmOrder := usecase.NewConfirmOrderService(orderRepo, catalogSvc, idempotencyRepo)
	cancelOrder := usecase.NewCancelOrderService(orderRepo, notificationSvc)
	getOrder := usecase.NewGetOrderService(orderRepo)
	listOrders := usecase.NewListOrdersByCustomerService(orderRepo)
	initiatePayment := usecase.NewInitiatePaymentService(orderRepo, paymentRepo, paymentGateway, notificationSvc, idempotencyRepo)
	getPayment := usecase.NewGetPaymentService(paymentRepo)
	processCallback := usecase.NewProcessPaymentCallbackService(paymentRepo, orderRepo, notificationSvc, idempotencyRepo)

	// Handlers
	orderHandler := web.NewOrderHandler(createOrder, addItem, confirmOrder, cancelOrder, getOrder, listOrders)
	paymentHandler := web.NewPaymentHandler(initiatePayment, getPayment, processCallback)

	// Router
	r := chi.NewRouter()
	r.Use(chimiddleware.RequestID)
	r.Use(chimiddleware.Recoverer)
	r.Use(web.CorrelationID)
	r.Use(web.Logger)

	jwtMiddleware := web.JWTAuth(cfg.JWKSEndpoint)

	r.Get("/health", web.HealthHandler)

	r.Route("/api/v1", func(r chi.Router) {
		r.Use(jwtMiddleware)

		r.Route("/orders", func(r chi.Router) {
			r.Post("/", orderHandler.CreateOrder)
			r.Get("/", orderHandler.ListByCustomer)
			r.Get("/{id}", orderHandler.GetOrder)
			r.Post("/{id}/items", orderHandler.AddItem)
			r.Post("/{id}/confirm", orderHandler.ConfirmOrder)
			r.Delete("/{id}", orderHandler.CancelOrder)
		})

		r.Route("/payments", func(r chi.Router) {
			r.Post("/", paymentHandler.InitiatePayment)
			r.Get("/{id}", paymentHandler.GetPayment)
			r.Post("/{id}/callback", paymentHandler.ProcessCallback)
		})
	})

	srv := &http.Server{
		Addr:         fmt.Sprintf(":%s", cfg.ServerPort),
		Handler:      r,
		ReadTimeout:  15 * time.Second,
		WriteTimeout: 15 * time.Second,
		IdleTimeout:  60 * time.Second,
	}

	done := make(chan os.Signal, 1)
	signal.Notify(done, os.Interrupt, syscall.SIGINT, syscall.SIGTERM)

	go func() {
		slog.Info("server started", "port", cfg.ServerPort)
		if err := srv.ListenAndServe(); err != nil && err != http.ErrServerClosed {
			slog.Error("server error", "error", err)
			os.Exit(1)
		}
	}()

	<-done
	slog.Info("server shutting down")

	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()

	if err := srv.Shutdown(ctx); err != nil {
		slog.Error("graceful shutdown failed", "error", err)
	}
	slog.Info("server stopped")
}

func connectDB(url string) (*pgxpool.Pool, error) {
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()

	pool, err := pgxpool.New(ctx, url)
	if err != nil {
		return nil, err
	}
	if err := pool.Ping(ctx); err != nil {
		return nil, err
	}
	slog.Info("database connected")
	return pool, nil
}

func runMigrations(dbURL string) error {
	m, err := migrate.New("file://migrations", dbURL)
	if err != nil {
		return err
	}
	if err := m.Up(); err != nil && err != migrate.ErrNoChange {
		return err
	}
	slog.Info("migrations applied")
	return nil
}

func setupLogger() {
	handler := slog.NewJSONHandler(os.Stdout, &slog.HandlerOptions{Level: slog.LevelInfo})
	slog.SetDefault(slog.New(handler))
}
