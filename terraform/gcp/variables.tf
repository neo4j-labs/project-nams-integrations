variable "project_id" {
  description = "Project to deploy into. Billing must be enabled."
  type        = string
}

variable "region" {
  description = "Region for Cloud Run, the subnet, Memorystore and embeddings."
  type        = string
}

variable "name_prefix" {
  description = "Prefix for every resource name."
  type        = string
  default     = "nams"

  validation {
    condition     = can(regex("^[a-z][a-z0-9-]{1,14}$", var.name_prefix))
    error_message = "name_prefix must be 2-15 lowercase letters, digits or hyphens, starting with a letter."
  }
}

variable "hostname" {
  description = "Hostname the console, REST API and MCP server are served on, e.g. memory.example.com."
  type        = string

  validation {
    condition     = can(regex("^([a-z0-9]([a-z0-9-]*[a-z0-9])?\\.)+[a-z]{2,}$", var.hostname))
    error_message = "hostname must be a lowercase DNS name, e.g. memory.example.com."
  }
}

variable "dns_zone" {
  description = "Public Cloud DNS managed zone in project_id that holds hostname. With the external load balancer the module creates the A record there; with the internal one, the certificate's DNS authorization record. Empty: create those records yourself from the load_balancer_ip and certificate_dns_record outputs."
  type        = string
  default     = ""
}

variable "load_balancer" {
  description = "external: a global internet-facing load balancer. internal: a regional load balancer reachable only from the VPC and networks connected to it."
  type        = string
  default     = "external"

  validation {
    condition     = contains(["external", "internal"], var.load_balancer)
    error_message = "load_balancer must be external or internal."
  }
}

variable "private_dns_zone" {
  description = "Private Cloud DNS managed zone in project_id in which to create the A record for hostname, pointing at the internal load balancer."
  type        = string
  default     = ""

  validation {
    condition     = var.private_dns_zone == "" || var.load_balancer == "internal"
    error_message = "private_dns_zone needs load_balancer = \"internal\"."
  }
}

variable "proxy_subnet_cidr" {
  description = "Range of the proxy-only subnet the internal load balancer needs. A network allows one active proxy-only subnet per region: set \"\" when the network already has one in region."
  type        = string
  default     = "10.10.2.0/23"

  validation {
    condition     = var.proxy_subnet_cidr == "" || can(cidrhost(var.proxy_subnet_cidr, 0))
    error_message = "proxy_subnet_cidr must be an IPv4 CIDR range or empty."
  }
}

variable "image_repository" {
  description = "Artifact Registry path holding the NAMS images, e.g. europe-west1-docker.pkg.dev/<project>/<repo>."
  type        = string
}

variable "image_version" {
  description = "Image tag to deploy."
  type        = string
}

variable "deployment_size" {
  description = "Instance sizes and counts: small, medium or large."
  type        = string
  default     = "small"

  validation {
    condition     = contains(["small", "medium", "large"], var.deployment_size)
    error_message = "deployment_size must be small, medium or large."
  }
}

variable "create_vpc" {
  description = "Create a VPC and subnet. False uses network and subnetwork."
  type        = bool
  default     = true
}

variable "network" {
  description = "Existing VPC name, when create_vpc is false."
  type        = string
  default     = ""

  validation {
    condition     = var.create_vpc || var.network != ""
    error_message = "network is required when create_vpc is false."
  }
}

variable "subnetwork" {
  description = "Existing subnet name in region, /26 or larger, when create_vpc is false."
  type        = string
  default     = ""

  validation {
    condition     = var.create_vpc || var.subnetwork != ""
    error_message = "subnetwork is required when create_vpc is false."
  }
}

variable "subnet_cidr" {
  description = "CIDR of the created subnet. Direct VPC egress takes its addresses from it."
  type        = string
  default     = "10.10.0.0/24"
}

variable "create_redis" {
  description = "Create Memorystore for Valkey. False uses redis_url."
  type        = bool
  default     = true
}

variable "redis_url" {
  description = "Existing Redis 7 URL, reachable from the subnet, when create_redis is false."
  type        = string
  default     = ""
  sensitive   = true

  validation {
    condition     = var.create_redis || var.redis_url != ""
    error_message = "redis_url is required when create_redis is false."
  }
}

variable "ops_db_uri" {
  description = "Ops database URI, e.g. neo4j+s://<id>.databases.neo4j.io. Neo4j 5.26 LTS or later, HTTPS with a publicly trusted certificate."
  type        = string
}

variable "ops_db_user" {
  description = "Ops database user."
  type        = string
  default     = "neo4j"
}

variable "ops_db_database" {
  description = "Ops database name."
  type        = string
  default     = "neo4j"
}

variable "ops_db_password" {
  description = "Ops database password. Written to Secret Manager; never stored in state."
  type        = string
  sensitive   = true
  ephemeral   = true
}

variable "oidc_issuer" {
  description = "OIDC issuer URL of the operator's identity provider."
  type        = string
}

variable "oidc_client_id" {
  description = "OIDC client id."
  type        = string
}

variable "oidc_client_secret" {
  description = "OIDC client secret. Written to Secret Manager; never stored in state."
  type        = string
  sensitive   = true
  ephemeral   = true
}

variable "oidc_audience" {
  description = "Expected access-token audience, when the provider's access tokens carry an API audience."
  type        = string
  default     = ""
}

variable "oidc_scope" {
  description = "Scopes the console requests. Empty means openid profile email offline_access; Google rejects offline_access."
  type        = string
  default     = ""
}

variable "oidc_use_id_token" {
  description = "Read the user from the ID token, for a provider whose access tokens are opaque (Google)."
  type        = bool
  default     = false

  validation {
    condition     = !var.oidc_use_id_token || var.oidc_audience == ""
    error_message = "oidc_use_id_token cannot be combined with oidc_audience: an ID token is issued to the client."
  }
}

variable "oidc_local_logout" {
  description = "Sign out of the console only, for a provider with no logout endpoint (Google)."
  type        = bool
  default     = false
}

variable "oidc_authorization_params" {
  description = "Extra sign-in request parameters as a query string, such as access_type=offline&prompt=consent for Google."
  type        = string
  default     = ""
}

variable "allowed_database_cidrs" {
  description = "Private ranges a workspace database may resolve to (ALLOWED_DATABASE_CIDRS)."
  type        = list(string)
  default     = []
}

variable "llm_provider" {
  description = "vertex or openai."
  type        = string
  default     = "vertex"

  validation {
    condition     = contains(["vertex", "openai"], var.llm_provider)
    error_message = "llm_provider must be vertex or openai."
  }
}

variable "vertex_chat_model" {
  description = "Gemini model for extraction."
  type        = string
  default     = "gemini-3.1-flash-lite"
}

variable "vertex_chat_location" {
  description = "Vertex location for chat. Gemini 3 is served only from global."
  type        = string
  default     = "global"
}

variable "openai_api_key" {
  description = "OpenAI API key, when llm_provider is openai. Written to Secret Manager; never stored in state."
  type        = string
  default     = null
  sensitive   = true
  ephemeral   = true

  validation {
    condition     = var.llm_provider != "openai" || var.openai_api_key != null
    error_message = "openai_api_key is required when llm_provider is openai."
  }
}

variable "enable_cloud_armor" {
  description = "Attach a Cloud Armor policy to the load balancer's backends."
  type        = bool
  default     = false
}

variable "telemetry_enabled" {
  description = "Send the daily NAMS heartbeat."
  type        = bool
  default     = true
}

variable "alert_email" {
  description = "Address for Cloud Monitoring alerts. Empty creates no alerting."
  type        = string
  default     = ""
}

variable "deletion_protection" {
  description = "Protect Cloud Run services and Memorystore from terraform destroy."
  type        = bool
  default     = true
}

variable "check_invoker_iam_policy" {
  description = "Fail the plan when the project enforces constraints/run.managed.requireInvokerIam, or when the policy cannot be read. Reading it needs the Org Policy API (orgpolicy.googleapis.com) and orgpolicy.policies.get."
  type        = bool
  default     = true
}

variable "secret_version" {
  description = "Increase to rewrite the generated keys and supplied secrets in Secret Manager. The credential encryption key is written once."
  type        = number
  default     = 1
}
