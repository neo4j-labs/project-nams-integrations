# NAMS on AWS: infrastructure

`terraform/aws` deploys NAMS in self-hosted mode (`NAMS_DEPLOYMENT=self-hosted`)
on ECS Fargate in one AWS account and region. It needs NAMS 2.2.0 or later.

Diagram: `infrastructure.drawio`.

## Resources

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

The template deploys no Neo4j. The ops database and every workspace database
are the operator's (see [Neo4j](#neo4j)).

## Images

Images come from `image_repository` at tag `image_version`. When the repository
is in ECR, each execution role gets pull access to exactly the seven NAMS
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

Services reach each other at `http://<workload>.<name_prefix>.internal:<port>`,
which the template writes into `NAMS_API_URL`, `NAMS_AUTH_URL`,
`NAMS_TENANTS_URL`, `NAMS_MCP_URL` and `EXTRACTION_SERVICE_URL`. The
template sets every other variable a self-hosted deployment requires
(`services.tf`).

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
The load balancer's idle timeout is 60s. The console's `KEEP_ALIVE_TIMEOUT` is
65s, so the console keeps an idle connection open longer than the load balancer
reuses it.

The optional WAF web ACL (`enable_waf`) has the AWS IP reputation and
known-bad-inputs rule groups.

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

Only `entity-extraction` has a task role. It can invoke Claude Haiku 5.5
through the region's inference profile, in any region the profile routes to,
and Titan Text Embeddings V2 in the region. The Go services and the console
make no AWS API calls.

### Valkey

`maxmemory-policy` is `noeviction`, set in a custom parameter group: when the
node is full, writes fail and no key is evicted. The memory alarm is at 80%.

The Valkey URL carries no password: only the services' security group can
reach port 6379.

## Telemetry and alerting

Each container's stdout and stderr go to CloudWatch Logs
(`log_retention_days`).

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

- chat: Claude Haiku 5.5 through the region's cross-region inference profile.
  Haiku 5.5 has no in-region on-demand model ID, so a request can be processed
  in another region of the profile's geography (`us`, `ca`, `eu`, `jp`, `au`)
  or, for `global`, anywhere;
- embeddings: Titan Text Embeddings V2 in the region, at **1024 dimensions**.

NAMS refuses to change the dimension of a workspace database's existing vector
indexes, so the dimension is fixed before the first deploy. Changing it later
means re-embedding every workspace database.

The template refuses a `region` outside its map of regions where both models
are served. Each region uses the narrowest inference profile it has;
`ap-south-1`, `sa-east-1` and `ap-northeast-2` have only `global`, and
`ca-central-1` uses `ca`, which stays in Canada.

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
console. A new workspace stays `pending` until then. Requirements:

- Neo4j 5.26 LTS or later (Aura, Enterprise or Community) with HTTPS enabled;
  the latest calendar release is recommended.
- The URI carries the HTTPS port, `neo4j+s://host:7473`. NAMS speaks the Query
  API over HTTPS, never Bolt; Aura URIs need no port.
- A private address must lie in `allowed_database_cidrs`. Loopback,
  link-local, the metadata addresses and the ops database's host are refused
  regardless.
- APOC Core only for workspace export and import.

On AWS, the three placements are:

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
