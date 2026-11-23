package nams_test

import (
	"context"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

func TestListPendingTypesRefusesABlankOntologyIDBeforeAnyRequest(t *testing.T) {
	transports := map[string]nams.TransportMode{"REST": nams.TransportREST, "bridge": nams.TransportBridge}
	blanks := map[string]string{"empty": "", "whitespace": " \t"}
	for transport, mode := range transports {
		for blank, ontologyID := range blanks {
			t.Run(transport+"/"+blank, func(t *testing.T) {
				c, stub := newRESTClient(t, []nams.Option{nams.WithTransportMode(mode)}, reply{status: 200, body: `{"pending_types":[]}`})

				_, err := c.Ontology.ListPendingTypes(context.Background(), nams.WithPendingTypesOntologyID(ontologyID))

				var invalid *nams.ValidationError
				require.ErrorAs(t, err, &invalid)
				assert.Zero(t, stub.count())
			})
		}
	}
}
