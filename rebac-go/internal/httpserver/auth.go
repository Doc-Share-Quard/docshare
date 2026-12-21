package httpserver

import (
	"crypto/subtle"
	"net/http"
)

const serviceTokenHeader = "X-Service-Token"

func serviceAuth(token string, next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		providedToken := r.Header.Get(serviceTokenHeader)

		if len(providedToken) != len(token) ||
			subtle.ConstantTimeCompare([]byte(providedToken), []byte(token)) != 1 {
			http.Error(w, "unauthorized", http.StatusUnauthorized)
			return
		}

		next.ServeHTTP(w, r)
	})
}
