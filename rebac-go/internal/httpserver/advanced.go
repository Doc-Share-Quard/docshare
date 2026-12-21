package httpserver

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"strings"

	"docshare-guard/rebac-go/internal/rebac"
)

const (
	maxBatchSize = 100
	modelVersion = "1.0"
)

var (
	errEffectiveCycle    = errors.New(rebac.ReasonCycleDetected)
	errEffectiveMaxDepth = errors.New(rebac.ReasonMaxDepthExceeded)
)

type AdvancedRepository interface {
	FindByObject(
		ctx context.Context,
		objectType rebac.ObjectType,
		objectID string,
	) ([]rebac.Tuple, error)
}

type AdvancedEngine interface {
	Check(
		ctx context.Context,
		userID string,
		permission rebac.Permission,
		objectType rebac.ObjectType,
		objectID string,
	) (rebac.CheckResult, error)
}

type AdvancedHandler struct {
	repository AdvancedRepository
	engine     AdvancedEngine
}

func NewAdvancedHandler(
	repository AdvancedRepository,
	engine AdvancedEngine,
) *AdvancedHandler {
	return &AdvancedHandler{
		repository: repository,
		engine:     engine,
	}
}

type BatchCheckRequest struct {
	Subject    string   `json:"subject"`
	Permission string   `json:"permission"`
	Objects    []string `json:"objects"`
}

type BatchCheckItem struct {
	Object  string   `json:"object"`
	Allowed bool     `json:"allowed"`
	Reason  string   `json:"reason"`
	Trace   []string `json:"trace,omitempty"`
}

type BatchCheckResponse struct {
	Results []BatchCheckItem `json:"results"`
}

func (h *AdvancedHandler) BatchCheck(
	w http.ResponseWriter,
	r *http.Request,
) {
	var request BatchCheckRequest
	if !decodeAdvancedJSON(w, r, &request) {
		return
	}

	subjectType, userID, err := parseTypedIdentifier(request.Subject)
	if err != nil || subjectType != "user" {
		http.Error(w, "subject must be user:<uuid>", http.StatusBadRequest)
		return
	}

	permission := rebac.Permission(request.Permission)
	if !validPermission(permission) {
		http.Error(w, "invalid permission", http.StatusBadRequest)
		return
	}

	if len(request.Objects) == 0 || len(request.Objects) > maxBatchSize {
		http.Error(
			w,
			fmt.Sprintf("objects must contain between 1 and %d items", maxBatchSize),
			http.StatusBadRequest,
		)
		return
	}

	type parsedObject struct {
		value string
		typ   rebac.ObjectType
		id    string
	}

	parsedObjects := make([]parsedObject, 0, len(request.Objects))
	seen := make(map[string]struct{}, len(request.Objects))

	// Validate the entire batch before executing any permission check.
	for _, object := range request.Objects {
		objectType, objectID, err := parseTypedIdentifier(object)
		if err != nil ||
			(objectType != string(rebac.ObjectTypeDocument) &&
				objectType != string(rebac.ObjectTypeFolder)) {
			http.Error(
				w,
				"each object must be document:<uuid> or folder:<uuid>",
				http.StatusBadRequest,
			)
			return
		}

		if _, exists := seen[object]; exists {
			http.Error(w, "duplicate object in batch", http.StatusBadRequest)
			return
		}
		seen[object] = struct{}{}

		parsedObjects = append(parsedObjects, parsedObject{
			value: object,
			typ:   rebac.ObjectType(objectType),
			id:    objectID,
		})
	}

	response := BatchCheckResponse{
		Results: make([]BatchCheckItem, 0, len(parsedObjects)),
	}

	for _, object := range parsedObjects {
		if err := r.Context().Err(); err != nil {
			http.Error(w, "request canceled", http.StatusServiceUnavailable)
			return
		}
		result, err := h.engine.Check(
			r.Context(),
			userID,
			permission,
			object.typ,
			object.id,
		)
		if err != nil {
			http.Error(
				w,
				"permission check failed",
				http.StatusServiceUnavailable,
			)
			return
		}

		logHierarchyRejection(r.Context(), "check_batch", object.typ, object.id, result.Reason)
		response.Results = append(response.Results, BatchCheckItem{
			Object:  object.value,
			Allowed: result.Allowed,
			Reason:  result.Reason,
			Trace:   result.Trace,
		})
	}

	writeRelationshipResponse(w, http.StatusOK, response)
}

type EffectiveRelationship struct {
	Relationship rebac.Tuple `json:"relationship"`
	Source       string      `json:"source"`
	Inherited    bool        `json:"inherited"`
}

type EffectiveAccessResponse struct {
	Object    string                  `json:"object"`
	Direct    []EffectiveRelationship `json:"direct"`
	Inherited []EffectiveRelationship `json:"inherited"`
}

type EffectiveAccessError struct {
	Error  string `json:"error"`
	Reason string `json:"reason"`
}

func (h *AdvancedHandler) EffectiveAccess(
	w http.ResponseWriter,
	r *http.Request,
) {
	objectType, objectID, err := parseObjectPath(
		r.PathValue("type"),
		r.PathValue("id"),
	)
	if err != nil {
		http.Error(w, "invalid object identifier", http.StatusBadRequest)
		return
	}

	response := EffectiveAccessResponse{
		Object:    string(objectType) + ":" + objectID,
		Direct:    make([]EffectiveRelationship, 0),
		Inherited: make([]EffectiveRelationship, 0),
	}

	// path contains only nodes on the current DFS path. A shared ancestor
	// reached through another branch is valid, not a cycle.
	path := make(map[string]struct{})
	collected := make(map[rebac.Tuple]struct{})

	var walk func(
		currentType rebac.ObjectType,
		currentID string,
		depth int,
	) error

	walk = func(
		currentType rebac.ObjectType,
		currentID string,
		depth int,
	) error {
		if err := r.Context().Err(); err != nil {
			return err
		}

		if depth > rebac.MaxTraversalDepth {
			return errEffectiveMaxDepth
		}

		key := string(currentType) + ":" + currentID
		if _, exists := path[key]; exists {
			return errEffectiveCycle
		}

		path[key] = struct{}{}
		defer delete(path, key)

		tuples, err := h.repository.FindByObject(
			r.Context(),
			currentType,
			currentID,
		)
		if err != nil {
			return fmt.Errorf("find relationships for %s: %w", key, err)
		}

		// Collect direct grants at this node.
		for _, tuple := range tuples {
			if tuple.Relation == rebac.RelationParent {
				continue
			}
			if _, exists := collected[tuple]; exists {
				continue
			}
			collected[tuple] = struct{}{}

			item := EffectiveRelationship{
				Relationship: tuple,
				Source:       key,
				Inherited:    depth > 0,
			}

			if depth == 0 {
				response.Direct = append(response.Direct, item)
			} else {
				response.Inherited = append(response.Inherited, item)
			}
		}

		// Follow every parent folder.
		for _, tuple := range tuples {
			if tuple.Relation != rebac.RelationParent {
				continue
			}
			if tuple.SubjectType != rebac.SubjectTypeFolder {
				continue
			}

			if err := walk(
				rebac.ObjectTypeFolder,
				tuple.SubjectID,
				depth+1,
			); err != nil {
				return err
			}
		}

		return nil
	}

	if err := walk(objectType, objectID, 0); err != nil {
		switch {
		case errors.Is(err, errEffectiveCycle):
			logHierarchyRejection(r.Context(), "effective_access", objectType, objectID, rebac.ReasonCycleDetected)
			writeRelationshipResponse(w, http.StatusConflict, EffectiveAccessError{
				Error:  "effective access traversal failed",
				Reason: rebac.ReasonCycleDetected,
			})
		case errors.Is(err, errEffectiveMaxDepth):
			logHierarchyRejection(r.Context(), "effective_access", objectType, objectID, rebac.ReasonMaxDepthExceeded)
			writeRelationshipResponse(w, http.StatusConflict, EffectiveAccessError{
				Error:  "effective access traversal failed",
				Reason: rebac.ReasonMaxDepthExceeded,
			})
		default:
			writeRelationshipResponse(w, http.StatusServiceUnavailable, EffectiveAccessError{
				Error:  "could not calculate effective access",
				Reason: "RELATIONSHIP_STORE_UNAVAILABLE",
			})
		}
		return
	}

	writeRelationshipResponse(w, http.StatusOK, response)
}

type SchemaResponse struct {
	Version      string           `json:"version"`
	ObjectTypes  []string         `json:"object_types"`
	SubjectTypes []string         `json:"subject_types"`
	Relations    []SchemaRelation `json:"relations"`
	Permissions  []string         `json:"permissions"`
	MaxDepth     int              `json:"max_traversal_depth"`
}

type SchemaRelation struct {
	Name         string   `json:"name"`
	ObjectTypes  []string `json:"object_types"`
	SubjectTypes []string `json:"subject_types"`
}

func (h *AdvancedHandler) Schema(
	w http.ResponseWriter,
	_ *http.Request,
) {
	response := SchemaResponse{
		Version: modelVersion,
		ObjectTypes: []string{
			"folder",
			"document",
			"group",
		},
		SubjectTypes: []string{
			"user",
			"group",
			"folder",
		},
		Relations: []SchemaRelation{
			{
				Name:         "owner",
				ObjectTypes:  []string{"folder", "document"},
				SubjectTypes: []string{"user"},
			},
			{
				Name:         "editor",
				ObjectTypes:  []string{"folder", "document"},
				SubjectTypes: []string{"user", "group"},
			},
			{
				Name:         "viewer",
				ObjectTypes:  []string{"folder", "document"},
				SubjectTypes: []string{"user", "group"},
			},
			{
				Name:         "member",
				ObjectTypes:  []string{"group"},
				SubjectTypes: []string{"user"},
			},
			{
				Name:         "parent",
				ObjectTypes:  []string{"folder", "document"},
				SubjectTypes: []string{"folder"},
			},
		},
		Permissions: []string{
			"read",
			"edit",
			"manage",
		},
		MaxDepth: rebac.MaxTraversalDepth,
	}

	writeRelationshipResponse(w, http.StatusOK, response)
}

func decodeAdvancedJSON(
	w http.ResponseWriter,
	r *http.Request,
	target any,
) bool {
	if r.Method != http.MethodPost {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return false
	}

	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	defer r.Body.Close()

	decoder := json.NewDecoder(r.Body)
	decoder.DisallowUnknownFields()

	if err := decoder.Decode(target); err != nil {
		http.Error(w, "invalid request body", http.StatusBadRequest)
		return false
	}

	var extra any
	if err := decoder.Decode(&extra); !errors.Is(err, io.EOF) {
		http.Error(
			w,
			"request must contain exactly one JSON object",
			http.StatusBadRequest,
		)
		return false
	}

	return true
}

func parseTypedIdentifier(value string) (string, string, error) {
	parts := strings.SplitN(value, ":", 2)
	if len(parts) != 2 || parts[0] == "" || parts[1] == "" {
		return "", "", errors.New("invalid typed identifier")
	}

	if !validUUID(parts[1]) {
		return "", "", errors.New("invalid UUID")
	}

	return parts[0], parts[1], nil
}

func parseObjectPath(
	typeValue string,
	id string,
) (rebac.ObjectType, string, error) {
	objectType := rebac.ObjectType(typeValue)

	if objectType != rebac.ObjectTypeFolder &&
		objectType != rebac.ObjectTypeDocument {
		return "", "", errors.New("unsupported object type")
	}

	if !validUUID(id) {
		return "", "", errors.New("invalid object ID")
	}

	return objectType, id, nil
}

func validPermission(permission rebac.Permission) bool {
	return permission == rebac.PermissionRead ||
		permission == rebac.PermissionEdit ||
		permission == rebac.PermissionManage
}

func validUUID(value string) bool {
	if len(value) != 36 {
		return false
	}

	for i, char := range value {
		switch i {
		case 8, 13, 18, 23:
			if char != '-' {
				return false
			}
		default:
			if !((char >= '0' && char <= '9') ||
				(char >= 'a' && char <= 'f') ||
				(char >= 'A' && char <= 'F')) {
				return false
			}
		}
	}

	return true
}
