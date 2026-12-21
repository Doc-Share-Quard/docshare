package httpserver

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"docshare-guard/rebac-go/internal/rebac"
)

type advancedTestRepository struct {
	tuples map[string][]rebac.Tuple
	err    error
	calls  int
}

func newAdvancedTestRepository() *advancedTestRepository {
	return &advancedTestRepository{
		tuples: make(map[string][]rebac.Tuple),
	}
}

func advancedObjectKey(objectType rebac.ObjectType, objectID string) string {
	return string(objectType) + ":" + objectID
}

func (r *advancedTestRepository) FindByObject(
	_ context.Context,
	objectType rebac.ObjectType,
	objectID string,
) ([]rebac.Tuple, error) {
	r.calls++

	if r.err != nil {
		return nil, r.err
	}

	return r.tuples[advancedObjectKey(objectType, objectID)], nil
}

func (r *advancedTestRepository) add(tuple rebac.Tuple) {
	key := advancedObjectKey(tuple.ObjectType, tuple.ObjectID)
	r.tuples[key] = append(r.tuples[key], tuple)
}

type advancedTestEngine struct {
	result   rebac.CheckResult
	err      error
	calls    int
	lastUser string
}

func (e *advancedTestEngine) Check(
	_ context.Context,
	userID string,
	_ rebac.Permission,
	_ rebac.ObjectType,
	_ string,
) (rebac.CheckResult, error) {
	e.calls++
	e.lastUser = userID
	return e.result, e.err
}

const (
	advancedTestUserID     = "123e4567-e89b-12d3-a456-426614174000"
	advancedTestDocumentID = "550e8400-e29b-41d4-a716-446655440000"
	advancedTestFolderA    = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
	advancedTestFolderB    = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
	advancedTestFolderC    = "cccccccc-cccc-4ccc-8ccc-cccccccccccc"
)

func newAdvancedTestHandler(
	repository *advancedTestRepository,
	engine *advancedTestEngine,
) *AdvancedHandler {
	return NewAdvancedHandler(repository, engine)
}

func TestAdvancedBatchCheck(t *testing.T) {
	repository := newAdvancedTestRepository()
	engine := &advancedTestEngine{
		result: rebac.CheckResult{
			Allowed: true,
			Reason:  "DIRECT_VIEWER",
		},
	}
	handler := newAdvancedTestHandler(repository, engine)

	body := `{
		"subject":"user:` + advancedTestUserID + `",
		"permission":"read",
		"objects":[
			"document:` + advancedTestDocumentID + `",
			"folder:` + advancedTestFolderA + `"
		]
	}`

	request := httptest.NewRequest(
		http.MethodPost,
		"/v1/check/batch",
		strings.NewReader(body),
	)
	recorder := httptest.NewRecorder()

	handler.BatchCheck(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, body = %s", recorder.Code, recorder.Body.String())
	}

	var response BatchCheckResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}

	if len(response.Results) != 2 {
		t.Fatalf("results count = %d, want 2", len(response.Results))
	}

	if engine.calls != 2 {
		t.Fatalf("engine calls = %d, want 2", engine.calls)
	}

	if engine.lastUser != advancedTestUserID {
		t.Fatalf("user ID = %q", engine.lastUser)
	}
}

func TestAdvancedBatchRejectsInvalidRequests(t *testing.T) {
	tests := []struct {
		name string
		body string
	}{
		{
			name: "invalid subject",
			body: `{"subject":"group:` + advancedTestUserID + `","permission":"read","objects":["document:` + advancedTestDocumentID + `"]}`,
		},
		{
			name: "invalid permission",
			body: `{"subject":"user:` + advancedTestUserID + `","permission":"delete","objects":["document:` + advancedTestDocumentID + `"]}`,
		},
		{
			name: "empty objects",
			body: `{"subject":"user:` + advancedTestUserID + `","permission":"read","objects":[]}`,
		},
		{
			name: "invalid object",
			body: `{"subject":"user:` + advancedTestUserID + `","permission":"read","objects":["unknown:` + advancedTestDocumentID + `"]}`,
		},
		{
			name: "duplicate object",
			body: `{"subject":"user:` + advancedTestUserID + `","permission":"read","objects":["document:` + advancedTestDocumentID + `","document:` + advancedTestDocumentID + `"]}`,
		},
		{
			name: "unknown field",
			body: `{"subject":"user:` + advancedTestUserID + `","permission":"read","objects":["document:` + advancedTestDocumentID + `"],"extra":true}`,
		},
		{
			name: "trailing JSON",
			body: `{"subject":"user:` + advancedTestUserID + `","permission":"read","objects":["document:` + advancedTestDocumentID + `"]} {}`,
		},
		{
			name: "invalid UUID",
			body: `{"subject":"user:not-a-uuid","permission":"read","objects":["document:` + advancedTestDocumentID + `"]}`,
		},
	}

	for _, test := range tests {
		t.Run(test.name, func(t *testing.T) {
			engine := &advancedTestEngine{}
			handler := newAdvancedTestHandler(
				newAdvancedTestRepository(),
				engine,
			)

			request := httptest.NewRequest(
				http.MethodPost,
				"/v1/check/batch",
				strings.NewReader(test.body),
			)
			recorder := httptest.NewRecorder()

			handler.BatchCheck(recorder, request)

			if recorder.Code != http.StatusBadRequest {
				t.Fatalf(
					"status = %d, want %d; body = %s",
					recorder.Code,
					http.StatusBadRequest,
					recorder.Body.String(),
				)
			}

			if engine.calls != 0 {
				t.Fatalf("engine called %d times for invalid request", engine.calls)
			}
		})
	}
}

func TestAdvancedBatchEngineError(t *testing.T) {
	engine := &advancedTestEngine{
		err: errors.New("database unavailable"),
	}
	handler := newAdvancedTestHandler(newAdvancedTestRepository(), engine)

	body := `{
		"subject":"user:` + advancedTestUserID + `",
		"permission":"read",
		"objects":["document:` + advancedTestDocumentID + `"]
	}`

	request := httptest.NewRequest(
		http.MethodPost,
		"/v1/check/batch",
		strings.NewReader(body),
	)
	recorder := httptest.NewRecorder()

	handler.BatchCheck(recorder, request)

	if recorder.Code != http.StatusServiceUnavailable {
		t.Fatalf("status = %d, want 503", recorder.Code)
	}
}

func TestAdvancedSchema(t *testing.T) {
	handler := newAdvancedTestHandler(
		newAdvancedTestRepository(),
		&advancedTestEngine{},
	)

	request := httptest.NewRequest(http.MethodGet, "/v1/schema", nil)
	recorder := httptest.NewRecorder()

	handler.Schema(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d", recorder.Code)
	}

	var response SchemaResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode schema: %v", err)
	}

	if response.Version != modelVersion {
		t.Fatalf("version = %q", response.Version)
	}
	if response.MaxDepth != rebac.MaxTraversalDepth {
		t.Fatalf("max depth = %d", response.MaxDepth)
	}
	if len(response.Relations) != 5 {
		t.Fatalf("relations = %d, want 5", len(response.Relations))
	}
}

func TestEffectiveAccessDirectAndInherited(t *testing.T) {
	repository := newAdvancedTestRepository()

	repository.add(rebac.Tuple{
		ObjectType:  rebac.ObjectTypeDocument,
		ObjectID:    advancedTestDocumentID,
		Relation:    rebac.RelationParent,
		SubjectType: rebac.SubjectTypeFolder,
		SubjectID:   advancedTestFolderA,
	})
	repository.add(rebac.Tuple{
		ObjectType:  rebac.ObjectTypeDocument,
		ObjectID:    advancedTestDocumentID,
		Relation:    rebac.RelationViewer,
		SubjectType: rebac.SubjectTypeUser,
		SubjectID:   advancedTestUserID,
	})
	repository.add(rebac.Tuple{
		ObjectType:  rebac.ObjectTypeFolder,
		ObjectID:    advancedTestFolderA,
		Relation:    rebac.RelationEditor,
		SubjectType: rebac.SubjectTypeUser,
		SubjectID:   advancedTestUserID,
	})

	handler := newAdvancedTestHandler(repository, &advancedTestEngine{})

	request := httptest.NewRequest(
		http.MethodGet,
		"/v1/objects/document/"+advancedTestDocumentID+"/effective-access",
		nil,
	)
	request.SetPathValue("type", "document")
	request.SetPathValue("id", advancedTestDocumentID)

	recorder := httptest.NewRecorder()
	handler.EffectiveAccess(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, body = %s", recorder.Code, recorder.Body.String())
	}

	var response EffectiveAccessResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}

	if len(response.Direct) != 1 {
		t.Fatalf("direct count = %d, want 1", len(response.Direct))
	}
	if len(response.Inherited) != 1 {
		t.Fatalf("inherited count = %d, want 1", len(response.Inherited))
	}
	if !response.Inherited[0].Inherited {
		t.Fatal("inherited relationship has Inherited=false")
	}
	if response.Inherited[0].Source != "folder:"+advancedTestFolderA {
		t.Fatalf("unexpected inherited source: %s", response.Inherited[0].Source)
	}
}

func TestEffectiveAccessMultipleParentLevels(t *testing.T) {
	repository := newAdvancedTestRepository()

	repository.add(rebac.Tuple{
		ObjectType:  rebac.ObjectTypeDocument,
		ObjectID:    advancedTestDocumentID,
		Relation:    rebac.RelationParent,
		SubjectType: rebac.SubjectTypeFolder,
		SubjectID:   advancedTestFolderA,
	})
	repository.add(rebac.Tuple{
		ObjectType:  rebac.ObjectTypeFolder,
		ObjectID:    advancedTestFolderA,
		Relation:    rebac.RelationParent,
		SubjectType: rebac.SubjectTypeFolder,
		SubjectID:   advancedTestFolderB,
	})
	repository.add(rebac.Tuple{
		ObjectType:  rebac.ObjectTypeFolder,
		ObjectID:    advancedTestFolderB,
		Relation:    rebac.RelationParent,
		SubjectType: rebac.SubjectTypeFolder,
		SubjectID:   advancedTestFolderC,
	})
	repository.add(rebac.Tuple{
		ObjectType:  rebac.ObjectTypeFolder,
		ObjectID:    advancedTestFolderC,
		Relation:    rebac.RelationViewer,
		SubjectType: rebac.SubjectTypeUser,
		SubjectID:   advancedTestUserID,
	})

	handler := newAdvancedTestHandler(repository, &advancedTestEngine{})

	request := httptest.NewRequest(
		http.MethodGet,
		"/v1/objects/document/"+advancedTestDocumentID+"/effective-access",
		nil,
	)
	request.SetPathValue("type", "document")
	request.SetPathValue("id", advancedTestDocumentID)

	recorder := httptest.NewRecorder()
	handler.EffectiveAccess(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, body = %s", recorder.Code, recorder.Body.String())
	}

	var response EffectiveAccessResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}

	if len(response.Inherited) != 1 {
		t.Fatalf("inherited count = %d, want 1", len(response.Inherited))
	}
	if response.Inherited[0].Source != "folder:"+advancedTestFolderC {
		t.Fatalf("source = %q", response.Inherited[0].Source)
	}
}

func TestEffectiveAccessSharedAncestorIsNotCycle(t *testing.T) {
	repository := newAdvancedTestRepository()

	// The document points to two folders. Both folders point to
	// the same ancestor. Reaching that ancestor twice is not a cycle.
	repository.add(rebac.Tuple{
		ObjectType:  rebac.ObjectTypeDocument,
		ObjectID:    advancedTestDocumentID,
		Relation:    rebac.RelationParent,
		SubjectType: rebac.SubjectTypeFolder,
		SubjectID:   advancedTestFolderA,
	})
	repository.add(rebac.Tuple{
		ObjectType:  rebac.ObjectTypeDocument,
		ObjectID:    advancedTestDocumentID,
		Relation:    rebac.RelationParent,
		SubjectType: rebac.SubjectTypeFolder,
		SubjectID:   advancedTestFolderB,
	})
	repository.add(rebac.Tuple{
		ObjectType:  rebac.ObjectTypeFolder,
		ObjectID:    advancedTestFolderA,
		Relation:    rebac.RelationParent,
		SubjectType: rebac.SubjectTypeFolder,
		SubjectID:   advancedTestFolderC,
	})
	repository.add(rebac.Tuple{
		ObjectType:  rebac.ObjectTypeFolder,
		ObjectID:    advancedTestFolderB,
		Relation:    rebac.RelationParent,
		SubjectType: rebac.SubjectTypeFolder,
		SubjectID:   advancedTestFolderC,
	})
	repository.add(rebac.Tuple{
		ObjectType:  rebac.ObjectTypeFolder,
		ObjectID:    advancedTestFolderC,
		Relation:    rebac.RelationViewer,
		SubjectType: rebac.SubjectTypeUser,
		SubjectID:   advancedTestUserID,
	})

	handler := newAdvancedTestHandler(repository, &advancedTestEngine{})

	request := httptest.NewRequest(
		http.MethodGet,
		"/v1/objects/document/"+advancedTestDocumentID+"/effective-access",
		nil,
	)
	request.SetPathValue("type", "document")
	request.SetPathValue("id", advancedTestDocumentID)

	recorder := httptest.NewRecorder()
	handler.EffectiveAccess(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("shared ancestor incorrectly rejected: status=%d body=%s",
			recorder.Code, recorder.Body.String())
	}

	var response EffectiveAccessResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}

	if len(response.Inherited) != 1 {
		t.Fatalf("inherited count = %d, want one unique inherited grant", len(response.Inherited))
	}
}

func TestEffectiveAccessCycleDetected(t *testing.T) {
	repository := newAdvancedTestRepository()

	repository.add(rebac.Tuple{
		ObjectType:  rebac.ObjectTypeDocument,
		ObjectID:    advancedTestDocumentID,
		Relation:    rebac.RelationParent,
		SubjectType: rebac.SubjectTypeFolder,
		SubjectID:   advancedTestFolderA,
	})
	repository.add(rebac.Tuple{
		ObjectType:  rebac.ObjectTypeFolder,
		ObjectID:    advancedTestFolderA,
		Relation:    rebac.RelationParent,
		SubjectType: rebac.SubjectTypeFolder,
		SubjectID:   advancedTestFolderB,
	})
	repository.add(rebac.Tuple{
		ObjectType:  rebac.ObjectTypeFolder,
		ObjectID:    advancedTestFolderB,
		Relation:    rebac.RelationParent,
		SubjectType: rebac.SubjectTypeFolder,
		SubjectID:   advancedTestFolderA,
	})

	handler := newAdvancedTestHandler(repository, &advancedTestEngine{})

	request := httptest.NewRequest(
		http.MethodGet,
		"/v1/objects/document/"+advancedTestDocumentID+"/effective-access",
		nil,
	)
	request.SetPathValue("type", "document")
	request.SetPathValue("id", advancedTestDocumentID)

	recorder := httptest.NewRecorder()
	handler.EffectiveAccess(recorder, request)

	if recorder.Code != http.StatusConflict {
		t.Fatalf("status = %d, want 409", recorder.Code)
	}

	var response EffectiveAccessError
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode error: %v", err)
	}
	if response.Reason != "CYCLE_DETECTED" {
		t.Fatalf("reason = %q", response.Reason)
	}
}

func TestEffectiveAccessMaximumDepth(t *testing.T) {
	repository := newAdvancedTestRepository()

	currentID := advancedTestDocumentID
	currentType := rebac.ObjectTypeDocument

	for i := 0; i < rebac.MaxTraversalDepth+1; i++ {
		nextID := fmt.Sprintf("dddddddd-dddd-4ddd-8ddd-%012x", i+1)

		repository.add(rebac.Tuple{
			ObjectType:  currentType,
			ObjectID:    currentID,
			Relation:    rebac.RelationParent,
			SubjectType: rebac.SubjectTypeFolder,
			SubjectID:   nextID,
		})

		currentID = nextID
		currentType = rebac.ObjectTypeFolder
	}

	handler := newAdvancedTestHandler(repository, &advancedTestEngine{})

	request := httptest.NewRequest(
		http.MethodGet,
		"/v1/objects/document/"+advancedTestDocumentID+"/effective-access",
		nil,
	)
	request.SetPathValue("type", "document")
	request.SetPathValue("id", advancedTestDocumentID)

	recorder := httptest.NewRecorder()
	handler.EffectiveAccess(recorder, request)

	if recorder.Code != http.StatusConflict {
		t.Fatalf("status = %d, want 409; body=%s", recorder.Code, recorder.Body.String())
	}

	var response EffectiveAccessError
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode error: %v", err)
	}
	if response.Reason != "MAX_DEPTH_EXCEEDED" {
		t.Fatalf("reason = %q", response.Reason)
	}
}

func TestEffectiveAccessRepositoryError(t *testing.T) {
	repository := newAdvancedTestRepository()
	repository.err = errors.New("database unavailable")

	handler := newAdvancedTestHandler(repository, &advancedTestEngine{})

	request := httptest.NewRequest(
		http.MethodGet,
		"/v1/objects/document/"+advancedTestDocumentID+"/effective-access",
		nil,
	)
	request.SetPathValue("type", "document")
	request.SetPathValue("id", advancedTestDocumentID)

	recorder := httptest.NewRecorder()
	handler.EffectiveAccess(recorder, request)

	if recorder.Code != http.StatusServiceUnavailable {
		t.Fatalf("status = %d, want 503", recorder.Code)
	}

	var response EffectiveAccessError
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode error: %v", err)
	}
	if response.Reason != "RELATIONSHIP_STORE_UNAVAILABLE" {
		t.Fatalf("reason = %q", response.Reason)
	}
}

func TestEffectiveAccessInvalidPath(t *testing.T) {
	handler := newAdvancedTestHandler(
		newAdvancedTestRepository(),
		&advancedTestEngine{},
	)

	request := httptest.NewRequest(http.MethodGet, "/v1/objects/unknown/id/effective-access", nil)
	request.SetPathValue("type", "unknown")
	request.SetPathValue("id", "invalid")

	recorder := httptest.NewRecorder()
	handler.EffectiveAccess(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
}
