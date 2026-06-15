package usecase

import "github.com/google/uuid"

func mustParseUUID(s string) uuid.UUID {
	id, err := uuid.Parse(s)
	if err != nil {
		panic("invalid UUID in idempotency result: " + s)
	}
	return id
}
