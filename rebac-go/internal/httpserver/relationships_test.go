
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

type fakeRelationshipRepository struct {
	tuple        rebac.Tuple
	called       bool
	err          error
	deleteResult bool
}

func (f *fakeRelationshipRepository) Add(
	_ context.Context,
	tuple rebac.Tuple,
) error {
	f.called = true
	f.tuple = tuple
	return f.err
}

func (f *fakeRelationshipRepository) Delete(
	_ context.Context,
	tuple rebac.Tuple,
) (bool, error) {
	f.called = true
	f.tuple = tuple
	return f.deleteResult, f.err
}

const validRelationshipBody = `{
	"object_type": "document",
	"object_id": "550e8400-e29b-41d4-a716-446655440000",
	"relation": "viewer",
	"subject_type": "user",
	"subject_id": "123e4567-e89b-12d3-a456-426614174000"
}`

func TestRelationshipHandlerAdd(t *testing.T) {
	tests := []struct {
		name       string
		body       string
		repository *fakeRelationshipRepository
		wantStatus int
		wantCalled bool
	}{
		{
			name:       "valid tuple",
			body:       validRelationshipBody,
			repository: &fakeRelationshipRepository{},
			wantStatus: http.StatusOK,
			wantCalled: true,
		},
		{
			name:       "invalid JSON",
			body:       `{invalid}`,
			repository: &fakeRelationshipRepository{},
			wantStatus: http.StatusBadRequest,
		},
		{
			name: "invalid tuple",
			body: `{
				"object_type": "document",
				"object_id": "invalid",
				"relation": "viewer",
				"subject_type": "user",
				"subject_id": "123e4567-e89b-12d3-a456-426614174000"
			}`,
			repository: &fakeRelationshipRepository{},
			wantStatus: http.StatusBadRequest,
		},
		{
			name: "unknown JSON field",
			body: `{
				"object_type": "document",
				"object_id": "550e8400-e29b-41d4-a716-446655440000",
				"relation": "viewer",
				"subject_type": "user",
				"subject_id": "123e4567-e89b-12d3-a456-426614174000",
				"unexpected": true
			}`,
			repository: &fakeRelationshipRepository{},
			wantStatus: http.StatusBadRequest,
		},
		{
			name:       "repository error",
			body:       validRelationshipBody,
			repository: &fakeRelationshipRepository{err: errors.New("database error")},
			wantStatus: http.StatusServiceUnavailable,
			wantCalled: true,
		},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			handler := NewRelationshipHandler(tt.repository)
			req := httptest.NewRequest(http.MethodPost, "/v1/relationships", strings.NewReader(tt.body))
			recorder := httptest.NewRecorder()

			handler.Add(recorder, req)

			if recorder.Code != tt.wantStatus {
				t.Errorf("got status %d, want %d", recorder.Code, tt.wantStatus)
			}
			if tt.repository.called != tt.wantCalled {
				t.Errorf("repository called = %v, want %v", tt.repository.called, tt.wantCalled)
			}
		})
	}
}

func TestRelationshipHandlerDelete(t *testing.T) {
	tests := []struct {
		name         string
		repository   *fakeRelationshipRepository
		wantStatus   int
		wantResponse string
		wantCalled   bool
	}{
		{
			name: "existing relationship",
			repository: &fakeRelationshipRepository{
				deleteResult: true,
			},
			wantStatus:   http.StatusOK,
			wantResponse: "deleted",
			wantCalled:   true,
		},
		{
			name:         "relationship not found",
			repository:   &fakeRelationshipRepository{},
			wantStatus:   http.StatusOK,
			wantResponse: "not_found",
			wantCalled:   true,
		},
		{
			name: "repository error",
			repository: &fakeRelationshipRepository{
				err: errors.New("database error"),
			},
			wantStatus: http.StatusServiceUnavailable,
			wantCalled: true,
		},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			handler := NewRelationshipHandler(tt.repository)
			req := httptest.NewRequest(http.MethodDelete, "/v1/relationships", strings.NewReader(validRelationshipBody))
			recorder := httptest.NewRecorder()

			handler.Delete(recorder, req)

			if recorder.Code != tt.wantStatus {
				t.Errorf("got status %d, want %d", recorder.Code, tt.wantStatus)
			}
			if tt.repository.called != tt.wantCalled {
				t.Errorf("repository called = %v, want %v", tt.repository.called, tt.wantCalled)
			}
			if tt.wantResponse != "" && !strings.Contains(recorder.Body.String(), tt.wantResponse) {
				t.Errorf("response %q does not contain %q", recorder.Body.String(), tt.wantResponse)
			}
		})
	}
}
