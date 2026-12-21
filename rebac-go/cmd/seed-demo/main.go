package main

import (
	"bytes"
	"context"
	"database/sql"
	_ "embed"
	"encoding/json"
	"fmt"
	"log"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"time"

	"docshare-guard/rebac-go/internal/database"
	"docshare-guard/rebac-go/internal/rebac"
	"golang.org/x/crypto/bcrypt"
)

const (
	ownerID    = "d0000000-0000-4000-8000-000000000001"
	readerID   = "d0000000-0000-4000-8000-000000000002"
	groupID    = "d0000000-0000-4000-8000-000000000003"
	ownerRoot  = "d0000000-0000-4000-8000-000000000004"
	readerRoot = "d0000000-0000-4000-8000-000000000005"
	folderID   = "d0000000-0000-4000-8000-000000000006"
	documentID = "d0000000-0000-4000-8000-000000000007"
	storageKey = "d0000000-0000-4000-8000-000000000008"
)

//go:embed welcome.pdf
var document []byte

func main() {
	ctx, cancel := context.WithTimeout(context.Background(), 45*time.Second)
	defer cancel()
	if err := seed(ctx); err != nil {
		log.Fatal(err)
	}
	fmt.Println("Demo ready: demo-owner, demo-reader, Demo editors, Shared demo/welcome.pdf")
	fmt.Println("Verified: inherited group edit on welcome.pdf and no read access to the owner's private root")
}

func seed(ctx context.Context) error {
	if os.Getenv("POSTGRES_DB") != "docshare_demo" {
		return fmt.Errorf("demo seed requires POSTGRES_DB=docshare_demo")
	}
	ownerPassword, readerPassword := os.Getenv("DEMO_OWNER_PASSWORD"), os.Getenv("DEMO_READER_PASSWORD")
	if len(ownerPassword) < 12 || len(readerPassword) < 12 || ownerPassword == readerPassword ||
		len(ownerPassword) > 72 || len(readerPassword) > 72 {
		return fmt.Errorf("set distinct demo passwords between 12 and 72 bytes")
	}
	ownerHash, err := bcrypt.GenerateFromPassword([]byte(ownerPassword), bcrypt.DefaultCost)
	if err != nil {
		return fmt.Errorf("hash owner demo password: %w", err)
	}
	readerHash, err := bcrypt.GenerateFromPassword([]byte(readerPassword), bcrypt.DefaultCost)
	if err != nil {
		return fmt.Errorf("hash reader demo password: %w", err)
	}
	dsn := url.URL{
		Scheme:   "postgres",
		User:     url.UserPassword("docshare_app", os.Getenv("APP_DB_PASSWORD")),
		Host:     net.JoinHostPort("postgres", "5432"),
		Path:     "/docshare_demo",
		RawQuery: "sslmode=disable",
	}
	db, err := database.Open(dsn.String())
	if err != nil {
		return err
	}
	defer db.Close()
	tx, err := db.BeginTx(ctx, nil)
	if err != nil {
		return fmt.Errorf("connect to demo database: %w", err)
	}
	defer tx.Rollback()

	if err := seedApplication(ctx, tx, string(ownerHash), string(readerHash)); err != nil {
		return fmt.Errorf("seed application data: %w", err)
	}
	if err := saveDemoFile(); err != nil {
		return fmt.Errorf("seed file volume: %w", err)
	}
	if err := seedRelationships(ctx); err != nil {
		return err
	}
	return tx.Commit()
}

func seedApplication(ctx context.Context, tx *sql.Tx, ownerHash, readerHash string) error {
	if _, err := tx.ExecContext(ctx, `
		INSERT INTO app.users (id, username, display_name, password_hash)
		VALUES ($1, 'demo-owner', 'Demo Owner', $2), ($3, 'demo-reader', 'Demo Reader', $4)
		ON CONFLICT (id) DO NOTHING`, ownerID, ownerHash, readerID, readerHash); err != nil {
		return err
	}
	if _, err := tx.ExecContext(ctx, `
		INSERT INTO app.groups (id, name, created_by)
		VALUES ($1, 'Demo editors', $2)
		ON CONFLICT (id) DO NOTHING`, groupID, ownerID); err != nil {
		return err
	}
	if _, err := tx.ExecContext(ctx, `
		INSERT INTO app.storage_objects (id, object_type, name, created_by, parent_folder_id, is_personal_root)
		VALUES ($1, 'FOLDER', 'Owner home', $2, NULL, TRUE),
		       ($3, 'FOLDER', 'Reader home', $4, NULL, TRUE),
		       ($5, 'FOLDER', 'Shared demo', $2, $1, FALSE)
		ON CONFLICT (id) DO NOTHING`, ownerRoot, ownerID, readerRoot, readerID, folderID); err != nil {
		return err
	}
	_, err := tx.ExecContext(ctx, `
		INSERT INTO app.storage_objects
		(id, object_type, name, original_filename, content_type, byte_size, storage_key, created_by, parent_folder_id)
		VALUES ($1, 'DOCUMENT', 'welcome.pdf', 'welcome.pdf', 'application/pdf', $2, $3, $4, $5)
		ON CONFLICT (id) DO NOTHING`, documentID, len(document), storageKey, ownerID, folderID)
	return err
}

func saveDemoFile() error {
	const dir = "/var/lib/docshare/files"
	path := filepath.Join(dir, storageKey)
	file, err := os.OpenFile(path, os.O_WRONLY|os.O_CREATE|os.O_EXCL, 0644)
	if os.IsExist(err) {
		current, err := os.ReadFile(path)
		if err != nil {
			return err
		}
		if !bytes.Equal(current, document) {
			return fmt.Errorf("existing demo file differs from fixture")
		}
		return nil
	}
	if err != nil {
		return err
	}
	_, writeErr := file.Write(document)
	closeErr := file.Close()
	if writeErr != nil || closeErr != nil {
		_ = os.Remove(path)
		if writeErr != nil {
			return writeErr
		}
		return closeErr
	}
	return nil
}

func seedRelationships(ctx context.Context) error {
	client := &http.Client{Timeout: 4 * time.Second}
	tuples := []rebac.Tuple{
		{ObjectType: "folder", ObjectID: ownerRoot, Relation: "owner", SubjectType: "user", SubjectID: ownerID},
		{ObjectType: "folder", ObjectID: readerRoot, Relation: "owner", SubjectType: "user", SubjectID: readerID},
		{ObjectType: "folder", ObjectID: folderID, Relation: "parent", SubjectType: "folder", SubjectID: ownerRoot},
		{ObjectType: "folder", ObjectID: folderID, Relation: "owner", SubjectType: "user", SubjectID: ownerID},
		{ObjectType: "document", ObjectID: documentID, Relation: "parent", SubjectType: "folder", SubjectID: folderID},
		{ObjectType: "document", ObjectID: documentID, Relation: "owner", SubjectType: "user", SubjectID: ownerID},
		{ObjectType: "group", ObjectID: groupID, Relation: "member", SubjectType: "user", SubjectID: readerID},
		{ObjectType: "folder", ObjectID: folderID, Relation: "editor", SubjectType: "group", SubjectID: groupID},
	}
	for _, tuple := range tuples {
		var result struct{ Status string }
		if err := post(ctx, client, "/v1/relationships", tuple, &result); err != nil {
			return fmt.Errorf("seed %s relationship: %w", tuple.Relation, err)
		}
		if result.Status != "ok" {
			return fmt.Errorf("Go did not confirm demo relationship")
		}
	}
	for _, check := range []struct {
		object, permission, reason string
		allowed                    bool
	}{
		{"document:" + documentID, "edit", "INHERITED_GROUP_EDITOR", true},
		{"folder:" + ownerRoot, "read", "NO_RELATION", false},
	} {
		var result struct {
			Allowed *bool
			Reason  string
		}
		request := map[string]string{
			"subject": "user:" + readerID, "permission": check.permission, "object": check.object,
		}
		if err := post(ctx, client, "/v1/check", request, &result); err != nil {
			return err
		}
		if result.Allowed == nil || *result.Allowed != check.allowed || result.Reason != check.reason {
			return fmt.Errorf("unexpected demo decision for %s", check.object)
		}
	}
	return nil
}

func post(ctx context.Context, client *http.Client, path string, payload, result any) error {
	data, err := json.Marshal(payload)
	if err != nil {
		return err
	}
	request, err := http.NewRequestWithContext(ctx, http.MethodPost, "http://rebac-go:8081"+path, bytes.NewReader(data))
	if err != nil {
		return err
	}
	request.Header.Set("Content-Type", "application/json")
	request.Header.Set("X-Service-Token", os.Getenv("SERVICE_TOKEN"))
	response, err := client.Do(request)
	if err != nil {
		return err
	}
	defer response.Body.Close()
	if response.StatusCode != http.StatusOK {
		return fmt.Errorf("Go %s returned HTTP %d", path, response.StatusCode)
	}
	return json.NewDecoder(response.Body).Decode(result)
}
