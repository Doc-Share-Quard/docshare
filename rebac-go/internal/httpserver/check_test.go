package httpserver

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"docshare-guard/rebac-go/internal/rebac"
)

type fakeCheckEngine struct {
	result  rebac.CheckResult
	err     error
	called  bool
	userID  string
	perm    rebac.Permission
	objType rebac.ObjectType
	objID   string
}

func (f *fakeCheckEngine) Check(
	_ context.Context,
	userID string,
	permission rebac.Permission,
	objectType rebac.ObjectType,
	objectID string,
) (rebac.CheckResult, error) {
	f.called = true
	f.userID = userID
	f.perm = permission
	f.objType = objectType
	f.objID = objectID

	return f.result, f.err
}

const validCheckBody = `{
	"subject": "user:123e4567-e89b-12d3-a456-426614174000",
	"permission": "read",
	"object": "document:550e8400-e29b-41d4-a716-446655440000"
}`

func TestCheckHandler(t *testing.T) {
	tests := []struct {
		name       string
		body       string
		engine     *fakeCheckEngine
		wantStatus int
		wantCalled bool
	}{
		{
			name: "allowed",
			body: validCheckBody,
			engine: &fakeCheckEngine{
				result: rebac.CheckResult{
					Allowed: true,
					Reason:  "DIRECT_VIEWER",
				},
			},
			wantStatus: http.StatusOK,
			wantCalled: true,
		},
		{
			name: "denied",
			body: validCheckBody,
			engine: &fakeCheckEngine{
				result: rebac.CheckResult{
					Allowed: false,
					Reason:  "NO_RELATION",
				},
			},
			wantStatus: http.StatusOK,
			wantCalled: true,
		},
		{
			name:       "invalid JSON",
			body:       `{invalid}`,
			engine:     &fakeCheckEngine{},
			wantStatus: http.StatusBadRequest,
		},
		{
			name: "invalid subject",
			body: `{
				"subject": "group:123e4567-e89b-12d3-a456-426614174000",
				"permission": "read",
				"object": "document:550e8400-e29b-41d4-a716-446655440000"
			}`,
			engine:     &fakeCheckEngine{},
			wantStatus: http.StatusBadRequest,
		},
		{
			name: "invalid object type",
			body: `{
				"subject": "user:123e4567-e89b-12d3-a456-426614174000",
				"permission": "read",
				"object": "group:550e8400-e29b-41d4-a716-446655440000"
			}`,
			engine:     &fakeCheckEngine{},
			wantStatus: http.StatusBadRequest,
		},
		{
			name: "invalid permission",
			body: `{
				"subject": "user:123e4567-e89b-12d3-a456-426614174000",
				"permission": "delete",
				"object": "document:550e8400-e29b-41d4-a716-446655440000"
			}`,
			engine:     &fakeCheckEngine{},
			wantStatus: http.StatusBadRequest,
		},
		{
			name: "unknown field",
			body: `{
				"subject": "user:123e4567-e89b-12d3-a456-426614174000",
				"permission": "read",
				"object": "document:550e8400-e29b-41d4-a716-446655440000",
				"unexpected": true
			}`,
			engine:     &fakeCheckEngine{},
			wantStatus: http.StatusBadRequest,
		},
		{
			name: "engine error",
			body: validCheckBody,
			engine: &fakeCheckEngine{
				err: errors.New("database error"),
			},
			wantStatus: http.StatusServiceUnavailable,
			wantCalled: true,
		},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			handler := NewCheckHandler(tt.engine)

			req := httptest.NewRequest(
				http.MethodPost,
				"/v1/check",
				strings.NewReader(tt.body),
			)
			recorder := httptest.NewRecorder()

			handler.Check(recorder, req)

			if recorder.Code != tt.wantStatus {
				t.Errorf(
					"got status %d, want %d",
					recorder.Code,
					tt.wantStatus,
				)
			}

			if tt.engine.called != tt.wantCalled {
				t.Errorf(
					"engine called = %v, want %v",
					tt.engine.called,
					tt.wantCalled,
				)
			}
		})
	}
}
