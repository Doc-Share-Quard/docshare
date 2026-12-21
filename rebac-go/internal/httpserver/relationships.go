package httpserver

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"

	"docshare-guard/rebac-go/internal/rebac"
)

type RelationshipRepository interface {
	Add(ctx context.Context, tuple rebac.Tuple) error
	Delete(ctx context.Context, tuple rebac.Tuple) (bool, error)
}

type RelationshipHandler struct {
	repository RelationshipRepository
}

func NewRelationshipHandler(repository RelationshipRepository) *RelationshipHandler {
	return &RelationshipHandler{
		repository: repository,
	}
}

func (h *RelationshipHandler) Add(w http.ResponseWriter, r *http.Request) {
	tuple, ok := decodeRelationship(w, r)
	if !ok {
		return
	}

	if err := h.repository.Add(r.Context(), tuple); err != nil {
		if errors.Is(err, rebac.ErrInvalidHierarchy) {
			switch {
			case errors.Is(err, rebac.ErrHierarchyCycle):
				logHierarchyRejection(r.Context(), "add_parent", tuple.ObjectType, tuple.ObjectID, rebac.ReasonCycleDetected)
			case errors.Is(err, rebac.ErrHierarchyMaxDepth):
				logHierarchyRejection(r.Context(), "add_parent", tuple.ObjectType, tuple.ObjectID, rebac.ReasonMaxDepthExceeded)
			}
			http.Error(w, "invalid folder hierarchy", http.StatusConflict)
			return
		}
		http.Error(w, "could not add relationship", http.StatusServiceUnavailable)
		return
	}

	writeRelationshipResponse(w, http.StatusOK, map[string]string{
		"status": "ok",
	})
}

func (h *RelationshipHandler) Delete(w http.ResponseWriter, r *http.Request) {
	tuple, ok := decodeRelationship(w, r)
	if !ok {
		return
	}

	deleted, err := h.repository.Delete(r.Context(), tuple)
	if err != nil {
		http.Error(w, "could not delete relationship", http.StatusServiceUnavailable)
		return
	}

	status := "not_found"
	if deleted {
		status = "deleted"
	}

	writeRelationshipResponse(w, http.StatusOK, map[string]string{
		"status": status,
	})
}

func decodeRelationship(w http.ResponseWriter, r *http.Request) (rebac.Tuple, bool) {
	if r.Method != http.MethodPost && r.Method != http.MethodDelete {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return rebac.Tuple{}, false
	}

	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	defer r.Body.Close()

	decoder := json.NewDecoder(r.Body)
	decoder.DisallowUnknownFields()

	var tuple rebac.Tuple
	if err := decoder.Decode(&tuple); err != nil {
		http.Error(w, "invalid request body", http.StatusBadRequest)
		return rebac.Tuple{}, false
	}

	var extra any
	if err := decoder.Decode(&extra); !errors.Is(err, io.EOF) {
		http.Error(w, "request must contain exactly one JSON object", http.StatusBadRequest)
		return rebac.Tuple{}, false
	}

	if err := tuple.Validate(); err != nil {
		http.Error(w, "invalid relationship tuple", http.StatusBadRequest)
		return rebac.Tuple{}, false
	}

	return tuple, true
}

func writeRelationshipResponse(w http.ResponseWriter, statusCode int, body any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(statusCode)

	_ = json.NewEncoder(w).Encode(body)
}
