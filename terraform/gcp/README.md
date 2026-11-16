# NAMS on Google Cloud

This Terraform root module deploys NAMS in self-hosted mode on Cloud Run, in
one Google Cloud project. [`docs/infrastructure.md`](docs/infrastructure.md)
describes what it creates, and `services.tf` has every setting it passes to the
containers. It needs NAMS 2.3.0 or later.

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
- A DNS name for NAMS. With a Cloud DNS zone for it in the project, the module
  creates the record.
- The Org Policy API (`orgpolicy.googleapis.com`) enabled, and
  `orgpolicy.policies.get` on the project. The plan reads the project's
  effective `constraints/run.managed.requireInvokerIam` policy and stops if the
  project enforces it, because every NAMS service turns the invoker check off.
  `check_invoker_iam_policy = false` skips the read.

## Apply

```sh
cat > nams.tfvars <<'EOF'
project_id       = "my-project"
region           = "europe-west1"
hostname         = "memory.example.com"
dns_zone         = "example-com"
image_repository = "europe-west1-docker.pkg.dev/<project>/<repo>"
image_version    = "<tag>"
ops_db_uri       = "neo4j+s://<id>.databases.neo4j.io"
oidc_issuer      = "https://<issuer>"
oidc_client_id   = "<client id>"
EOF

terraform init
TF_VAR_ops_db_password=... TF_VAR_oidc_client_secret=... terraform apply -var-file=nams.tfvars
```

`ops_db_password`, `oidc_client_secret` and `openai_api_key` are ephemeral,
so pass them through `TF_VAR_*` on every plan and apply. The module writes
them to Secret Manager as write-only versions, together with the keys it
generates (JWT signing, skill attestation, credential encryption, session and
extraction tokens). None of them ends up in the state file. Raising
`secret_version` rotates all of them except the credential encryption key,
which is written once because it decrypts the stored workspace database
passwords.

`dns_zone` names a Cloud DNS managed zone in the project that contains
`hostname`, and the module adds the A record to it. Leave it empty to manage
DNS elsewhere, and point `hostname` at the `load_balancer_ip` output. HTTPS
fails until the Google-managed certificate is active, which can take up to an
hour after the name resolves.

The other outputs are `url` (the console), `mcp_url`, and `egress_ip`, the
source address of every outbound connection, for a Neo4j or API that filters
by address.

### Internal load balancer

`load_balancer = "internal"` serves NAMS on a regional internal Application
Load Balancer, reachable only from the VPC and networks connected to it.

```hcl
load_balancer    = "internal"
dns_zone         = "example-com"         # public: the certificate's authorization record
private_dns_zone = "example-com-private" # private, visible to the VPC: hostname's A record
```

A regional certificate supports only DNS authorization, so the module issues it
through Certificate Manager and publishes the authorization CNAME in
`dns_zone`. Without `dns_zone`, publish the `certificate_dns_record` output in
public DNS yourself; HTTPS fails until it resolves. Without
`private_dns_zone`, point `hostname` at `load_balancer_ip` in your own private
DNS.

The load balancer needs a proxy-only subnet in `region`, and a network allows
one active proxy-only subnet per region. The module creates it at
`proxy_subnet_cidr` (`10.10.2.0/23`); with an existing network that already
has one, set `proxy_subnet_cidr = ""`.

## Identity

NAMS signs users in with your OpenID Connect provider (Auth0, Okta, Entra ID,
Keycloak, Google and others) as a confidential client. Set `oidc_issuer`,
`oidc_client_id` and `oidc_client_secret`, and set `oidc_audience` when the
provider's access tokens carry an API audience. Register two redirect URIs:
`https://<hostname>/auth/callback` for the console and
`https://<hostname>/mcp/oauth/callback` for MCP clients.

Everyone the provider lets sign in to this client gets a NAMS account and a
workspace, so restrict sign-in at the provider.

### Sign in with Google

To use Google accounts, create the OAuth client in the Google Cloud console,
since Terraform cannot create it.

1. In Google Auth Platform, set the audience to Internal, so only accounts of
   your Google Workspace or Cloud Identity organisation can sign in. External
   would let any Google account sign in.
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
signs the user out of the console and leaves the Google session open. Google
refuses the `offline_access` scope and issues a refresh token only with
`access_type=offline`, and on a repeat sign-in only with `prompt=consent`.

## Destroy

Set `deletion_protection = false` and apply, then run `terraform destroy`. It
leaves your Neo4j databases alone.

Cloud Run keeps the subnet addresses it reserved for Direct VPC egress
(`serverless-ipv4-*`) for up to two hours after the services are deleted, and
the subnet cannot be deleted until it releases them. If `terraform destroy`
stops at the subnet with `resourceInUseByAnotherResource`, run it again
later.
