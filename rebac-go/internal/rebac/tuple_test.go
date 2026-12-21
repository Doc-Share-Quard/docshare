package rebac

import "testing"

func TestTupleValidate(t *testing.T) {
	validUUID1 := "550e8400-e29b-41d4-a716-446655440000"
	validUUID2 := "550e8400-e29b-41d4-a716-446655440001"

	tests := []struct {
		name    string
		tuple   Tuple
		wantErr bool
	}{
		{
			name: "owner user",
			tuple: Tuple{
				ObjectType:  ObjectTypeDocument,
				ObjectID:    validUUID1,
				Relation:    RelationOwner,
				SubjectType: SubjectTypeUser,
				SubjectID:   validUUID2,
			},
		},
		{
			name: "owner group is invalid",
			tuple: Tuple{
				ObjectType:  ObjectTypeFolder,
				ObjectID:    validUUID1,
				Relation:    RelationOwner,
				SubjectType: SubjectTypeGroup,
				SubjectID:   validUUID2,
			},
			wantErr: true,
		},
		{
			name: "editor group",
			tuple: Tuple{
				ObjectType:  ObjectTypeFolder,
				ObjectID:    validUUID1,
				Relation:    RelationEditor,
				SubjectType: SubjectTypeGroup,
				SubjectID:   validUUID2,
			},
		},
		{
			name: "viewer user",
			tuple: Tuple{
				ObjectType:  ObjectTypeDocument,
				ObjectID:    validUUID1,
				Relation:    RelationViewer,
				SubjectType: SubjectTypeUser,
				SubjectID:   validUUID2,
			},
		},
		{
			name: "member user",
			tuple: Tuple{
				ObjectType:  ObjectTypeGroup,
				ObjectID:    validUUID1,
				Relation:    RelationMember,
				SubjectType: SubjectTypeUser,
				SubjectID:   validUUID2,
			},
		},
		{
			name: "member group is invalid",
			tuple: Tuple{
				ObjectType:  ObjectTypeGroup,
				ObjectID:    validUUID1,
				Relation:    RelationMember,
				SubjectType: SubjectTypeGroup,
				SubjectID:   validUUID2,
			},
			wantErr: true,
		},
		{
			name: "parent folder",
			tuple: Tuple{
				ObjectType:  ObjectTypeDocument,
				ObjectID:    validUUID1,
				Relation:    RelationParent,
				SubjectType: SubjectTypeFolder,
				SubjectID:   validUUID2,
			},
		},
		{
			name: "invalid UUID",
			tuple: Tuple{
				ObjectType:  ObjectTypeDocument,
				ObjectID:    "not-a-uuid",
				Relation:    RelationViewer,
				SubjectType: SubjectTypeUser,
				SubjectID:   validUUID2,
			},
			wantErr: true,
		},
		{
			name: "unknown relation",
			tuple: Tuple{
				ObjectType:  ObjectTypeDocument,
				ObjectID:    validUUID1,
				Relation:    "unknown",
				SubjectType: SubjectTypeUser,
				SubjectID:   validUUID2,
			},
			wantErr: true,
		},
		{
			name: "editor invalid object type",
			tuple: Tuple{
				ObjectType:  ObjectTypeGroup,
				ObjectID:    validUUID1,
				Relation:    RelationEditor,
				SubjectType: SubjectTypeUser,
				SubjectID:   validUUID2,
			},
			wantErr: true,
		},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			err := tt.tuple.Validate()

			if (err != nil) != tt.wantErr {
				t.Errorf("Validate() error = %v, wantErr %v", err, tt.wantErr)
			}
		})
	}
}
