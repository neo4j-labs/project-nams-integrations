//go:build e2e

package nams_test

import (
	"context"
	"fmt"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

// The other e2e tests share this workspace, and a strict ontology would refuse
// their entity writes, so no ontology test calls Activate or Migrate.

const (
	e2eOntologyTemplate = "conservation"
	e2eOntologyClone    = e2eOntologyTemplate + "-clone"
)

// deleteE2EClones deletes the clone that a cancelled run left: NAMS refuses
// a second clone of a template.
func deleteE2EClones(ctx context.Context, t *testing.T, c *nams.Client) {
	t.Helper()
	summaries, err := c.Ontology.List(ctx)
	require.NoError(t, err)
	for _, s := range summaries {
		if s.Name == e2eOntologyClone && !s.IsSystem {
			require.NoError(t, c.Ontology.Delete(ctx, s.ID))
		}
	}
}

func TestE2EOntologyIsClonedRevisedDiffedAndDeleted(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()

	before, err := c.Ontology.GetActive(ctx)
	require.NoError(t, err)
	summaries, err := c.Ontology.List(ctx)
	require.NoError(t, err)
	names := make([]string, 0, len(summaries))
	for _, s := range summaries {
		names = append(names, s.Name)
	}
	require.Contains(t, names, e2eOntologyTemplate)
	deleteE2EClones(ctx, t, c)

	v1, err := c.Ontology.CloneTemplate(ctx, e2eOntologyTemplate)
	require.NoError(t, err)
	deleted := false
	t.Cleanup(func() {
		if !deleted {
			if err := c.Ontology.Delete(context.Background(), v1.OntologyID); err != nil {
				t.Logf("cleanup of ontology %s: %v", v1.OntologyID, err)
			}
		}
	})
	require.Equal(t, 1, v1.Revision)
	require.NotNil(t, v1.Document)
	require.NotEmpty(t, v1.Document.EntityTypes)

	detail, err := c.Ontology.Get(ctx, v1.OntologyID)
	require.NoError(t, err)
	assert.Equal(t, e2eOntologyClone, detail.Record.Name)
	versionIDs := make([]string, 0, len(detail.Versions))
	for _, v := range detail.Versions {
		versionIDs = append(versionIDs, v.ID)
	}
	assert.Contains(t, versionIDs, v1.ID)

	v2, err := c.Ontology.Update(ctx, v1.OntologyID, nams.OntologyInput{
		Schema: *v1.Document, ValidationMode: "strict", Message: "e2e: strict validation",
	})
	require.NoError(t, err)
	assert.Equal(t, []any{2, "e2e: strict validation"}, []any{v2.Revision, v2.Message})
	assert.Equal(t, v1.Document, v2.Document)

	first, err := c.Ontology.GetVersion(ctx, v1.OntologyID, 1)
	require.NoError(t, err)
	assert.Equal(t, []any{v1.ID, 1, v1.Document}, []any{first.ID, first.Revision, first.Document})

	diff, err := c.Ontology.Diff(ctx, v1.OntologyID, 1, 2)
	require.NoError(t, err)
	assert.Equal(t, []int{1, 2}, []int{diff.FromRevision, diff.ToRevision})
	assert.Empty(t, diff.EntityTypes.Added)
	assert.Empty(t, diff.EntityTypes.Removed)

	after, err := c.Ontology.GetActive(ctx)
	require.NoError(t, err)
	assert.Equal(t, before, after)

	require.NoError(t, c.Ontology.Delete(ctx, v1.OntologyID))
	deleted = true
	_, err = c.Ontology.Get(ctx, v1.OntologyID)
	var te *nams.TransportError
	require.ErrorAs(t, err, &te)
	assert.Equal(t, 404, te.StatusCode)
}

func TestE2EImportDocumentConvertsAnArrowsDocumentWithoutStoringIt(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	before, err := c.Ontology.List(ctx)
	require.NoError(t, err)

	draft, err := c.Ontology.ImportDocument(ctx, nams.ImportDocumentInput{
		Format: "arrows",
		Content: `{"nodes":[{"id":"n0","labels":["Hotel"],"properties":{"stars":"integer"}},` +
			`{"id":"n1","labels":["City"],"properties":{}}],` +
			`"relationships":[{"id":"r0","type":"LOCATED_IN","fromId":"n0","toId":"n1","properties":{}}]}`,
	})
	require.NoError(t, err)
	assert.Equal(t, "arrows", draft.DetectedFormat)
	require.NotNil(t, draft.Document)
	labels := make([]string, 0, len(draft.Document.EntityTypes))
	for _, e := range draft.Document.EntityTypes {
		labels = append(labels, e.Label)
	}
	assert.Subset(t, labels, []string{"Hotel", "City"})
	after, err := c.Ontology.List(ctx)
	require.NoError(t, err)
	assert.Len(t, after, len(before))
}

func TestE2ECreateStoresADocumentAsANewOntology(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	active, err := c.Ontology.GetActive(ctx)
	require.NoError(t, err)
	require.NotNil(t, active.Document)
	name := fmt.Sprintf("e2e-created-%s", e2eRandomHex(8))
	schema := *active.Document
	schema.Domain = &nams.DomainInfo{ID: name, Name: name}

	v, err := c.Ontology.Create(ctx, nams.OntologyInput{Schema: schema, Message: "e2e"})
	require.NoError(t, err)
	e2eCleanup(t, "ontology "+v.OntologyID, func(ctx context.Context) error { return c.Ontology.Delete(ctx, v.OntologyID) })
	assert.Equal(t, []any{1, "e2e"}, []any{v.Revision, v.Message})
	require.NotNil(t, v.Document)
	assert.Equal(t, &nams.DomainInfo{ID: name, Name: name}, v.Document.Domain)
	summaries, err := c.Ontology.List(ctx)
	require.NoError(t, err)
	names := make([]string, 0, len(summaries))
	for _, s := range summaries {
		names = append(names, s.Name)
	}
	assert.Contains(t, names, name)
}
