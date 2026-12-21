package rebac

import (
	"context"
	"fmt"
)

const MaxTraversalDepth = 32

const (
	ReasonCycleDetected    = "CYCLE_DETECTED"
	ReasonMaxDepthExceeded = "MAX_DEPTH_EXCEEDED"
)

type Permission string

const (
	PermissionRead   Permission = "read"
	PermissionEdit   Permission = "edit"
	PermissionManage Permission = "manage"
)

// EngineRepository описывает операции хранилища,
// необходимые движку для вычисления разрешений.
type EngineRepository interface {
	FindByObject(
		ctx context.Context,
		objectType ObjectType,
		objectID string,
	) ([]Tuple, error)

	FindBySubject(
		ctx context.Context,
		subjectType SubjectType,
		subjectID string,
	) ([]Tuple, error)
}

type CheckResult struct {
	Allowed bool     `json:"allowed"`
	Reason  string   `json:"reason"`
	Trace   []string `json:"trace,omitempty"`
}

type Engine struct {
	repository EngineRepository
}

func NewEngine(repository EngineRepository) *Engine {
	return &Engine{repository: repository}
}

type accessCandidate struct {
	permission Permission
	reason     string
	trace      []string
}

// Check evaluates user permissions using direct relationships,
// group memberships and parent-folder inheritance.
func (e *Engine) Check(
	ctx context.Context,
	userID string,
	permission Permission,
	objectType ObjectType,
	objectID string,
) (CheckResult, error) {
	if !isValidUUID(userID) {
		return CheckResult{}, fmt.Errorf("invalid user_id")
	}

	if !isValidUUID(objectID) {
		return CheckResult{}, fmt.Errorf("invalid object_id")
	}

	if permission != PermissionRead &&
		permission != PermissionEdit &&
		permission != PermissionManage {
		return CheckResult{}, fmt.Errorf("invalid permission: %s", permission)
	}

	if !isFolderOrDocument(objectType) {
		return CheckResult{}, fmt.Errorf("invalid object type: %s", objectType)
	}

	memberships, err := e.repository.FindBySubject(
		ctx,
		SubjectTypeUser,
		userID,
	)
	if err != nil {
		return CheckResult{}, fmt.Errorf("load user memberships: %w", err)
	}

	groupIDs := make(map[string]struct{})
	groupMemberships := make(map[string]Tuple)

	for _, tuple := range memberships {
		if tuple.Relation == RelationMember &&
			tuple.ObjectType == ObjectTypeGroup {
			groupIDs[tuple.ObjectID] = struct{}{}
			groupMemberships[tuple.ObjectID] = tuple
		}
	}

	var best *accessCandidate
	stack := make(map[string]bool)

	var walk func(
		currentType ObjectType,
		currentID string,
		depth int,
		inherited bool,
		path []string,
	) (string, error)

	walk = func(
		currentType ObjectType,
		currentID string,
		depth int,
		inherited bool,
		path []string,
	) (string, error) {
		if err := ctx.Err(); err != nil {
			return "", err
		}

		if depth > MaxTraversalDepth {
			return ReasonMaxDepthExceeded, nil
		}

		key := string(currentType) + ":" + currentID

		if stack[key] {
			return ReasonCycleDetected, nil
		}

		stack[key] = true
		defer delete(stack, key)

		tuples, err := e.repository.FindByObject(
			ctx,
			currentType,
			currentID,
		)
		if err != nil {
			return "", fmt.Errorf("load object relationships: %w", err)
		}

		var parents []Tuple

		for _, tuple := range tuples {
			if tuple.Relation == RelationParent {
				parents = append(parents, tuple)
				continue
			}

			candidatePermission, applicable := permissionForTuple(
				tuple,
				userID,
				groupIDs,
			)
			if !applicable {
				continue
			}

			candidateTrace := make([]string, 0, len(path)+2)

			if tuple.SubjectType == SubjectTypeGroup {
				if membership, ok := groupMemberships[tuple.SubjectID]; ok {
					candidateTrace = append(
						candidateTrace,
						formatTuple(membership),
					)
				}
			}

			candidateTrace = append(
				candidateTrace,
				formatTuple(tuple),
			)

			for i := len(path) - 1; i >= 0; i-- {
				candidateTrace = append(candidateTrace, path[i])
			}

			reason := reasonForTuple(tuple, inherited)

			if best == nil ||
				permissionStrength(candidatePermission) >
					permissionStrength(best.permission) {
				best = &accessCandidate{
					permission: candidatePermission,
					reason:     reason,
					trace:      candidateTrace,
				}
			}
		}

		for _, parent := range parents {
			parentKey := string(SubjectTypeFolder) + ":" + parent.SubjectID

			if stack[parentKey] {
				return ReasonCycleDetected, nil
			}

			nextPath := append([]string(nil), path...)
			nextPath = append(nextPath, formatTuple(parent))

			failureReason, err := walk(
				ObjectTypeFolder,
				parent.SubjectID,
				depth+1,
				true,
				nextPath,
			)
			if err != nil {
				return "", err
			}

			if failureReason != "" {
				return failureReason, nil
			}
		}

		return "", nil
	}

	failureReason, err := walk(
		objectType,
		objectID,
		0,
		false,
		nil,
	)
	if err != nil {
		return CheckResult{}, err
	}

	if failureReason != "" {
		return CheckResult{
			Allowed: false,
			Reason:  failureReason,
		}, nil
	}

	if best == nil {
		return CheckResult{
			Allowed: false,
			Reason:  "NO_RELATION",
		}, nil
	}

	allowed := permissionStrength(best.permission) >=
		permissionStrength(permission)

	return CheckResult{
		Allowed: allowed,
		Reason:  best.reason,
		Trace:   best.trace,
	}, nil
}

func permissionForTuple(
	tuple Tuple,
	userID string,
	groupIDs map[string]struct{},
) (Permission, bool) {
	switch tuple.Relation {
	case RelationOwner:
		if tuple.SubjectType == SubjectTypeUser &&
			tuple.SubjectID == userID {
			return PermissionManage, true
		}

	case RelationEditor:
		if tuple.SubjectType == SubjectTypeUser &&
			tuple.SubjectID == userID {
			return PermissionEdit, true
		}

		if tuple.SubjectType == SubjectTypeGroup {
			if _, ok := groupIDs[tuple.SubjectID]; ok {
				return PermissionEdit, true
			}
		}

	case RelationViewer:
		if tuple.SubjectType == SubjectTypeUser &&
			tuple.SubjectID == userID {
			return PermissionRead, true
		}

		if tuple.SubjectType == SubjectTypeGroup {
			if _, ok := groupIDs[tuple.SubjectID]; ok {
				return PermissionRead, true
			}
		}
	}

	return "", false
}

func permissionStrength(permission Permission) int {
	switch permission {
	case PermissionRead:
		return 1
	case PermissionEdit:
		return 2
	case PermissionManage:
		return 3
	default:
		return 0
	}
}

func reasonForTuple(tuple Tuple, inherited bool) string {
	prefix := "DIRECT_"
	if inherited {
		prefix = "INHERITED_"
	}

	switch tuple.Relation {
	case RelationOwner:
		return prefix + "OWNER"

	case RelationEditor:
		if tuple.SubjectType == SubjectTypeGroup {
			return prefix + "GROUP_EDITOR"
		}
		return prefix + "EDITOR"

	case RelationViewer:
		if tuple.SubjectType == SubjectTypeGroup {
			return prefix + "GROUP_VIEWER"
		}
		return prefix + "VIEWER"

	default:
		return "UNKNOWN"
	}
}

func formatTuple(tuple Tuple) string {
	return fmt.Sprintf(
		"%s:%s#%s@%s:%s",
		tuple.ObjectType,
		tuple.ObjectID,
		tuple.Relation,
		tuple.SubjectType,
		tuple.SubjectID,
	)
}
