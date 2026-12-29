package nams_test

import (
	"context"
	"net/http/httptest"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

const workspace = "6f1c2a7e-0d4b-4c8e-9a51-3b7d2e8f4c10"

func TestTheWorkspaceGoesToTheRoutesThatNameOne(t *testing.T) {
	keys := reply{status: 200, body: `{"keys":[],"id":"k1","label":"ci","token":"t","refresh_token":"r"}`}
	workspaces := reply{status: 200, body: `{"id":"w2","name":"travel","status":"active","workspaces":[],"invitations":[],"invitation":{"id":"i1"}}`}
	cases := map[string]struct {
		opts []nams.Option
		// env is MEMORY_WORKSPACE_ID.
		env   string
		reply reply
		// call defaults to ListConversations.
		call func(context.Context, *nams.Client) error
		// want is the X-Workspace-Id sent; "" is none.
		want string
	}{
		"WithWorkspaceID on Connect": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)},
			call: connect,
			want: workspace,
		},
		"WithWorkspaceID on ListConversations": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)},
			want: workspace,
		},
		"MEMORY_WORKSPACE_ID without WithWorkspaceID": {
			env:  workspace,
			want: workspace,
		},
		"WithWorkspaceID of none over MEMORY_WORKSPACE_ID": {
			opts: []nams.Option{nams.WithWorkspaceID("")},
			env:  workspace,
		},
		"no workspace": {},
		"an X-Workspace-Id of WithHeaders over WithWorkspaceID": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace), nams.WithHeaders(map[string]string{"x-workspace-id": "explicit"})},
			want: "explicit",
		},
		"none on ListAPIKeys": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)}, reply: keys,
			call: func(ctx context.Context, c *nams.Client) error { _, err := c.Auth.ListAPIKeys(ctx); return err },
		},
		"none on CreateAPIKey": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)}, reply: keys,
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Auth.CreateAPIKey(ctx, nams.CreateAPIKeyInput{Label: "ci", Category: nams.APIKeyCategoryAdmin})
				return err
			},
		},
		"none on RevokeAPIKey": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)}, reply: keys,
			call: func(ctx context.Context, c *nams.Client) error { return c.Auth.RevokeAPIKey(ctx, "k1") },
		},
		"none on RevealAPIKey": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)}, reply: keys,
			call: func(ctx context.Context, c *nams.Client) error { _, err := c.Auth.RevealAPIKey(ctx, "k1"); return err },
		},
		"none on RotateAPIKey": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)}, reply: keys,
			call: func(ctx context.Context, c *nams.Client) error { _, err := c.Auth.RotateAPIKey(ctx, "k1"); return err },
		},
		"none on RefreshAccessToken": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)}, reply: keys,
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Auth.RefreshAccessToken(ctx, "r1")
				return err
			},
		},
		"none on Workspace.Create": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)}, reply: workspaces,
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Workspace.Create(ctx, nams.CreateWorkspaceInput{Name: "travel"})
				return err
			},
		},
		"none on Workspace.List": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)}, reply: workspaces,
			call: func(ctx context.Context, c *nams.Client) error { _, err := c.Workspace.List(ctx); return err },
		},
		"none on Workspace.ListMyInvitations": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)}, reply: workspaces,
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Workspace.ListMyInvitations(ctx)
				return err
			},
		},
		"none on Workspace.AcceptInvitation": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)}, reply: workspaces,
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Workspace.AcceptInvitation(ctx, "i1")
				return err
			},
		},
		"none on Workspace.DeclineInvitation": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)}, reply: workspaces,
			call: func(ctx context.Context, c *nams.Client) error { return c.Workspace.DeclineInvitation(ctx, "i1") },
		},
		"none on Workspace.Leave": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)}, reply: workspaces,
			call: func(ctx context.Context, c *nams.Client) error { return c.Workspace.Leave(ctx, "w2") },
		},
		"WithWorkspaceID on Workspace.Get": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)}, reply: workspaces,
			call: func(ctx context.Context, c *nams.Client) error { _, err := c.Workspace.Get(ctx); return err },
			want: workspace,
		},
		"WithWorkspaceID on Workspace.Provision": {
			opts: []nams.Option{nams.WithWorkspaceID(workspace)}, reply: workspaces,
			call: func(ctx context.Context, c *nams.Client) error { _, err := c.Workspace.Provision(ctx); return err },
			want: workspace,
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			t.Setenv("MEMORY_WORKSPACE_ID", tc.env)
			rep := tc.reply
			if rep.status == 0 {
				rep = noneListed
			}
			c, stub := newRESTClient(t, tc.opts, rep)
			call := tc.call
			if call == nil {
				call = listConversations
			}

			require.NoError(t, call(context.Background(), c))

			assert.Equal(t, tc.want, stub.last(t).header.Get("X-Workspace-Id"))
		})
	}
}

func TestTheBridgeTransportSendsNoWorkspace(t *testing.T) {
	stub := &restStub{replies: []reply{{status: 200, body: `[]`}}}
	srv := httptest.NewServer(stub)
	t.Cleanup(srv.Close)
	c, err := nams.New(nams.WithEndpoint(srv.URL), nams.WithWorkspaceID(workspace))
	require.NoError(t, err)

	_, err = c.ShortTerm.ListSessions(context.Background())

	require.NoError(t, err)
	assert.Empty(t, stub.last(t).header.Get("X-Workspace-Id"))
}
