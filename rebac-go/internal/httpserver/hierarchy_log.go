package httpserver

import (
	"context"
	"log/slog"

	"docshare-guard/rebac-go/internal/rebac"
)

func logHierarchyRejection(ctx context.Context, operation string, objectType rebac.ObjectType, objectID, reason string) {
	switch reason {
	case rebac.ReasonCycleDetected, rebac.ReasonMaxDepthExceeded:
		slog.WarnContext(ctx, "ReBAC folder hierarchy rejected",
			"operation", operation,
			"reason", reason,
			"object_type", string(objectType),
			"object_id", objectID,
			"max_depth", rebac.MaxTraversalDepth,
		)
	}
}
