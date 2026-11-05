# NAMS self-hosted on AWS

A Terraform template (`terraform/aws/`) that an operator applies to their own
AWS account to run NAMS on ECS Fargate, in the self-hosted mode of NAMS
[ADR-0022](https://github.com/neo4j-labs/project-nams/blob/development/docs/adr/0022-self-hosted-deployment.md)
(`NAMS_DEPLOYMENT=self-hosted`), with private workspace databases from
[ADR-0023](https://github.com/neo4j-labs/project-nams/blob/development/docs/adr/0023-private-workspace-databases.md).

Diagram: `infrastructure.drawio`.

Status: v1 proposed. Needs NAMS images that read `ALLOWED_DATABASE_CIDRS` and
`TELEMETRY_REGION` (project-nams#455).

## Decisions

- **Neo4j is not part of the template.** The ops database and every workspace
  database are the operator's. The ops database is Aura or a Neo4j with a
  publicly trusted certificate: a private-CA certificate needs `NEO4J_CA_PEM`,
  which NAMS does not read, and a Neo4j Community image in the template would
  make the template redistribute GPLv3 software. The closed AWS Marketplace
  proposal (project-nams#414) deployed both and is not pursued.
- **Cognito is the default identity provider.** The template creates a user
  pool with a confidential client and sets `OIDC_SCOPE` and
  `OIDC_END_SESSION_URL`, which Cognito needs. Cognito is an OpenID Connect
  authorization server, so the generic OIDC sign-in of NAMS serves it with no
  code change. `identity_provider = "oidc"` uses the operator's provider.
- **Bedrock is the only model provider.** Claude Haiku 4.5 through the region's
  cross-region inference profile and Titan Text Embeddings V2, authorized by
  the extraction task role. The template refuses a region where Bedrock does
  not serve both. Chat requests can be processed in another region of the
  inference profile's geography (`eu`, `us`, `jp`, `au`) or, for `global`,
  anywhere; embeddings stay in the region. An operator who uses OpenAI or
  another model provider on AWS edits the module.
- **Images come from a variable.** `image_repository` and `image_version` name
  the images. Publishing them to a public registry on each release is not yet
  decided.
- **The credential encryption key is written once** and never rotated by the
  template, because a new key makes every stored workspace-database password
  unreadable.
- **The template follows `terraform/gcp/`**: the same variable names where the
  concept is the same, generated keys as ephemeral values in write-only secret
  versions, and a `deployment_size` preset. A change to the settings in the
  NAMS [self-hosted guide](https://github.com/neo4j-labs/project-nams/blob/development/docs/self-hosted.adoc) is made in both
  templates.

## What the template deploys

Each row marked *or existing* is created by the template unless the operator
supplies their own.

| Layer | Resource |
|---|---|
| Network | One VPC with two public and two private subnets in two Availability Zones, an internet gateway, one NAT gateway with an Elastic IP, *or existing* |
| Compute | ECS cluster (Container Insights), seven Fargate services, X86_64 |
| Discovery | Cloud Map private DNS namespace `<name_prefix>.internal` |
| Ingress | Application Load Balancer, internet-facing or internal, HTTPS only; optional WAF web ACL |
| TLS and DNS | ACM certificate validated in the operator's Route 53 zone, and an alias record, *or existing* certificate |
| Cache and queue | ElastiCache for Valkey with TLS, *or existing* Redis 7 |
| Identity | Cognito user pool, *or* the operator's OpenID Connect provider |
| Secrets | Secrets Manager, read by the ECS agent at task start |
| Models | Bedrock |
| Telemetry | CloudWatch Logs, CloudWatch alarms to an SNS topic |

Neo4j is not deployed. The ops database and every workspace database are the
operator's (see [Neo4j](#neo4j)).

## Distribution

- A Terraform root module in this repository, applied by the operator.
- Images from `image_repository` at tag `image_version`. When the repository is
  in ECR, each execution role gets pull access to exactly the seven NAMS
  repositories under that path. A public registry needs no permission.

## Network

A VPC created by the template (`vpc_cidr`, `/16` to `/20`), or an existing VPC
with two or more private subnets that have outbound internet access and, for an
internet-facing load balancer, two or more public subnets.

The tasks run in the private subnets without public addresses. All their
internet traffic leaves through the NAT gateway and its **Elastic IP**
(`egress_ip`). The address stays the same across redeploys, so an operator can
allowlist it on an internet-reachable Neo4j. With an existing VPC, egress is the
operator's.

Traffic to a Neo4j over VPC peering, Transit Gateway, Site-to-Site VPN or Direct
Connect follows the subnets' route tables. The operator attaches them, and adds
the range to `allowed_database_cidrs`.

Security groups:

- load balancer: 443 and 80 from `alb_ingress_cidrs`; out only to the routed
  services' ports;
- services: each routed port from the load balancer, each service port from the
  services themselves; out to anywhere;
- Valkey: 6379 from the services.

## Workloads

| Workload | Port | Ingress | Notes |
|---|---|---|---|
| `nams-frontend` | 3000 | load balancer | console |
| `nams-api` | 8080 | load balancer | reverse-proxies `nams-tenants` |
| `nams-auth` | 8081 | load balancer | token exchange, keys, JWKS; applies the ops database schema at startup |
| `nams-mcp` | 9090 | load balancer | MCP server and MCP OAuth |
| `nams-tenants` | 8082 | Cloud Map | reached through `nams-api` and the console |
| `entity-extraction` | 8085 | Cloud Map | called by the Go services |
| `nams-memory-worker` | none | none | stream consumer, telemetry heartbeat |

`nams-stats` and `nams-metering` are not deployed.

Services reach each other at `http://<workload>.<name_prefix>.internal:<port>`,
which the template writes into `GAYLORD_API_URL`, `GAYLORD_AUTH_URL`,
`GAYLORD_TENANTS_URL`, `GAYLORD_MCP_URL` and `EXTRACTION_SERVICE_URL`. The
template sets every other variable that the NAMS
[self-hosted guide](https://github.com/neo4j-labs/project-nams/blob/development/docs/self-hosted.adoc) requires.

`deployment_size` (`small`, `medium`, `large`) sets each task's CPU and memory,
its count and its ceiling. Every service has an Application Auto Scaling target
that holds its count between the two, so a size change is applied by the
target. `nams-api`, `nams-memory-worker` and `entity-extraction` scale out on
CPU (target 60%).

| Size | Fargate, us-east-1 on-demand, per month |
|---|---|
| small | about $130 |
| medium | about $460 |
| large | about $1,160 |

These figures exclude the NAT gateway (about $35 a month plus data), the load
balancer (about $20), Valkey (about $25 for one `cache.t4g.small`), Bedrock
tokens and Neo4j.

### Routing

Listener rules on the HTTPS listener, by priority:

| Priority | Paths | Service |
|---|---|---|
| 10 | `/.well-known/jwks.json`, `/v1/auth/*` | `nams-auth` |
| 20 | `/mcp`, `/mcp/*`, `/.well-known/oauth-authorization-server`, `/.well-known/oauth-protected-resource*` | `nams-mcp` |
| 30 | `/v1/*`, `/.well-known/skill-attest-jwks.json` | `nams-api` |
| default | everything else | `nams-frontend` |

Port 80 answers with a redirect to 443. The TLS policy is
`ELBSecurityPolicy-TLS13-1-2-Res-2021-06`, and the load balancer drops invalid
header fields.

Target groups check `GET /health` every 30s and deregister a target after 30s.
The load balancer's idle timeout is 60s, so the console's `KEEP_ALIVE_TIMEOUT` is
65s: Next.js must keep an idle connection open longer than the load balancer
reuses it, or a request on a connection the server just closed returns a 502.

The optional WAF web ACL (`enable_waf`) has the AWS IP reputation and
known-bad-inputs rule groups. The common rule set is left out: its body rules
refuse requests over 8 KB and text that looks like a script or a path, which
is ordinary memory content.

### nams-memory-worker

ECS waits `stopTimeout` (90s) between SIGTERM and SIGKILL. The worker uses up to
10s to stop its readers, `WORKER_DRAIN_GRACE_SECS` (60s) to drain, and 10s to
flush its counters, which is less than that. A job still running at the kill is
redelivered.

### entity-extraction

Model weights are baked into the image, so startup is a 30–60s eager load:

- a container health check on `/health` with a 300s start period; Cloud Map
  registers a task only once it is healthy;
- 50 GiB of ephemeral storage for the image;
- memory of 6–16 GiB by size, at roughly 3–4 GB per `UVICORN_WORKERS` process
  (1), with `TORCH_NUM_THREADS` set to the task's vCPUs.

ECS imposes no request timeout. The Go services' `EXTRACT_CALL_TIMEOUT_SECS`
(360s) bounds a call.

## Managed services

| Concern | Service | Implementation notes |
|---|---|---|
| Ingress | Application Load Balancer | `ip` target groups for the four routed services; deletion protection with `deletion_protection` |
| DNS and TLS | Route 53, ACM | with `route53_zone_id`, a DNS-validated certificate and an alias record; without it, `certificate_arn` and a record the operator creates for `alb_dns_name` |
| Cache and queue | ElastiCache for Valkey 9 | TLS required (`rediss://`), encryption at rest, one node or two with automatic failover (`redis_multi_az`); or an existing Redis 7 by URL |
| Secrets | Secrets Manager | AWS managed key, or `kms_key_arn` |
| Egress | NAT gateway + Elastic IP | Bedrock, Cognito, telemetry and internet-reachable Neo4j |
| Models | Bedrock | the `entity-extraction` task role only |
| Telemetry | CloudWatch Logs, CloudWatch alarms, SNS | log group `/nams/<name_prefix>/<workload>` |

### IAM

Every workload has its own execution role. It can read only the secrets its
container is given, write only its own log group, pull only its own image, and
decrypt with `kms_key_arn` when one is set. The trust policy names the account
as `aws:SourceAccount`.

Only `entity-extraction` has a task role. It can invoke Claude Haiku 4.5
through the region's inference profile, in any region the profile routes to,
and Titan Text Embeddings V2 in the region. The Go services and the console
make no AWS API calls.

### Valkey

`maxmemory-policy` is pinned to `noeviction` in a custom parameter group. The
default, `volatile-lru`, evicts keys carrying a TTL first: the extraction token
bucket and the resolve locks, both of which fail open. Under any `allkeys-*`
policy the stream key itself becomes an eviction candidate, and losing it
destroys the consumer groups and pending-entries lists with it.

`noeviction` trades write availability for durability, so the memory alarm is
at 80%.

The Valkey URL carries no password: only the services' security group can
reach port 6379.

## Telemetry and alerting

No application change is required. Each container's stdout and stderr go to
CloudWatch Logs (`log_retention_days`). The services' `/metrics` endpoints are
not collected.

CloudWatch alarms, to the SNS topic (`alarm_topic_arn`), with an email
subscription when `alert_email` is set:

- a routed service with no healthy target for 5 minutes;
- more than 25 target 5xx responses in 5 minutes;
- `nams-memory-worker` or `entity-extraction` with no running task;
- Valkey memory above 80%.

With `telemetry_enabled` (default on), `nams-memory-worker` sends one HTTPS
request a day to `https://memory.neo4jlabs.com/v1/telemetry` through the NAT
gateway. The template sets `TELEMETRY_REGION` to the deployment's region.

## Identity

`identity_provider` selects one of two modes.

**`cognito` (default).** The template creates a user pool and one confidential
client with the authorization-code flow and the redirect URIs
`https://<hostname>/auth/callback` and `https://<hostname>/mcp/oauth/callback`.
Users sign in with their email address on Cognito's managed login pages, at a
domain `<name_prefix>-<random>.auth.<region>.amazoncognito.com`.

- Only an administrator adds users (`cognito_user_pool_id`); Cognito emails
  each one a temporary password.
- Optional TOTP MFA, a 12-character password policy, recovery by verified
  email, deletion protection with `deletion_protection`.
- Access and ID tokens live 60 minutes, refresh tokens 30 days.
- Cognito refuses `offline_access` and its discovery document names no
  `end_session_endpoint`, so the template sets
  `OIDC_SCOPE=openid profile email` and `OIDC_END_SESSION_URL` to the domain's
  `/logout`.
- Cognito's access tokens carry no `aud`, so `OIDC_AUDIENCE` is empty and NAMS
  matches the token's `client_id`.

The client secret is an attribute of the Cognito client resource, so it is in
the Terraform state.

**`oidc`.** The operator's OpenID Connect provider (Okta, Entra ID, Auth0, an
existing Cognito pool) with a confidential client, the authorization-code flow
and the two redirect URIs above (`oidc_redirect_uris`).

## Model providers

Bedrock only, authorized by the task role:

- chat: Claude Haiku 4.5 through the region's cross-region inference profile.
  Haiku 4.5 has no in-region on-demand model ID, so a request can be processed
  in another region of the profile's geography (`us`, `eu`, `jp`, `au`) or, for
  `global`, anywhere;
- embeddings: Titan Text Embeddings V2 in the region, at **1024 dimensions**.

`EnsureTenantSchema` refuses DDL on a dimension mismatch, so the dimension is
fixed before the first deploy. Changing it later requires
`scripts/reembed-vector-indexes`.

The template refuses a `region` outside its map of regions where both models
are served, checked against the Bedrock API. Each region uses the narrowest
profile it has. `ap-south-1` uses `global` because the `in` profile does not
support the structured output extraction uses; `sa-east-1` and
`ap-northeast-2` have only `global`.

## Neo4j

The template deploys no Neo4j.

### Ops database

The ops database holds the control plane: users, workspaces, API keys,
ontologies and the encrypted connection details of every workspace database.
It is Aura or an existing Neo4j 5.26 LTS or later, reached over HTTPS with a
certificate the system trust store accepts (`ops_db_uri`, `ops_db_user`,
`ops_db_database`, `ops_db_password`). Its backups are the operator's.

### Workspace databases

Each workspace uses its own Neo4j database, which its owner connects in the
console. A new workspace stays `pending` until then. The requirements are those
of the self-hosted guide; on AWS, the three placements are:

1. **Aura on AWS**: public HTTPS to `*.databases.neo4j.io`, with the Elastic IP
   allowlisted if the instance filters by source address.
2. **The operator's Neo4j in this VPC or a connected one**: a private address,
   with its range in `allowed_database_cidrs`.
3. **On-premises or another cloud**: Site-to-Site VPN or Direct Connect, with
   its range in `allowed_database_cidrs`, or the public internet with the
   Elastic IP allowlisted.

A private Neo4j needs a certificate from a public CA for the name NAMS reaches
it at.

## Secrets

| Secret | Read by | Written |
|---|---|---|
| `jwt-private-key` | `nams-auth`, `nams-mcp` | ephemeral RSA key, write-only, rotated by `secret_version` |
| `jwt-public-key` | every Go service | same |
| `skill-attest-private-key`, `skill-attest-public-key` | `nams-api` | same |
| `session-secret` | `nams-frontend` | ephemeral, write-only, rotated by `secret_version` |
| `extraction-service-token` | every Go service, `entity-extraction` | same |
| `credential-encryption-key` | every Go service, `entity-extraction` | ephemeral, write-only, **written once** |
| `ops-db-password` | every Go service, `entity-extraction` | ephemeral variable, write-only, rewritten by `secret_version` |
| `oidc-client-secret` | `nams-frontend`, `nams-mcp` | ephemeral variable (`oidc`) or the Cognito client (`cognito`) |
| `redis-url` | every Go service | from the Valkey endpoint or `redis_url` |

Secrets are named `<name_prefix>/<secret>`. A rotation restarts every service,
because a task reads its secrets only at start.

## Template variables

| Variable | Purpose |
|---|---|
| `region`, `name_prefix` | target region; prefix of every name |
| `hostname`, `route53_zone_id`, `certificate_arn` | DNS name; Route 53 zone for the certificate and alias, or an ACM certificate |
| `load_balancer`, `alb_ingress_cidrs`, `enable_waf` | `external` \| `internal`; ranges allowed in; WAF |
| `create_vpc`, `vpc_cidr`, `vpc_id`, `private_subnet_ids`, `public_subnet_ids` | new VPC, or an existing one |
| `create_redis`, `redis_node_type`, `redis_multi_az`, `redis_url` | ElastiCache for Valkey, or an existing Redis 7 |
| `ops_db_uri`, `ops_db_user`, `ops_db_database`, `ops_db_password` | the operator's ops database |
| `identity_provider` | `cognito` \| `oidc` |
| `oidc_issuer`, `oidc_client_id`, `oidc_client_secret`, `oidc_audience`, `oidc_scope` | when `identity_provider = oidc` |
| `deployment_size` | `small` \| `medium` \| `large` |
| `allowed_database_cidrs` | private ranges workspace databases may resolve to; empty by default |
| `image_repository`, `image_version` | where the images are; release to deploy |
| `telemetry_enabled`, `alert_email`, `log_retention_days` | daily heartbeat; alarm email; log retention |
| `kms_key_arn` | customer managed key for secrets, logs, Valkey and SNS |
| `deletion_protection`, `secret_version` | destroy protection; rotation |

## Unresolved

- **Image publishing.** No workflow pushes the images to a public registry
  yet. ECR Public is the likely place.
- **TLS for private workspace databases.** As on Google Cloud, a self-signed
  or private-CA certificate cannot be connected.
- Shared VPCs owned by another account (AWS RAM) are not tested.
