# NAMS on Google Cloud

A Terraform root module that deploys NAMS in self-hosted mode on Cloud Run in
one Google Cloud project. The design is in
[`docs/infrastructure.md`](docs/infrastructure.md). The settings the module
writes are listed in the NAMS
[self-hosted guide](https://github.com/neo4j-labs/project-nams/blob/development/docs/self-hosted.adoc).

## Before you apply

- A project with billing enabled, and an identity with Owner on it (the module
  enables APIs, creates service accounts and grants roles).
- Terraform 1.11 or later.
- An ops database: Aura, or Neo4j 5.26 LTS or later over HTTPS with a publicly
  trusted certificate.
- The NAMS images in an Artifact Registry repository the project can pull
  from (`image_repository`, `image_version`).
- An OpenID Connect provider and a client registered with it (see
  [Identity](#identity)).

## Apply

```sh
cat > nams.tfvars <<'EOF'
project_id       = "my-project"
region           = "europe-west1"
image_repository = "europe-west1-docker.pkg.dev/<project>/<repo>"
image_version    = "<tag>"
ops_db_uri       = "neo4j+s://<id>.databases.neo4j.io"
oidc_issuer      = "https://<issuer>"
oidc_client_id   = "<client id>"
EOF

terraform init
TF_VAR_ops_db_password=... TF_VAR_oidc_client_secret=... terraform apply -var-file=nams.tfvars
```

`ops_db_password`, `oidc_client_secret` and `openai_api_key` are ephemeral:
pass them through `TF_VAR_*` on every plan and apply. They reach Secret
Manager as write-only versions, as do the generated keys (JWT signing,
skill attestation, credential encryption, session and extraction tokens), so
none of them is in the state file. Raise `secret_version` to rotate them,
except the credential encryption key: it decrypts the stored workspace
database passwords, so it is written once.

With no `hostname`, the console is served at `<load balancer IP>.sslip.io`.
The Google-managed certificate becomes active up to an hour after the first
apply; until then HTTPS fails.

Outputs: `url` (console), `mcp_url`, `load_balancer_ip` (point your DNS name
here) and `egress_ip` (allowlist NAMS on a Neo4j or API that filters by source
address).

## Identity

NAMS signs users in with your OpenID Connect provider (Auth0, Okta, Entra ID,
Keycloak, Google and others) as a confidential client. Set `oidc_issuer`,
`oidc_client_id` and `oidc_client_secret` and, when its access tokens carry an
API audience, `oidc_audience`. Register the redirect URIs
`<url>/auth/callback` (console) and `<url>/mcp/oauth/callback` (MCP clients).

Everyone the provider lets sign in to this client gets a NAMS account and a
workspace. Restrict sign-in at the provider.

The redirect URIs need the console's address before the first full apply.
With your own `hostname`, it is known. With the default sslip.io address,
create the load balancer address first. The OIDC client does not exist yet, so
set any placeholder for `oidc_client_id` and `TF_VAR_oidc_client_secret` in
this step; they are not used by it:

```sh
terraform apply -var-file=nams.tfvars -target=google_compute_global_address.lb
```

The console is then at `https://<address with dots as dashes>.sslip.io`.
Register the redirect URIs, set the real client ID and secret, and apply
without `-target`.

### Sign in with Google

Google accounts work as the provider, with one step Terraform cannot do:
create the OAuth client in the console.

1. In Google Auth Platform, set the audience to **Internal**, so only accounts
   of your Google Workspace or Cloud Identity organisation can sign in.
   External lets every Google account sign in.
2. Under Clients, create a Web application client with the two redirect URIs
   above.
3. Set:

```hcl
oidc_issuer               = "https://accounts.google.com"
oidc_client_id            = "<client id>.apps.googleusercontent.com"
oidc_scope                = "openid profile email"
oidc_use_id_token         = true
oidc_local_logout         = true
oidc_authorization_params = "access_type=offline&prompt=consent"
```

Google's access tokens are opaque, so `oidc_use_id_token` makes NAMS read the
user from the ID token. Google has no logout endpoint, so `oidc_local_logout`
signs out of the console only; the Google session stays. Google issues a
refresh token only with `access_type=offline`, and on a repeat sign-in only
with `prompt=consent`, and it refuses the `offline_access` scope.

## Destroy

Set `deletion_protection = false` and apply, then `terraform destroy`. The
Neo4j databases are yours and are not touched.

Cloud Run releases the subnet addresses its Direct VPC egress reserved
(`serverless-ipv4-*`) up to two hours after the services are deleted, and
until then the subnet cannot be deleted. If `terraform destroy` stops at the
subnet with `resourceInUseByAnotherResource`, run it again later.
