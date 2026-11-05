# NAMS on AWS

A Terraform root module that deploys NAMS in self-hosted mode on ECS Fargate in
one AWS account and region. The design is in
[`docs/infrastructure.md`](docs/infrastructure.md). The settings the module
writes are listed in the NAMS
[self-hosted guide](https://github.com/neo4j-labs/project-nams/blob/development/docs/self-hosted.adoc).

## Before you apply

- An AWS account, and credentials allowed to create VPC, ECS, ELB, ACM,
  Route 53, ElastiCache, Cognito, Secrets Manager, IAM, Cloud Map, CloudWatch
  and SNS resources.
- Terraform 1.11 or later.
- A region where Bedrock serves Claude Haiku 4.5 and Titan Text Embeddings V2;
  the module lists them in its error when `region` is not one. Bedrock model
  access is granted on first use, except Anthropic models in an account that
  has not yet submitted Anthropic's use-case form in the Bedrock console.
- A hostname, and either a public Route 53 hosted zone for it
  (`route53_zone_id`) or an ACM certificate for it in the region
  (`certificate_arn`).
- An ops database: Aura, or Neo4j 5.26 LTS or later over HTTPS with a publicly
  trusted certificate.
- The NAMS `linux/amd64` images in a registry the account can pull from
  (`image_repository`, `image_version`).

## Apply

```sh
cat > nams.tfvars <<'EOF'
region           = "eu-central-1"
hostname         = "memory.example.com"
route53_zone_id  = "Z0123456789ABCDEFGHIJ"
image_repository = "<account>.dkr.ecr.eu-central-1.amazonaws.com/nams"
image_version    = "<tag>"
ops_db_uri       = "neo4j+s://<id>.databases.neo4j.io"
alert_email      = "ops@example.com"
EOF

terraform init
TF_VAR_ops_db_password=... terraform apply -var-file=nams.tfvars
```

`ops_db_password` and `oidc_client_secret` are ephemeral: pass them through
`TF_VAR_*` on every plan and apply. They reach Secrets Manager as write-only
versions, as do the generated keys (JWT signing, skill attestation, credential
encryption, session secret and extraction token), so none of them is in the
state file. Two values are in the state: the Cognito client secret, an
attribute of the Cognito client, and `redis_url` when you supply one.

Valkey and the ACM certificate take most of the first apply. entity-extraction
loads its models for up to a minute after its task starts.

Outputs: `url` (console), `mcp_url`, `alb_dns_name` (point your DNS name here
when you gave no `route53_zone_id`), `egress_ip` (allowlist NAMS on a Neo4j or
API that filters by source address), `cognito_user_pool_id`,
`oidc_redirect_uris` and `alarm_topic_arn`.

## First sign-in

1. **Cognito**: add each person who should sign in. Only an administrator can
   add users; Cognito emails each one a temporary password.

   ```sh
   aws cognito-idp admin-create-user \
     --user-pool-id "$(terraform output -raw cognito_user_pool_id)" \
     --username person@example.com \
     --user-attributes Name=email,Value=person@example.com Name=email_verified,Value=true
   ```

   **Your OIDC provider**: assign users to the client there. Every user it
   authenticates for the client can sign in.
2. Open `url` and sign in. NAMS creates a first workspace for you.
3. Connect a Neo4j database to the workspace. Every workspace stores its memory
   in a Neo4j database you provide; the console asks for it at once. A private
   address must be in `allowed_database_cidrs`.
4. Create an API key, or connect an MCP client to `mcp_url`. MCP clients sign
   in through the same identity provider.

## Identity

`identity_provider = "cognito"` (default) creates a user pool with email sign-in
and optional TOTP MFA. `identity_provider = "oidc"` uses your provider: set
`oidc_issuer`, `oidc_client_id`, `oidc_client_secret` and, when its access
tokens carry an API audience, `oidc_audience`. When the provider refuses the
`offline_access` scope, set `oidc_scope` (for example `openid profile email`).
Allow the redirect URIs in `oidc_redirect_uris` and the sign-out URL `<url>/`.

Everyone the provider lets sign in to this client gets a NAMS account and a
workspace. Restrict sign-in at the provider.

## Upgrade

Set `image_version` to the new release and apply. ECS starts each service's
new tasks before it stops the old ones, and rolls back a service whose new
tasks do not become healthy. Valkey, the secrets and
the user pool are not touched.

## Rotate secrets

Increase `secret_version` and apply. This writes new JWT and skill-attestation
keys, session secret and extraction token, rewrites `ops_db_password` and
`oidc_client_secret` from the values you pass, and restarts every service.
Every user signs in again, and MCP clients authorize again.

The credential encryption key is never rotated: it decrypts the stored password
of every connected workspace database.

## Destroy

Set `deletion_protection = false` and apply, then `terraform destroy`. With
deletion protection off, the secrets are deleted without a recovery window.
The Neo4j databases are yours and are not touched.

## Costs

ECS Fargate, us-east-1 on-demand, per month: about $130 (`small`), $460
(`medium`), $1,160 (`large`). Add the NAT gateway (about $35 plus data), the
load balancer (about $20), Valkey (about $25 for one `cache.t4g.small`), Bedrock
tokens and Neo4j.
