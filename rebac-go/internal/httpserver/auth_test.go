package httpserver

import (
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestServiceAuth(t *testing.T) {
	const token = "test-secret-token"

	tests := []struct {
		name       string
		header     string
		wantStatus int
	}{
		{
			name:       "valid token",
			header:     token,
			wantStatus: http.StatusOK,
		},
		{
			name:       "invalid token",
			header:     "wrong-token",
			wantStatus: http.StatusUnauthorized,
		},
		{
			name:       "missing token",
			header:     "",
			wantStatus: http.StatusUnauthorized,
		},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			next := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
				w.WriteHeader(http.StatusOK)
			})

			handler := serviceAuth(token, next)

			req := httptest.NewRequest(http.MethodGet, "/v1/test", nil)
			if tt.header != "" {
				req.Header.Set(serviceTokenHeader, tt.header)
			}

			recorder := httptest.NewRecorder()
			handler.ServeHTTP(recorder, req)

			if recorder.Code != tt.wantStatus {
				t.Errorf("got status %d, want %d", recorder.Code, tt.wantStatus)
			}
		})
	}
}
