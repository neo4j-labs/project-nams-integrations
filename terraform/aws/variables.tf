variable "region" {
  description = "Region for every resource and for Bedrock. Must be a key of local.bedrock_chat_models."
  type        = string

  validation {
    condition     = contains(keys(local.bedrock_chat_models), var.region)
    error_message = "region must be one where Bedrock serves Claude Haiku 5.5 and Titan Text Embeddings V2: ${join(", ", sort(keys(local.bedrock_chat_models)))}."
  }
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

variable "route53_zone_id" {
  description = "Public Route 53 hosted zone for hostname. Set: the module creates the ACM certificate and the alias record. Empty: set certificate_arn and point DNS at the alb_dns_name output."
  type        = string
  default     = ""
}

variable "certificate_arn" {
  description = "ACM certificate for hostname in region. Required without route53_zone_id; takes precedence over the created certificate."
  type        = string
  default     = ""

  validation {
    condition     = var.certificate_arn == "" || can(regex("^arn:aws[a-z-]*:acm:", var.certificate_arn))
    error_message = "certificate_arn must be an ACM certificate ARN."
  }

  validation {
    condition     = var.route53_zone_id != "" || var.certificate_arn != ""
    error_message = "certificate_arn is required when route53_zone_id is empty."
  }
}

variable "load_balancer" {
  description = "external: an internet-facing load balancer in the public subnets. internal: reachable only from the VPC and networks connected to it."
  type        = string
  default     = "external"

  validation {
    condition     = contains(["external", "internal"], var.load_balancer)
    error_message = "load_balancer must be external or internal."
  }
}

variable "alb_ingress_cidrs" {
  description = "IPv4 ranges allowed to reach the load balancer."
  type        = list(string)
  default     = ["0.0.0.0/0"]

  validation {
    condition     = alltrue([for c in var.alb_ingress_cidrs : can(cidrnetmask(c))])
    error_message = "alb_ingress_cidrs must be IPv4 CIDR ranges."
  }
}

variable "enable_waf" {
  description = "Attach a WAF web ACL with the AWS IP reputation and known-bad-inputs rule groups to the load balancer."
  type        = bool
  default     = false
}

variable "create_vpc" {
  description = "Create a VPC with two public and two private subnets and one NAT gateway. False uses vpc_id and its subnets."
  type        = bool
  default     = true
}

variable "vpc_cidr" {
  description = "CIDR of the created VPC, /16 to /20."
  type        = string
  default     = "10.20.0.0/16"

  validation {
    condition     = can(cidrnetmask(var.vpc_cidr)) && tonumber(split("/", var.vpc_cidr)[1]) >= 16 && tonumber(split("/", var.vpc_cidr)[1]) <= 20
    error_message = "vpc_cidr must be an IPv4 range from /16 to /20."
  }
}

variable "vpc_id" {
  description = "Existing VPC, when create_vpc is false."
  type        = string
  default     = ""

  validation {
    condition     = var.create_vpc || var.vpc_id != ""
    error_message = "vpc_id is required when create_vpc is false."
  }
}

variable "private_subnet_ids" {
  description = "Two or more private subnets of vpc_id in different Availability Zones, with outbound internet access, when create_vpc is false."
  type        = list(string)
  default     = []

  validation {
    condition     = var.create_vpc || length(var.private_subnet_ids) >= 2
    error_message = "private_subnet_ids needs two or more subnets when create_vpc is false."
  }
}

variable "public_subnet_ids" {
  description = "Two or more public subnets of vpc_id, when create_vpc is false and load_balancer is external."
  type        = list(string)
  default     = []

  validation {
    condition     = var.create_vpc || var.load_balancer == "internal" || length(var.public_subnet_ids) >= 2
    error_message = "public_subnet_ids needs two or more subnets when create_vpc is false and load_balancer is external."
  }
}

variable "create_redis" {
  description = "Create ElastiCache for Valkey. False uses redis_url."
  type        = bool
  default     = true
}

variable "redis_node_type" {
  description = "ElastiCache node type."
  type        = string
  default     = "cache.t4g.small"
}

variable "redis_multi_az" {
  description = "Add a replica in a second Availability Zone with automatic failover."
  type        = bool
  default     = false
}

variable "redis_url" {
  description = "Existing Redis 7 or Valkey URL reachable from the private subnets, e.g. rediss://:password@host:6379, when create_redis is false."
  type        = string
  default     = ""
  sensitive   = true

  validation {
    condition     = var.create_redis || can(regex("^rediss?://", var.redis_url))
    error_message = "redis_url (redis:// or rediss://) is required when create_redis is false."
  }
}

variable "ops_db_uri" {
  description = "Ops database URI, e.g. neo4j+s://<id>.databases.neo4j.io. Neo4j 5.26 LTS or later, HTTPS with a publicly trusted certificate."
  type        = string

  validation {
    condition     = can(regex("^(neo4j\\+s|bolt\\+s|https)://", var.ops_db_uri))
    error_message = "ops_db_uri must use TLS with a publicly trusted certificate: neo4j+s://, bolt+s:// or https://."
  }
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
  description = "Ops database password. Written to Secrets Manager; never stored in state."
  type        = string
  sensitive   = true
  ephemeral   = true
}

variable "identity_provider" {
  description = "cognito (a Cognito user pool this module creates) or oidc (the operator's provider)."
  type        = string
  default     = "cognito"

  validation {
    condition     = contains(["cognito", "oidc"], var.identity_provider)
    error_message = "identity_provider must be cognito or oidc."
  }
}

variable "oidc_issuer" {
  description = "OIDC issuer URL, when identity_provider is oidc."
  type        = string
  default     = ""

  validation {
    condition     = var.identity_provider != "oidc" || can(regex("^https://", var.oidc_issuer))
    error_message = "oidc_issuer (https://) is required when identity_provider is oidc."
  }
}

variable "oidc_client_id" {
  description = "OIDC confidential client id, when identity_provider is oidc."
  type        = string
  default     = ""

  validation {
    condition     = var.identity_provider != "oidc" || var.oidc_client_id != ""
    error_message = "oidc_client_id is required when identity_provider is oidc."
  }
}

variable "oidc_client_secret" {
  description = "OIDC client secret, when identity_provider is oidc. Written to Secrets Manager; never stored in state."
  type        = string
  default     = null
  sensitive   = true
  ephemeral   = true

  validation {
    condition     = var.identity_provider != "oidc" || var.oidc_client_secret != null
    error_message = "oidc_client_secret is required when identity_provider is oidc."
  }
}

variable "oidc_audience" {
  description = "Expected access-token audience, when identity_provider is oidc and its access tokens carry an API audience. Empty matches tokens to the client id."
  type        = string
  default     = ""
}

variable "oidc_scope" {
  description = "Scopes the console requests, when identity_provider is oidc. Empty means openid profile email offline_access; some providers (Google) refuse offline_access."
  type        = string
  default     = ""

  validation {
    condition     = var.identity_provider == "oidc" || var.oidc_scope == ""
    error_message = "oidc_scope applies only when identity_provider is oidc; the Cognito pool sets its own scopes."
  }
}

variable "deployment_size" {
  description = "Task sizes, counts and autoscaling ceilings: small, medium or large."
  type        = string
  default     = "small"

  validation {
    condition     = contains(["small", "medium", "large"], var.deployment_size)
    error_message = "deployment_size must be small, medium or large."
  }
}

variable "allowed_database_cidrs" {
  description = "Private ranges a workspace database may resolve to (ALLOWED_DATABASE_CIDRS), e.g. the VPC's CIDR for a Neo4j in it."
  type        = list(string)
  default     = []

  validation {
    condition     = alltrue([for c in var.allowed_database_cidrs : can(cidrhost(c, 0))])
    error_message = "allowed_database_cidrs must be CIDR ranges."
  }
}

variable "image_repository" {
  description = "Registry path holding the NAMS images, e.g. <account>.dkr.ecr.<region>.amazonaws.com/<path>. An ECR path gets pull access for the tasks."
  type        = string

  validation {
    condition     = var.image_repository != "" && !endswith(var.image_repository, "/")
    error_message = "image_repository must be a registry path without a trailing slash."
  }
}

variable "image_version" {
  description = "Image tag to deploy."
  type        = string

  validation {
    condition     = can(regex("^[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}$", var.image_version))
    error_message = "image_version must be an image tag."
  }
}

variable "telemetry_enabled" {
  description = "Send the daily NAMS heartbeat."
  type        = bool
  default     = true
}

variable "alert_email" {
  description = "Address subscribed to the alarm topic. Empty subscribes none."
  type        = string
  default     = ""

  validation {
    condition     = var.alert_email == "" || can(regex("^[^@\\s]+@[^@\\s]+$", var.alert_email))
    error_message = "alert_email must be an email address."
  }
}

variable "log_retention_days" {
  description = "Days CloudWatch keeps service logs."
  type        = number
  default     = 30

  validation {
    condition     = contains([1, 3, 5, 7, 14, 30, 60, 90, 120, 150, 180, 365, 400, 545, 731, 1096, 1827, 2192, 2557, 2922, 3288, 3653], var.log_retention_days)
    error_message = "log_retention_days must be a value CloudWatch Logs accepts, e.g. 7, 14, 30, 90 or 365."
  }
}

variable "kms_key_arn" {
  description = "Customer managed KMS key for Secrets Manager, CloudWatch Logs, ElastiCache and SNS. Empty uses AWS managed keys."
  type        = string
  default     = ""

  validation {
    condition     = var.kms_key_arn == "" || can(regex("^arn:aws[a-z-]*:kms:", var.kms_key_arn))
    error_message = "kms_key_arn must be a KMS key ARN."
  }
}

variable "deletion_protection" {
  description = "Protect the load balancer and the Cognito user pool from terraform destroy, and keep deleted secrets recoverable for 7 days."
  type        = bool
  default     = true
}

variable "secret_version" {
  description = "Increase to rewrite the supplied secrets and rotate the JWT and skill-attestation keys, session secret and extraction token. The credential encryption key is never rotated."
  type        = number
  default     = 1

  validation {
    condition     = var.secret_version >= 1 && floor(var.secret_version) == var.secret_version
    error_message = "secret_version must be a whole number from 1."
  }
}
