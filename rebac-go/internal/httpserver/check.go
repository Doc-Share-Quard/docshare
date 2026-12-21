package httpserver

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"strings"

	"docshare-guard/rebac-go/internal/rebac"
)

// CheckEngine описывает минимальный интерфейс движка,
// необходимый HTTP-обработчику проверки доступа.
type CheckEngine interface {
	Check(
		ctx context.Context,
		userID string,
		permission rebac.Permission,
		objectType rebac.ObjectType,
		objectID string,
	) (rebac.CheckResult, error)
}

type CheckHandler struct {
	engine CheckEngine
}

func NewCheckHandler(engine CheckEngine) *CheckHandler {
	return &CheckHandler{engine: engine}
}

type checkRequest struct {
	Subject    string `json:"subject"`
	Permission string `json:"permission"`
	Object     string `json:"object"`
}

func (h *CheckHandler) Check(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}

	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	defer r.Body.Close()

	decoder := json.NewDecoder(r.Body)
	decoder.DisallowUnknownFields()

	var request checkRequest
	if err := decoder.Decode(&request); err != nil {
		http.Error(w, "invalid JSON body", http.StatusBadRequest)
		return
	}

	var extra any
	if err := decoder.Decode(&extra); !errors.Is(err, io.EOF) {
		http.Error(w, "request must contain a single JSON object", http.StatusBadRequest)
		return
	}

	subjectType, subjectID, ok := parseTypedID(request.Subject)
	if !ok || subjectType != string(rebac.SubjectTypeUser) {
		http.Error(w, "subject must have format user:UUID", http.StatusBadRequest)
		return
	}

	objectTypeValue, objectID, ok := parseTypedID(request.Object)
	if !ok {
		http.Error(w, "object must have format type:UUID", http.StatusBadRequest)
		return
	}

	objectType := rebac.ObjectType(objectTypeValue)
	if objectType != rebac.ObjectTypeFolder &&
		objectType != rebac.ObjectTypeDocument {
		http.Error(w, "object type must be folder or document", http.StatusBadRequest)
		return
	}

	permission := rebac.Permission(request.Permission)
	if permission != rebac.PermissionRead &&
		permission != rebac.PermissionEdit &&
		permission != rebac.PermissionManage {
		http.Error(w, "invalid permission", http.StatusBadRequest)
		return
	}

	result, err := h.engine.Check(
		r.Context(),
		subjectID,
		permission,
		objectType,
		objectID,
	)
	if err != nil {
		http.Error(w, "could not check permissions", http.StatusServiceUnavailable)
		return
	}

	logHierarchyRejection(r.Context(), "check", objectType, objectID, result.Reason)
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(http.StatusOK)
	_ = json.NewEncoder(w).Encode(result)
}

func parseTypedID(value string) (string, string, bool) {
	parts := strings.SplitN(value, ":", 2)
	if len(parts) != 2 || parts[0] == "" || parts[1] == "" {
		return "", "", false
	}

	if !validUUID(parts[1]) {
		return "", "", false
	}
	return parts[0], parts[1], true
}
