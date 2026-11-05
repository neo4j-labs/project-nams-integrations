locals {
  images = {
    frontend   = "nams-frontend"
    auth       = "nams-auth"
    api        = "nams-api"
    mcp        = "nams-mcp"
    tenants    = "nams-tenants"
    extraction = "entity-extraction"
    worker     = "nams-memory-worker"
  }
  image = { for k, name in local.images : k => "${var.image_repository}/${name}:${var.image_version}" }

  go_env = {
    NAMS_DEPLOYMENT        = "self-hosted"
    GAYLORD_ENV            = "production"
    NEO4J_URI              = var.ops_db_uri
    NEO4J_USERNAME         = var.ops_db_user
    NEO4J_DATABASE         = var.ops_db_database
    JWT_ISSUER             = local.origin
    OIDC_ISSUER            = var.oidc_issuer
    OIDC_CLIENT_ID         = var.oidc_client_id
    OIDC_AUDIENCE          = var.oidc_audience
    OIDC_USE_ID_TOKEN      = tostring(var.oidc_use_id_token)
    GAYLORD_SITE_URL       = local.origin
    GAYLORD_MCP_BASE_URL   = local.origin
    GAYLORD_AUTH_URL       = local.run_url.auth
    GAYLORD_TENANTS_URL    = local.run_url.tenants
    GAYLORD_MCP_URL        = local.run_url.mcp
    EXTRACTION_SERVICE_URL = local.run_url.extraction
    EMBEDDING_DIMENSIONS   = "1536"
    FEEDBACK_ENABLED       = "false"
    TELEMETRY_ENABLED      = tostring(var.telemetry_enabled)
    TELEMETRY_REGION       = var.region
    ALLOWED_DATABASE_CIDRS = join(",", var.allowed_database_cidrs)
    # Cloud Run allows 10 seconds between SIGTERM and SIGKILL.
    WORKER_DRAIN_GRACE_SECS = "8"
  }

  go_secrets = {
    NEO4J_PASSWORD            = "ops-db-password"
    REDIS_URL                 = "redis-url"
    CREDENTIAL_ENCRYPTION_KEY = "credential-encryption-key"
    JWT_PUBLIC_KEY_PEM        = "jwt-public-key"
    EXTRACTION_SERVICE_TOKEN  = "extraction-service-token"
    OIDC_CLIENT_SECRET        = "oidc-client-secret"
  }
  signing_secrets = { JWT_PRIVATE_KEY_PEM = "jwt-private-key" }

  frontend_env = {
    GAYLORD_API_URL           = local.run_url.api
    GAYLORD_AUTH_URL          = local.run_url.auth
    GAYLORD_TENANTS_URL       = local.run_url.tenants
    SITE_URL                  = local.origin
    APP_BASE_URL              = local.origin
    MCP_URL                   = local.origin
    OIDC_ISSUER               = var.oidc_issuer
    OIDC_CLIENT_ID            = var.oidc_client_id
    OIDC_AUDIENCE             = var.oidc_audience
    OIDC_SCOPE                = var.oidc_scope
    OIDC_USE_ID_TOKEN         = tostring(var.oidc_use_id_token)
    OIDC_LOCAL_LOGOUT         = tostring(var.oidc_local_logout)
    OIDC_AUTHORIZATION_PARAMS = var.oidc_authorization_params
  }

  extraction_env = {
    LLM_PROVIDER         = var.llm_provider
    VERTEX_PROJECT       = var.project_id
    VERTEX_LOCATION      = var.region
    VERTEX_CHAT_LOCATION = var.vertex_chat_location
    VERTEX_CHAT_MODEL    = var.vertex_chat_model
    EMBEDDING_DIMENSIONS = "1536"
    NEO4J_URI            = var.ops_db_uri
    NEO4J_USERNAME       = var.ops_db_user
    NEO4J_DATABASE       = var.ops_db_database
    UVICORN_WORKERS      = "1"
    TORCH_NUM_THREADS    = local.size.extraction.cpu
  }

  services = {
    frontend = {
      port    = 3000, public = true, health = "", timeout = "60s", concurrency = 80, startup_failures = 6
      size    = local.size.default, env = local.frontend_env
      secrets = { SESSION_SECRET = "session-secret", OIDC_CLIENT_SECRET = "oidc-client-secret" }
    }
    auth = {
      port = 8081, public = true, health = "/health", timeout = "60s", concurrency = 80, startup_failures = 6
      size = local.size.default, env = local.go_env, secrets = merge(local.go_secrets, local.signing_secrets)
    }
    api = {
      port = 8080, public = true, health = "/health", timeout = "300s", concurrency = 80, startup_failures = 6
      size = local.size.default, env = local.go_env
      secrets = merge(local.go_secrets, {
        SKILL_ATTEST_PRIVATE_KEY_PEM = "skill-attest-private-key"
        SKILL_ATTEST_PUBLIC_KEY_PEM  = "skill-attest-public-key"
      })
    }
    mcp = {
      port = 9090, public = true, health = "/health", timeout = "300s", concurrency = 80, startup_failures = 6
      size = local.size.default, env = local.go_env, secrets = merge(local.go_secrets, local.signing_secrets)
    }
    tenants = {
      port = 8082, public = false, health = "/health", timeout = "60s", concurrency = 80, startup_failures = 6
      size = local.size.default, env = local.go_env, secrets = local.go_secrets
    }
    extraction = {
      # Above EXTRACT_CALL_TIMEOUT_SECS (360s). Models load for 30-60s before
      # /health answers, so startup allows five minutes.
      port = 8085, public = false, health = "/health", timeout = "600s", concurrency = 4, startup_failures = 30
      size = local.size.extraction, env = local.extraction_env
      secrets = merge(
        {
          NEO4J_PASSWORD            = "ops-db-password"
          CREDENTIAL_ENCRYPTION_KEY = "credential-encryption-key"
          EXTRACTION_SERVICE_TOKEN  = "extraction-service-token"
        },
        var.llm_provider == "openai" ? { OPENAI_API_KEY = "openai-api-key" } : {},
      )
    }
  }

  worker_secrets = local.go_secrets

  # Every (workload, secret) pair a service account must read.
  secret_grants = merge(
    merge([for svc, s in local.services : { for env, secret in s.secrets : "${svc}/${secret}" => { workload = svc, secret = secret } }]...),
    { for env, secret in local.worker_secrets : "worker/${secret}" => { workload = "worker", secret = secret } },
  )
}

resource "google_service_account" "run" {
  for_each = local.images

  account_id   = "${var.name_prefix}-${each.key}"
  display_name = "NAMS ${each.key}"

  depends_on = [google_project_service.apis]
}

resource "google_secret_manager_secret_iam_member" "run" {
  for_each = local.secret_grants

  secret_id = local.secret_ids[each.value.secret]
  role      = "roles/secretmanager.secretAccessor"
  member    = "serviceAccount:${google_service_account.run[each.value.workload].email}"
}

resource "google_project_iam_member" "extraction_vertex" {
  count = var.llm_provider == "vertex" ? 1 : 0

  project = var.project_id
  role    = "roles/aiplatform.user"
  member  = "serviceAccount:${google_service_account.run["extraction"].email}"
}

resource "google_cloud_run_v2_service" "svc" {
  for_each = local.services

  name     = "${var.name_prefix}-${each.key}"
  location = var.region
  # Public services take traffic from the load balancer and from the VPC;
  # the rest only from the VPC.
  ingress = each.value.public ? "INGRESS_TRAFFIC_INTERNAL_LOAD_BALANCER" : "INGRESS_TRAFFIC_INTERNAL_ONLY"
  # Browsers, MCP clients and NAMS services carry no Google ID token; ingress
  # decides who can reach a service.
  invoker_iam_disabled = true
  deletion_protection  = var.deletion_protection

  template {
    service_account                  = google_service_account.run[each.key].email
    timeout                          = each.value.timeout
    max_instance_request_concurrency = each.value.concurrency

    scaling {
      min_instance_count = each.value.size.min
      max_instance_count = each.value.size.max
    }

    vpc_access {
      egress = "ALL_TRAFFIC"
      network_interfaces {
        network    = local.network_id
        subnetwork = local.subnetwork_id
      }
    }

    containers {
      image = local.image[each.key]

      ports {
        container_port = each.value.port
      }

      resources {
        limits = {
          cpu    = each.value.size.cpu
          memory = each.value.size.memory
        }
        cpu_idle          = false
        startup_cpu_boost = true
      }

      dynamic "env" {
        for_each = each.value.env
        content {
          name  = env.key
          value = env.value
        }
      }

      dynamic "env" {
        for_each = each.value.secrets
        content {
          name = env.key
          value_source {
            secret_key_ref {
              secret  = local.secret_ids[env.value]
              version = "latest"
            }
          }
        }
      }

      dynamic "startup_probe" {
        for_each = each.value.health != "" ? [1] : []
        content {
          period_seconds    = 10
          timeout_seconds   = 5
          failure_threshold = each.value.startup_failures
          http_get {
            path = each.value.health
          }
        }
      }
    }
  }

  depends_on = [
    google_secret_manager_secret_iam_member.run,
    google_secret_manager_secret_version.wo,
    google_secret_manager_secret_version.redis_url,
    google_compute_router_nat.nat,
  ]
}

resource "google_cloud_run_v2_worker_pool" "worker" {
  name                = "${var.name_prefix}-worker"
  location            = var.region
  deletion_protection = var.deletion_protection

  # Worker pools do not autoscale on stream lag; the count is the deployment
  # size's.
  scaling {
    scaling_mode          = "MANUAL"
    manual_instance_count = local.size.worker.count
  }

  template {
    service_account = google_service_account.run["worker"].email

    vpc_access {
      egress = "ALL_TRAFFIC"
      network_interfaces {
        network    = local.network_id
        subnetwork = local.subnetwork_id
      }
    }

    containers {
      image = local.image.worker

      resources {
        limits = {
          cpu    = local.size.worker.cpu
          memory = local.size.worker.memory
        }
      }

      dynamic "env" {
        for_each = local.go_env
        content {
          name  = env.key
          value = env.value
        }
      }

      dynamic "env" {
        for_each = local.worker_secrets
        content {
          name = env.key
          value_source {
            secret_key_ref {
              secret  = local.secret_ids[env.value]
              version = "latest"
            }
          }
        }
      }
    }
  }

  depends_on = [
    google_secret_manager_secret_iam_member.run,
    google_secret_manager_secret_version.wo,
    google_secret_manager_secret_version.redis_url,
    google_compute_router_nat.nat,
  ]
}
