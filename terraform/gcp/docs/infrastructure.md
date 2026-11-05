# NAMS self-hosted on Google Cloud

A Terraform template (`terraform/gcp/`) that an operator applies to their own
Google Cloud project to run NAMS on Cloud Run, in the self-hosted mode of NAMS
[ADR-0022](https://github.com/neo4j-labs/project-nams/blob/development/docs/adr/0022-self-hosted-deployment.md)
(`NAMS_DEPLOYMENT=self-hosted`), with private workspace databases from
[ADR-0023](https://github.com/neo4j-labs/project-nams/blob/development/docs/adr/0023-private-workspace-databases.md).

Diagram: `infrastructure.drawio`.

Status: v1 proposed. Needs NAMS images with the Vertex AI provider and the
OIDC provider settings below (neo4j-labs/project-nams#PRGCP).

## Decisions

- **Cloud Run, Memorystore, Secret Manager and Cloud NAT** behind an
  Application Load Balancer. Neo4j is not part of the template: the ops
  database and every workspace database stay the operator's.
- **One login path, with three provider settings.** The template signs users
  in through the operator's OpenID Connect provider, as every NAMS deployment
  does. Three cloud-neutral NAMS settings let that path use Google accounts:
  `OIDC_USE_ID_TOKEN`, `OIDC_LOCAL_LOGOUT` and `OIDC_AUTHORIZATION_PARAMS`
  (see [Identity](#identity) and the NAMS
  [self-hosted guide](https://github.com/neo4j-labs/project-nams/blob/development/docs/self-hosted.adoc)).
- **Vertex AI is the default model provider.** `LLM_PROVIDER=vertex` runs chat
  on Gemini and embeddings on `gemini-embedding-001`, authenticated by the
  service's own identity, with no key. Gemini 3 is served only from Vertex's
  global endpoint, so chat requests may be processed outside the deployment's
  region. Embeddings stay in the region.
- **Images come from a variable.** `image_repository` and `image_version` name
  the images. Publishing them to a public Artifact Registry repository on each
  release is follow-up work.
- **The template is a supported surface.** A change to the settings in the NAMS
  self-hosted guide is made here and in `terraform/aws/`.

## What the template deploys

Each row marked *or existing* is created by the template unless the operator
supplies their own.

| Layer | Resource |
|---|---|
| Network | One VPC and one regional subnet with Private Google Access, *or existing*; Cloud Router, Cloud NAT with a reserved static IP |
| Compute | Cloud Run: 6 services and 1 worker pool, with Direct VPC egress into the subnet |
| Ingress | Application Load Balancer with serverless NEGs, global external or regional internal, with a Google-managed certificate; optional Cloud Armor policy when external |
| Cache and queue | Memorystore for Valkey, private via PSC, *or existing* Redis 7 |
| Identity | The operator's OpenID Connect provider, such as Google accounts |
| Secrets | Secret Manager, read by Cloud Run |
| Models | Vertex AI, or OpenAI |
| Telemetry | Cloud Logging, Cloud Monitoring alert policies |

Neo4j is not deployed. The ops database and every workspace database are the
operator's (see [Neo4j](#neo4j)).

Cloud Run runs each service's instances across the zones of its region.

## Distribution

- A Terraform root module in this repository, applied by the operator with
  Terraform or Infrastructure Manager.
- Images in a public Artifact Registry repository in a Neo4j project, readable
  by `allUsers`. Each release pushes its images there; the module takes the
  release as `image_version`.

## Network

A VPC created by the template, with one regional subnet, or an existing VPC and
subnet in the same project. Direct VPC egress takes addresses from the subnet,
so it is `/26` or larger. Private Google Access is on, so the services reach
`run.app` URLs and Google APIs without leaving the VPC.

Every service and the worker pool send **all** egress through the VPC
(`vpc-egress=all-traffic`). This makes their calls to the internal services
count as internal traffic, and it sends their internet traffic through Cloud NAT
and its **reserved static IP**. The address stays the same across redeploys, so
an operator can allowlist it on an internet-reachable Neo4j.

Traffic to Neo4j over Cloud VPN or Interconnect follows Cloud Router routes and
does not pass through NAT. The operator attaches the VPN or Interconnect.

A regional internal load balancer also needs a proxy-only subnet in the region.
The template creates it, or checks that an existing VPC has one.

Cloud Run needs no ingress firewall rules: its traffic arrives only through the
load balancer and the `run.app` front end.

## Workloads

| Workload | Cloud Run resource | Ingress | Notes |
|---|---|---|---|
| `nams-frontend` | service | load balancer | console |
| `nams-api` | service | load balancer | reverse-proxies `nams-tenants` |
| `nams-auth` | service | load balancer | token exchange, keys, JWKS; applies the ops database schema at startup |
| `nams-mcp` | service | load balancer | own route, reached directly by MCP clients |
| `nams-tenants` | service | internal | reached through `nams-api` and the console |
| `entity-extraction` | service | internal | called by the worker |
| `nams-memory-worker` | worker pool | none | stream consumer, telemetry heartbeat |

`nams-stats` and `nams-metering` are not deployed.

Every service:

- runs with the invoker IAM check off. Browsers, MCP clients and the other NAMS
  services call it without Google ID tokens, so ingress settings decide who can
  reach it. The organization policy `constraints/run.managed.requireInvokerIam`
  blocks this, and the template fails early when it is enforced;
- has CPU always allocated (instance-based billing) and at least one instance,
  like the always-on Fargate tasks of the AWS deployment;
- reaches the other services at their `run.app` URLs, which the template writes
  into `GAYLORD_AUTH_URL`, `GAYLORD_TENANTS_URL`, `GAYLORD_API_URL`,
  `GAYLORD_MCP_URL` and `EXTRACTION_SERVICE_URL`. The template sets every other
  variable that the NAMS self-hosted guide requires.

Services scale with Cloud Run's own autoscaling. Worker pools do not autoscale,
so the worker runs a fixed instance count. A `deployment_size` parameter
(`small`, `medium`, `large`) sets CPU, memory, minimum and maximum instances,
and the worker count.

Routing at the load balancer, as URL map route rules with prefix matches,
ordered by priority:

| Path prefix | Service |
|---|---|
| `/v1/auth/`, `/.well-known/jwks.json` | `nams-auth` |
| `/mcp`, `/.well-known/oauth-authorization-server`, `/.well-known/oauth-protected-resource` | `nams-mcp` |
| `/v1/`, `/.well-known/skill-attest-jwks.json` | `nams-api` |
| everything else | `nams-frontend` |

`/v1/auth/` has a higher priority than `/v1/`.

### nams-memory-worker

Consumer names are `hostname + random suffix`, so instances need no
coordination. Work shards in-process by `conversation_id` across
`WORKER_CONCURRENCY` serial lanes, so an instance is sized by lane count rather
than by request rate.

Cloud Run gives an instance **10 seconds** between SIGTERM and SIGKILL.
`WORKER_DRAIN_GRACE_SECS` (20s by default) is set below that, so the drain
cancels in-flight work and releases its locks before the kill. An extraction
still running at that point is cut, and its job is redelivered. Every redeploy
of the worker pool does this.

### entity-extraction

Model weights are baked into the image, so startup is a 30–60s eager load:

- At least one instance, a startup probe whose failure threshold covers the
  load, and startup CPU boost.
- A request timeout above `EXTRACT_CALL_TIMEOUT_SECS` (360s by default).
  Cloud Run's default timeout is 300s.
- Memory sized at roughly 3–4 GB per `UVICORN_WORKERS` process, within Cloud
  Run's limit of 32 GiB and 8 vCPU per instance. Inference is serialised behind
  the module-level lock, so per-instance concurrency follows the process count.
- Cloud Run's writable file system is in memory. Any file the service writes
  at runtime counts against the instance's memory limit.

## Managed services

| Concern | Service | Implementation notes |
|---|---|---|
| Ingress | Application Load Balancer, serverless NEGs | `EXTERNAL_MANAGED` (global) or `INTERNAL_MANAGED` (regional); one serverless NEG and backend service per public service. A regional internal load balancer, its NEGs and the services share one region. Cloud Armor only on the external one |
| DNS | Cloud DNS | operator supplies the zone and hostname; a private zone for an internal load balancer |
| Cache and queue | Memorystore for Valkey | private via PSC, see below; or an existing Redis 7 by URL |
| Secrets | Secret Manager | exposed to Cloud Run as environment variables; Google-managed keys by default, CMEK optional |
| Egress | Cloud NAT + reserved static IP | OpenAI, telemetry and internet-reachable Neo4j |
| Models | Vertex AI | `roles/aiplatform.user` on the `entity-extraction` service account only |
| Telemetry | Cloud Logging, Cloud Monitoring | |

Every Cloud Run resource runs as its own service account, with access only to
its own secrets. No service-account keys are created.

### Memorystore

`maxmemory-policy` is pinned to `noeviction`. The default, `volatile-lru`,
evicts keys carrying a TTL first — which is exactly the extraction token bucket
and the resolve locks, both of which fail open. An evicting instance therefore
disables throttling and duplicate prevention while continuing to serve traffic.
Under any `allkeys-*` policy the stream key itself becomes an eviction
candidate, and losing it destroys the consumer groups and pending-entries lists
with it.

`noeviction` trades write availability for durability, so size with headroom and
bound stream growth with `XTRIM MAXLEN ~ N`.

## Telemetry and alerting

No application change is required. Cloud Run sends every container's stdout and
stderr to Cloud Logging. Cloud Run, the load balancer and Memorystore publish
their own metrics to Cloud Monitoring; the services' `/metrics` endpoints are
not collected.

Cloud Monitoring alert policies, to an email notification channel
(`alert_email`):

- more than 25 load balancer server errors in 5 minutes;
- `nams-memory-worker` or `entity-extraction` with no running instance;
- Memorystore memory above 80%.

With `telemetry_enabled` (default on), `nams-memory-worker` sends one HTTPS
request a day to `https://memory.neo4jlabs.com/v1/telemetry` through Cloud NAT.
The template sets `TELEMETRY_REGION` to the deployment's region, which the
heartbeat reports.

## Identity

Users sign in through the operator's OpenID Connect provider (Google accounts,
Okta, Entra ID, Auth0, Keycloak) with a confidential client, the
authorization-code flow and the redirect URIs
`https://<hostname>/auth/callback` (console) and
`https://<hostname>/mcp/oauth/callback` (nams-mcp). This is the single login
path of NAMS (ADR-0022). Every account the provider admits to the client gets a NAMS
account and a workspace, so the operator restricts sign-in at the provider.

**Google accounts.** The operator creates the OAuth client in the Google Cloud
console, since no API creates one, with the Internal audience so only the
organisation's accounts sign in. Google's access tokens are opaque and it has
no logout endpoint, so the module sets the three provider settings of
NAMS:

- `oidc_use_id_token` (`OIDC_USE_ID_TOKEN`): NAMS reads the user from the ID
  token, at sign-in and as the console's bearer to the backends. The ID token
  stays in the console's encrypted session cookie and expires an hour after
  issue; Google cannot revoke it earlier. `oidc_audience` must be empty.
- `oidc_local_logout` (`OIDC_LOCAL_LOGOUT`): sign-out ends the console session
  and revokes the refresh token; the Google session stays.
- `oidc_authorization_params = "access_type=offline&prompt=consent"`: Google
  issues a refresh token only with these, and `oidc_scope = "openid profile
  email"`, because Google refuses `offline_access`.

With the default sslip.io hostname, the redirect URIs depend on the load
balancer address, so the operator creates that address first (a targeted
apply), registers the URIs, then applies the rest.

## Model providers

Vertex AI by default; `llm_provider = "openai"` switches to OpenAI, so egress to
a third-party API stays open.

`llm_provider.py` gains a `vertex` branch on the `google-genai` SDK with
Application Default Credentials: the `entity-extraction` service account holds
`roles/aiplatform.user`, and no key exists. Structured output goes through
Instructor's genai integration, so the one-attempt rule and the schemas' field
validators apply as for every other provider.

Chat uses `gemini-3.1-flash-lite` (GA) on Vertex's **global** endpoint. Gemini 3
is not served from any regional or EU endpoint, so a request may be processed
outside the deployment's region. Temperature stays at Gemini 3's default of
1.0, as Google advises.

Embeddings use `gemini-embedding-001` in the deployment's region, at
**1536 dimensions**:

- Below 3072 dimensions the vectors are **not normalised**. The provider
  L2-normalises them, which Bedrock Titan v2 does server-side.
- One text per request, sent in parallel.
- `/embed` does not say whether a text is a query or a document, so every text
  uses the symmetric `SEMANTIC_SIMILARITY` task type. The API's default is
  `RETRIEVAL_QUERY`.
- The API truncates an input past 2048 tokens.
- `EnsureTenantSchema` refuses DDL on a dimension mismatch, so the dimension is
  fixed before first deploy; changing it later requires
  `scripts/reembed-vector-indexes`.

## Neo4j

The template deploys no Neo4j.

### Ops database

The ops database holds the control plane: users, workspaces, API keys,
ontologies and the encrypted connection details of every workspace database.
It is Aura or an existing Neo4j 5.26 LTS or later, reached over HTTPS with a
certificate the system trust store accepts (`ops_db_uri`, `ops_db_user`,
`ops_db_password`). Its backups are the operator's.

### Workspace databases

Each workspace uses its own Neo4j database, which the operator provides and
connects in the console; a new workspace stays `pending` until its owner does.
Requirements:

- Neo4j 5.26 LTS or later (Aura, Enterprise or Community) with HTTPS enabled;
  the latest calendar release is recommended. NAMS's Cypher uses the
  `CALL (x) { }` scope clause (5.23) and needs the Query API enabled by default
  (5.25). Below 2025.12 the server cannot stream, so the query console refuses
  a result over 16 MB instead of paging it.
- The URI carries the HTTPS port, `neo4j+s://host:7473`. NAMS speaks the Query
  API over HTTPS, never Bolt; Aura URIs need no port.
- A private address must lie in `ALLOWED_DATABASE_CIDRS` (NAMS ADR-0023). Loopback,
  link-local, the metadata address and the ops database's host are refused
  regardless.
- APOC Core only for workspace export and import.

Three placements:

1. **Aura on GCP** — public HTTPS to `*.databases.neo4j.io`. Self-serve tiers
   cover roughly ten GCP regions, so region eligibility is checked before Aura
   is recommended.
2. **Operator's Neo4j inside their VPC** — private IP, in the same VPC when the
   operator supplies it, otherwise over VPC peering, with its range in
   `ALLOWED_DATABASE_CIDRS`.
3. **On-prem or another cloud** — Cloud VPN or Interconnect over Cloud Router
   routes, with its range in `ALLOWED_DATABASE_CIDRS`, or the public internet
   with the NAT IP allowlisted.

Credentials are encrypted with AES-256-GCM before storage, keyed by
`CREDENTIAL_ENCRYPTION_KEY` from Secret Manager. `NAMS_IDLE_CONN_TIMEOUT_SECS`
stays below the idle window of whatever load balancer fronts the operator's
Neo4j, or reused connections fail with `connection reset by peer`.

## Template variables

| Variable | Purpose |
|---|---|
| `project_id`, `region` | target project and region |
| `hostname`, `dns_zone` | DNS name for the managed certificate; optional Cloud DNS zone |
| `load_balancer` | `external` \| `internal` |
| `enable_cloud_armor` | attach a security policy to an external load balancer |
| `create_vpc`, `network`, `subnetwork` | new VPC, or an existing one |
| `create_redis`, `redis_url` | Memorystore, or an existing Redis 7 |
| `ops_db_uri`, `ops_db_user`, `ops_db_password` | the operator's ops database |
| `oidc_issuer`, `oidc_client_id`, `oidc_client_secret`, `oidc_audience` | the operator's OpenID Connect provider |
| `oidc_scope`, `oidc_use_id_token`, `oidc_local_logout`, `oidc_authorization_params` | provider settings; see Identity for Google |
| `deployment_size` | `small` \| `medium` \| `large` |
| `allowed_database_cidrs` | private ranges workspace databases may resolve to; empty by default |
| `llm_provider`, `openai_api_key` | `vertex` \| `openai` |
| `image_version` | release to deploy |
| `telemetry_enabled`, `alert_email` | daily heartbeat; alert notification channel |

The module writes secrets to Secret Manager and never exposes them as Terraform
outputs. The generated keys (the JWT signing pair, the skill-attest pair,
`CREDENTIAL_ENCRYPTION_KEY`, `SESSION_SECRET`, `EXTRACTION_SERVICE_TOKEN`) are
ephemeral resources written as write-only secret versions, and the supplied
passwords are ephemeral variables, so none of them is in Terraform state.

## Unresolved

- **TLS for private workspace databases.** NAMS trusts only the system trust
  store, so a private Neo4j needs a certificate from a public CA for the name
  NAMS reaches it at. A self-signed or private-CA certificate cannot be
  connected.
- **Internal load balancer.** The module deploys the global external load
  balancer only; `load_balancer = "internal"` and its proxy-only subnet are
  not written yet.
- **Image publishing.** No workflow pushes to the public Artifact Registry
  repository yet. Its location, and the network cost of pulls from other
  regions, are open.
- **`deployment_size` presets** for Cloud Run: CPU, memory, instance counts and
  the worker count per size.
- Shared VPC support. An existing VPC must be in the deployment's own project.
