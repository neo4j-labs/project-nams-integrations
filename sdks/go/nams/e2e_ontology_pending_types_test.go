//go:build e2e

package nams_test

import (
	"context"
	"fmt"
	"os"
	"testing"
	"time"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

// The test activates an ontology of its own, which would change what the
// other e2e tests write, so it runs only where RUN_ISOLATED_ONTOLOGY_TESTS is
// 1: in the go-ontology job, whose workspace no other test shares.
func TestE2EOntologyPendingTypeIsListedAndMappedToADeclaredType(t *testing.T) {
	if os.Getenv("RUN_ISOLATED_ONTOLOGY_TESTS") != "1" {
		t.Skip("RUN_ISOLATED_ONTOLOGY_TESTS is not 1")
	}
	c := e2eClient(t)
	ctx := context.Background()

	before, err := c.Ontology.GetActive(ctx)
	require.NoError(t, err)
	require.NotEmpty(t, before.VersionID, "no active version to bind back")
	name := fmt.Sprintf("e2e-pending-%d", time.Now().UnixNano())
	v1, err := c.Ontology.Create(ctx, nams.OntologyInput{
		Schema: nams.OntologyDocument{
			Domain:      &nams.DomainInfo{ID: name, Name: name},
			EntityTypes: []nams.EntityTypeDef{{Label: "Hotel", PoleType: "LOCATION"}},
		},
		ValidationMode: "permissive",
		Message:        "e2e: pending types",
	})
	require.NoError(t, err)
	e2eCleanup(t, "ontology "+v1.OntologyID, func(ctx context.Context) error {
		return c.Ontology.Delete(ctx, v1.OntologyID)
	})
	_, err = c.Ontology.Activate(ctx, v1.ID)
	require.NoError(t, err)
	e2eCleanup(t, "the active ontology", func(ctx context.Context) error {
		_, err := c.Ontology.Activate(ctx, before.VersionID)
		return err
	})

	// A permissive ontology takes an entity of a type it does not declare, and
	// queues the type.
	entity, err := c.LongTerm.AddEntity(ctx, "Alpine Lodge "+name, "Lodge")
	require.NoError(t, err)
	e2eCleanup(t, "entity "+entity.ID, func(ctx context.Context) error {
		return c.LongTerm.DeleteEntity(ctx, entity.ID)
	})

	active, err := c.Ontology.ListPendingTypes(ctx)
	require.NoError(t, err)
	var lodges []nams.PendingType
	for _, p := range active {
		if p.Label == "Lodge" {
			lodges = append(lodges, p)
		}
	}
	require.Len(t, lodges, 1)
	lodge := lodges[0]
	assert.Equal(t, []any{"pending", 1, v1.ID, entity.ID},
		[]any{lodge.Status, lodge.Count, lodge.VersionID, lodge.FirstSeenEntityID})
	ofOntology, err := c.Ontology.ListPendingTypes(ctx, nams.WithPendingTypesOntologyID(v1.OntologyID))
	require.NoError(t, err)
	assert.Equal(t, []nams.PendingType{lodge}, ofOntology)

	v2, err := c.Ontology.MapPendingType(ctx, v1.OntologyID, lodge.ID, "Hotel")
	require.NoError(t, err)
	assert.Equal(t, []any{v1.OntologyID, 2, "permissive"}, []any{v2.OntologyID, v2.Revision, v2.ValidationMode})
	require.NotNil(t, v2.Document)
	assert.Equal(t, map[string]string{"Lodge": "Hotel"}, v2.Document.ExtractionAliases)
	mapped := lodge
	mapped.Status = "mapped"
	ofOntology, err = c.Ontology.ListPendingTypes(ctx, nams.WithPendingTypesOntologyID(v1.OntologyID))
	require.NoError(t, err)
	assert.Equal(t, []nams.PendingType{mapped}, ofOntology)

	after, err := c.Ontology.GetActive(ctx)
	require.NoError(t, err)
	assert.Equal(t, v1.ID, after.VersionID)
}
