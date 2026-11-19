package nams

import (
	"errors"
	"fmt"
	"time"
)

// MemoryError is the base error type for all memory client errors.
type MemoryError struct {
	Message string
	Cause   error
}

func (e *MemoryError) Error() string {
	if e.Cause != nil {
		return fmt.Sprintf("%s: %v", e.Message, e.Cause)
	}
	return e.Message
}

func (e *MemoryError) Unwrap() error { return e.Cause }

// TransportError indicates an HTTP or network-level failure.
type TransportError struct {
	MemoryError
	StatusCode int
	// Code is the NAMS error code, such as "database_busy", when the response
	// has one.
	Code string
	// Max is the largest limit the service accepts, from a 400 invalid_limit.
	Max int
	// RetryAfter is the wait the service asked for, from a Retry-After header
	// given in seconds; nil when there is none.
	RetryAfter *time.Duration
	// Body is the parsed JSON response body, or its text when it is not JSON.
	Body any
}

// Is reports whether a 403 is matched by ErrForbidden.
func (e *AuthenticationError) Is(target error) bool {
	return target == ErrForbidden && e.StatusCode == 403
}

var statusKinds = map[error]int{
	ErrBadRequest:          400,
	ErrConflict:            409,
	ErrUnprocessableEntity: 422,
	ErrExternalDatabase:    424,
	ErrRateLimited:         429,
	ErrServiceUnavailable:  503,
}

// Is reports whether target is the kind of failure for e's status, such as
// ErrConflict for a 409. A 400 invalid_limit is both ErrInvalidLimit and
// ErrBadRequest.
func (e *TransportError) Is(target error) bool {
	if target == ErrInvalidLimit {
		return e.StatusCode == 400 && e.Code == "invalid_limit"
	}
	status, ok := statusKinds[target]
	return ok && e.StatusCode == status
}

// ConnectionError indicates failure to connect to the backend.
type ConnectionError struct{ MemoryError }

// AuthenticationError indicates invalid credentials, or, with StatusCode 403,
// credentials that may not do this.
type AuthenticationError struct {
	MemoryError
	StatusCode int
	// Body is the parsed JSON response body, or its text when it is not JSON.
	Body any
}

// NotSupportedError indicates the transport cannot fulfil the requested
// method (e.g. the hosted REST API has no equivalent).
type NotSupportedError struct{ MemoryError }

// ValidationError indicates the SDK refused an argument before any request.
type ValidationError struct{ MemoryError }

// ErrForbidden matches a 403: the credentials are valid but may not do this.
var ErrForbidden = errors.New("nams: forbidden")

// Kinds of REST failure, matched with errors.Is against a *TransportError.
var (
	ErrBadRequest          = errors.New("nams: bad request")
	ErrInvalidLimit        = errors.New("nams: invalid limit")
	ErrConflict            = errors.New("nams: conflict")
	ErrUnprocessableEntity = errors.New("nams: unprocessable entity")
	ErrExternalDatabase    = errors.New("nams: external database error")
	ErrRateLimited         = errors.New("nams: rate limited")
	ErrServiceUnavailable  = errors.New("nams: service unavailable")
)
