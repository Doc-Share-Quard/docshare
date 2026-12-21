package rebac

import (
	"fmt"
	"regexp"
)

// ObjectType определяет тип объекта, к которому предоставляется доступ.
type ObjectType string

const (
	ObjectTypeFolder   ObjectType = "folder"
	ObjectTypeDocument ObjectType = "document"
	ObjectTypeGroup    ObjectType = "group"
)

// SubjectType определяет тип субъекта, которому предоставляется отношение.
type SubjectType string

const (
	SubjectTypeUser   SubjectType = "user"
	SubjectTypeGroup  SubjectType = "group"
	SubjectTypeFolder SubjectType = "folder"
)

// Relation определяет вид отношения между объектом и субъектом.
type Relation string

const (
	RelationOwner  Relation = "owner"
	RelationEditor Relation = "editor"
	RelationViewer Relation = "viewer"
	RelationMember Relation = "member"
	RelationParent Relation = "parent"
)

// Tuple представляет одно отношение в модели ReBAC.
type Tuple struct {
	ObjectType  ObjectType  `json:"object_type"`
	ObjectID    string      `json:"object_id"`
	Relation    Relation    `json:"relation"`
	SubjectType SubjectType `json:"subject_type"`
	SubjectID   string      `json:"subject_id"`
}

var uuidPattern = regexp.MustCompile(
	`^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$`,
)

// Validate проверяет корректность tuple согласно модели ReBAC.
func (t Tuple) Validate() error {
	if !isValidUUID(t.ObjectID) {
		return fmt.Errorf("invalid object_id")
	}

	if !isValidUUID(t.SubjectID) {
		return fmt.Errorf("invalid subject_id")
	}

	switch t.Relation {
	case RelationOwner:
		if !isFolderOrDocument(t.ObjectType) {
			return fmt.Errorf("owner relation requires folder or document object")
		}
		if t.SubjectType != SubjectTypeUser {
			return fmt.Errorf("owner relation requires user subject")
		}

	case RelationEditor, RelationViewer:
		if !isFolderOrDocument(t.ObjectType) {
			return fmt.Errorf("%s relation requires folder or document object", t.Relation)
		}
		if t.SubjectType != SubjectTypeUser && t.SubjectType != SubjectTypeGroup {
			return fmt.Errorf("%s relation requires user or group subject", t.Relation)
		}

	case RelationMember:
		if t.ObjectType != ObjectTypeGroup {
			return fmt.Errorf("member relation requires group object")
		}
		if t.SubjectType != SubjectTypeUser {
			return fmt.Errorf("member relation requires user subject")
		}

	case RelationParent:
		if !isFolderOrDocument(t.ObjectType) {
			return fmt.Errorf("parent relation requires folder or document object")
		}
		if t.SubjectType != SubjectTypeFolder {
			return fmt.Errorf("parent relation requires folder subject")
		}

	default:
		return fmt.Errorf("unknown relation: %s", t.Relation)
	}

	return nil
}

func isFolderOrDocument(objectType ObjectType) bool {
	return objectType == ObjectTypeFolder || objectType == ObjectTypeDocument
}

func isValidUUID(value string) bool {
	return uuidPattern.MatchString(value)
}
