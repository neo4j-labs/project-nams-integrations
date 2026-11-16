# NAMS on Google Cloud: infrastructure

`terraform/gcp` deploys NAMS in self-hosted mode (`NAMS_DEPLOYMENT=self-hosted`)
into one Google Cloud project and region. It needs NAMS 2.3.0 or later.

Diagram: `infrastructure.drawio`.

## Resources

| Layer | Resources |
|---|---|
| APIs | Vertex AI, Compute Engine, Cloud Logging, Memorystore, Cloud Monitoring, Network Connectivity, Cloud Run, Secret Manager, Service Consumer Management, and Certificate Manager with the internal load balancer. They stay enabled after `terraform destroy`. |
| Network | A VPC with one regional subnet (`create_vpc`), or an existing VPC and subnet. A Cloud Router and Cloud NAT with a reserved static IP. A proxy-only subnet with the internal load balancer. |
| Compute | Six Cloud Run services and one Cloud Run worker pool, each with its own service account. |
| Ingress | A global external Application Load Balancer with serverless NEGs, a Google-managed certificate and an HTTP-to-HTTPS redirect, or (`load_balancer = "internal"`) a regional internal Application Load Balancer with a Certificate Manager certificate. An optional Cloud Armor policy. |
| DNS | An A record for `hostname` in an existing Cloud DNS zone (`dns_zone`, or `private_dns_zone` with the internal load balancer). With the internal load balancer, the certificate's DNS authorization record in `dns_zone`. Either or both can be left to the operator. |
| Cache and queue | Memorystore for Valkey over Private Service Connect (`create_redis`), or an existing Redis 7. |
| Secrets | Secret Manager. |
| Alerting | A Cloud Monitoring email channel and alert policies, when `alert_email` is set. |

The template deploys no Neo4j and no identity provider. The ops database, every
workspace database and the OpenID Connect provider are the operator's.

## Network

The created VPC has one subnet in `region` (`subnet_cidr`, `10.10.0.0/24` by
default) with Private Google Access on. With `create_vpc = false`, the template
uses `network` and `subnetwork`, which must be in the same project; the subnet
must be `/26` or larger.

Every service and the worker pool use Direct VPC egress into the subnet with
all traffic routed through the VPC. Calls between services therefore count as
internal traffic, and internet traffic leaves through Cloud NAT. NAT uses only
the reserved address (`egress_ip` output), so the source address of every
outbound connection stays the same across redeploys.

Traffic to a network attached by Cloud VPN or Interconnect follows Cloud Router
routes and does not pass through NAT. The operator attaches the VPN or
Interconnect.

With `load_balancer = "internal"`, the template reserves the load balancer's
address in the service subnet and creates the proxy-only subnet
(`REGIONAL_MANAGED_PROXY`) that every regional Envoy load balancer in a region
and network shares, at `proxy_subnet_cidr` (`10.10.2.0/23` by default). With
`proxy_subnet_cidr = ""` it uses the one the network already has in `region`.

The template creates no firewall rules. Cloud Run receives traffic only through
the load balancer and its `run.app` URLs.

## Workloads

| Workload | Cloud Run resource | Port | Ingress | Request timeout | Concurrency | Startup probe |
|---|---|---|---|---|---|---|
| `nams-frontend` | service | 3000 | internal and load balancer | 60s | 80 | TCP (Cloud Run default) |
| `nams-auth` | service | 8081 | internal and load balancer | 60s | 80 | `GET /health`, 60s |
| `nams-api` | service | 8080 | internal and load balancer | 300s | 80 | `GET /health`, 60s |
| `nams-mcp` | service | 9090 | internal and load balancer | 300s | 80 | `GET /health`, 60s |
| `nams-tenants` | service | 8082 | internal | 60s | 80 | `GET /health`, 60s |
| `entity-extraction` | service | 8085 | internal | 600s | 4 | `GET /health`, 300s |
| `nams-memory-worker` | worker pool | none | none | none | none | none |

With `load_balancer = "internal"`, the four services behind the load balancer
take internal traffic only.

Every service:

- has the invoker IAM check off, so callers need no Google ID token and the
  ingress setting decides who reaches it. A project that enforces the
  organization policy `constraints/run.managed.requireInvokerIam` refuses that
  setting, so the plan reads the project's effective policy and fails when it
  is enforced or cannot be read. The access token used for the read is stored
  in state. `check_invoker_iam_policy = false` skips it;
- has CPU always allocated and startup CPU boost on;
- reaches the other services at their `run.app` URLs, which the template writes
  into `NAMS_AUTH_URL`, `NAMS_TENANTS_URL`, `NAMS_API_URL`,
  `NAMS_MCP_URL` and `EXTRACTION_SERVICE_URL`.

Services scale between their minimum and maximum instance counts with Cloud
Run autoscaling. The worker pool runs a fixed instance count.

`deployment_size` sets CPU, memory and instance counts:

| Size | Services (each) | `entity-extraction` | `nams-memory-worker` |
|---|---|---|---|
| `small` (default) | 1 vCPU, 1 GiB, 1 to 3 instances | 2 vCPU, 6 GiB, 1 to 2 instances | 1 instance, 1 vCPU, 1 GiB |
| `medium` | 1 vCPU, 2 GiB, 1 to 6 instances | 4 vCPU, 12 GiB, 2 to 4 instances | 2 instances, 2 vCPU, 2 GiB |
| `large` | 2 vCPU, 4 GiB, 2 to 10 instances | 8 vCPU, 16 GiB, 3 to 8 instances | 4 instances, 2 vCPU, 4 GiB |

`entity-extraction` runs one process (`UVICORN_WORKERS=1`) with
`TORCH_NUM_THREADS` set to its vCPU count. Its model weights are in the image
and load in 30 to 60 seconds, which the 300s startup probe covers. Cloud Run's
writable file system is in memory, so files the service writes count against
its memory limit.

Cloud Run allows 10 seconds between SIGTERM and SIGKILL. The template sets
`WORKER_DRAIN_GRACE_SECS=8`, so the worker releases its locks before the kill.
An extraction that is still running at the kill is redelivered to another
consumer.

With `deletion_protection` (default `true`), `terraform destroy` refuses to
delete the services, the worker pool and Memorystore.

## Load balancer

With `load_balancer = "external"`, the default, the load balancer is global and
external (`EXTERNAL_MANAGED`), on one reserved global address. Port 443
terminates TLS with a Google-managed certificate for `hostname`, which becomes
active up to an hour after `hostname` resolves to the address.

With `load_balancer = "internal"`, it is a regional internal Application Load
Balancer (`INTERNAL_MANAGED`) in `region`, on one reserved internal address in
the service subnet, reachable from the VPC and networks connected to it. Port
443 terminates TLS with a regional Certificate Manager certificate for
`hostname`. A regional certificate supports only DNS authorization, so the
certificate is issued once its `PER_PROJECT_RECORD` CNAME is published in
public DNS.

Port 80 answers with a 301 redirect to HTTPS, and `load_balancer_ip` is the
address, in both cases.

With the external load balancer, `dns_zone` holds the A record for `hostname`.
With the internal one, `private_dns_zone` holds the A record, and `dns_zone`, a
public zone, holds the certificate's authorization CNAME. Each zone must be in
`project_id` and contain `hostname`. Without a zone, the operator creates the
record: `hostname` pointing at `load_balancer_ip`, or the
`certificate_dns_record` output in public DNS.

The URL map routes by path rules, and the longest matching path wins:

| Paths | Service |
|---|---|
| `/v1/auth/*`, `/.well-known/jwks.json` | `nams-auth` |
| `/mcp`, `/mcp/*`, `/.well-known/oauth-authorization-server`, `/.well-known/oauth-protected-resource`, `/.well-known/oauth-protected-resource/*` | `nams-mcp` |
| `/v1/*`, `/.well-known/skill-attest-jwks.json` | `nams-api` |
| everything else | `nams-frontend` |

Each routed service has one serverless NEG and one backend service, global or
regional, with request logging on. With `enable_cloud_armor`, a Cloud Armor
policy with a single allow-all rule, regional for the internal load balancer,
is attached to the four backend services; the operator adds rules to it.

## Memorystore

With `create_redis`, the template creates a service connection policy for
Memorystore on the network and a Valkey instance in cluster-disabled mode with
one shard:

| `deployment_size` | Node type | Replicas |
|---|---|---|
| `small` | `SHARED_CORE_NANO` | 0 |
| `medium`, `large` | `STANDARD_SMALL` | 1 |

`maxmemory-policy` is `noeviction`: when the instance is full, writes fail and
no key is evicted. The services reach the primary endpoint at a `redis://` URL
through Private Service Connect, from inside the VPC only, without TLS or AUTH.

With `create_redis = false`, `redis_url` names an existing Redis 7 that the
subnet can reach.

## Secrets

Each workload's service account can read only the secrets its container is
given. Cloud Run reads the `latest` version of each secret when an instance
starts.

| Secret | Read by | Value |
|---|---|---|
| `jwt-private-key` | `nams-auth`, `nams-mcp` | generated RSA 3072-bit key |
| `jwt-public-key` | the Go workloads | its public key |
| `skill-attest-private-key`, `skill-attest-public-key` | `nams-api` | generated RSA 3072-bit key pair, PKCS #8 |
| `session-secret` | `nams-frontend` | generated, 64 characters |
| `extraction-service-token` | the Go workloads, `entity-extraction` | generated, 48 characters |
| `credential-encryption-key` | the Go workloads, `entity-extraction` | generated, 32 bytes; encrypts the stored workspace database passwords |
| `ops-db-password` | the Go workloads, `entity-extraction` | `ops_db_password` |
| `oidc-client-secret` | the Go workloads, `nams-frontend` | `oidc_client_secret` |
| `openai-api-key` | `entity-extraction` | `openai_api_key`, when `llm_provider = "openai"` |
| `redis-url` | the Go workloads | the Memorystore endpoint, or `redis_url` |

The Go workloads are `nams-auth`, `nams-api`, `nams-mcp`, `nams-tenants` and
`nams-memory-worker`. Secret names carry `name_prefix` (`nams-jwt-private-key`).
Replication is automatic, with Google-managed encryption keys.

Every secret except `redis-url` is written as a write-only version from an
ephemeral value or an ephemeral variable, so its value is in neither the
Terraform state nor a plan file. A higher `secret_version` writes new versions
of all of them except `credential-encryption-key`, which is written once: a new
key cannot decrypt the stored workspace database passwords. `redis-url` is an
ordinary secret version, and its value is in the state.

## Identity

Users sign in through the operator's OpenID Connect provider (`oidc_issuer`,
`oidc_client_id`, `oidc_client_secret`) with a confidential client, the
authorization-code flow and two redirect URIs:

- `https://<hostname>/auth/callback` (console)
- `https://<hostname>/mcp/oauth/callback` (`nams-mcp`)

Every account that the provider lets sign in to the client gets a NAMS account
and a workspace.

The template passes these provider settings to the services:

| Variable | Setting | Effect |
|---|---|---|
| `oidc_audience` | `OIDC_AUDIENCE` | the access-token audience; empty matches the client ID |
| `oidc_scope` | `OIDC_SCOPE` | console scopes; empty means `openid profile email offline_access` |
| `oidc_use_id_token` | `OIDC_USE_ID_TOKEN` | NAMS reads the user from the ID token, and the console sends the ID token to the backends; `oidc_audience` must then be empty |
| `oidc_local_logout` | `OIDC_LOCAL_LOGOUT` | sign-out ends the console session only |
| `oidc_authorization_params` | `OIDC_AUTHORIZATION_PARAMS` | extra query parameters for the console's sign-in request |

For Google accounts, the client is a Google OAuth web client whose consent
screen has the Internal audience, and the settings are:

| Variable | Value |
|---|---|
| `oidc_issuer` | `https://accounts.google.com` |
| `oidc_scope` | `openid profile email` |
| `oidc_use_id_token` | `true` |
| `oidc_local_logout` | `true` |
| `oidc_authorization_params` | `access_type=offline&prompt=consent` |

With these settings, the console's bearer is the Google ID token. It expires an
hour after issue, and signing out of the console does not sign the user out of
Google.

`JWT_ISSUER` is the console origin.

## Model providers

`llm_provider` selects the provider for `entity-extraction`.

**`vertex` (default).** `entity-extraction` authenticates as its service
account, which holds `roles/aiplatform.user` on the project. No key exists.

- Chat: `vertex_chat_model` (default `gemini-3.1-flash-lite`) at
  `vertex_chat_location` (default `global`). On the global endpoint, a request
  can be processed outside `region`.
- Embeddings: `gemini-embedding-001` in `region`.

**`openai`.** `entity-extraction` calls the OpenAI API through Cloud NAT with
`openai_api_key`.

`EMBEDDING_DIMENSIONS` is `1536` for both providers. NAMS does not change the
dimension of a workspace database's existing vector indexes, so another
dimension means re-embedding every workspace database.

## Neo4j

### Ops database

The ops database holds users, workspaces, API keys, ontologies and the
encrypted connection details of every workspace database. It is Aura or Neo4j
5.26 LTS or later, reached over HTTPS with a certificate that the system trust
store accepts (`ops_db_uri`, `ops_db_user`, `ops_db_database`,
`ops_db_password`). Its backups are the operator's.

### Workspace databases

Each workspace uses its own Neo4j database, which the workspace owner connects
in the console. A workspace stays `pending` until its database is connected.
A workspace database must:

- run Neo4j 5.26 LTS or later (Aura, Enterprise or Community) with HTTPS on;
- be given as `neo4j+s://host:7473`, with the HTTPS port (Aura URIs need no
  port). NAMS uses the Query API over HTTPS and never Bolt;
- have a certificate from a public CA for the name NAMS connects to. A
  self-signed or private-CA certificate is refused;
- resolve to a public address, or to a private address inside
  `allowed_database_cidrs`. Loopback, link-local and metadata addresses and the
  ops database's host are always refused;
- have APOC Core, for workspace export and import only.

It can be:

1. Aura, over public HTTPS to `*.databases.neo4j.io`.
2. The operator's Neo4j in the VPC, or in a peered VPC, with its range in
   `allowed_database_cidrs`.
3. On-premises or in another cloud, over Cloud VPN or Interconnect with its
   range in `allowed_database_cidrs`, or over the internet with `egress_ip`
   allowlisted.

## Telemetry and alerting

Cloud Run sends each container's stdout and stderr to Cloud Logging. NAMS
writes JSON log lines, filtered by `jsonPayload.level`. The load balancer logs
every request. Cloud Run, the load balancer and Memorystore report their
built-in metrics to Cloud Monitoring.

With `alert_email`, the template creates an email notification channel and
these alert policies:

- more than 25 load balancer responses with a 5xx status in 5 minutes;
- a Cloud Run service or the worker pool with no running instance, or no
  instance metric, for 10 minutes;
- Memorystore memory above 80% for 10 minutes, when the template creates it.

With `telemetry_enabled` (default `true`), `nams-memory-worker` sends one HTTPS
request a day to `https://memory.neo4jlabs.com/v1/telemetry` through Cloud NAT,
with `TELEMETRY_REGION` set to `region`.

## Variables

| Variable | Purpose |
|---|---|
| `project_id`, `region` | target project and region |
| `name_prefix` | prefix of every resource name, 2 to 15 characters; default `nams` |
| `hostname` | DNS name the console, REST API and MCP server are served on |
| `dns_zone` | public Cloud DNS zone for `hostname`'s A record (external load balancer) or the certificate's authorization record (internal); empty creates none |
| `load_balancer` | `external` (default) or `internal` |
| `private_dns_zone` | private Cloud DNS zone for `hostname`'s A record with the internal load balancer; empty creates none |
| `proxy_subnet_cidr` | range of the internal load balancer's proxy-only subnet; `""` uses the network's existing one |
| `image_repository`, `image_version` | Artifact Registry path of the NAMS images, and the tag to deploy |
| `deployment_size` | `small`, `medium` or `large` |
| `create_vpc`, `network`, `subnetwork`, `subnet_cidr` | a new VPC and subnet, or an existing one |
| `create_redis`, `redis_url` | Memorystore, or an existing Redis 7 |
| `ops_db_uri`, `ops_db_user`, `ops_db_database`, `ops_db_password` | the ops database |
| `oidc_issuer`, `oidc_client_id`, `oidc_client_secret` | the OpenID Connect provider and client |
| `oidc_audience`, `oidc_scope`, `oidc_use_id_token`, `oidc_local_logout`, `oidc_authorization_params` | provider settings (see [Identity](#identity)) |
| `allowed_database_cidrs` | private ranges a workspace database may resolve to; empty by default |
| `llm_provider`, `vertex_chat_model`, `vertex_chat_location`, `openai_api_key` | model provider |
| `enable_cloud_armor` | Cloud Armor policy on the load balancer |
| `telemetry_enabled` | daily heartbeat |
| `alert_email` | alert notification address; empty creates no alerting |
| `deletion_protection` | destroy protection for Cloud Run and Memorystore; default `true` |
| `check_invoker_iam_policy` | read the effective `run.managed.requireInvokerIam` policy at plan time; default `true` |
| `secret_version` | raise to write new secret versions |

`ops_db_password`, `oidc_client_secret` and `openai_api_key` are ephemeral
variables.

## Outputs

| Output | Value |
|---|---|
| `url` | console URL |
| `mcp_url` | MCP server URL (`<url>/mcp`) |
| `load_balancer_ip` | load balancer address, internal with the internal load balancer, for `hostname`'s A record without a zone |
| `certificate_dns_record` | with the internal load balancer, the certificate's DNS authorization record, to publish in public DNS without `dns_zone` |
| `egress_ip` | NAT address, for allowlists |
