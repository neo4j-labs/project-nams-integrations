# Keys are generated as ephemeral values and written as write-only secret
# versions, so they reach neither state nor plan files. Raising
# var.secret_version rewrites all of them except the credential encryption
# key, which decrypts every stored workspace-database password.

ephemeral "tls_private_key" "jwt" {
  algorithm = "RSA"
  rsa_bits  = 3072
}

ephemeral "tls_private_key" "skill_attest" {
  algorithm = "RSA"
  rsa_bits  = 3072
}

ephemeral "random_bytes" "credential_encryption_key" {
  length = 32
}

ephemeral "random_password" "session_secret" {
  length  = 64
  special = false
}

ephemeral "random_password" "extraction_token" {
  length  = 48
  special = false
}

locals {
  generated_secrets = {
    "credential-encryption-key" = ephemeral.random_bytes.credential_encryption_key.hex
    "jwt-private-key"           = ephemeral.tls_private_key.jwt.private_key_pem
    "jwt-public-key"            = ephemeral.tls_private_key.jwt.public_key_pem
    "skill-attest-private-key"  = ephemeral.tls_private_key.skill_attest.private_key_pem_pkcs8
    "skill-attest-public-key"   = ephemeral.tls_private_key.skill_attest.public_key_pem
    "session-secret"            = ephemeral.random_password.session_secret.result
    "extraction-service-token"  = ephemeral.random_password.extraction_token.result
    "ops-db-password"           = var.ops_db_password
  }
  optional_secrets = merge(
    { "oidc-client-secret" = var.oidc_client_secret },
    var.llm_provider == "openai" ? { "openai-api-key" = var.openai_api_key } : {},
  )
  write_only_secrets = merge(local.generated_secrets, local.optional_secrets)

  # Names are not secret, so they can drive for_each; the values cannot.
  write_only_secret_names = toset(concat(
    ["credential-encryption-key", "jwt-private-key", "jwt-public-key", "skill-attest-private-key",
    "skill-attest-public-key", "session-secret", "extraction-service-token", "ops-db-password"],
    ["oidc-client-secret"],
    var.llm_provider == "openai" ? ["openai-api-key"] : [],
  ))
}

resource "google_secret_manager_secret" "wo" {
  for_each = local.write_only_secret_names

  secret_id = "${var.name_prefix}-${each.key}"

  replication {
    auto {}
  }

  depends_on = [google_project_service.apis]
}

resource "google_secret_manager_secret_version" "wo" {
  for_each = local.write_only_secret_names

  secret                 = google_secret_manager_secret.wo[each.key].id
  secret_data_wo         = local.write_only_secrets[each.key]
  secret_data_wo_version = each.key == "credential-encryption-key" ? 1 : var.secret_version
}

# The Redis URL is derived from resources in state, or supplied as a variable,
# so it is not generated here; a secret keeps a password in it out of the
# Cloud Run configuration.
resource "google_secret_manager_secret" "redis_url" {
  secret_id = "${var.name_prefix}-redis-url"

  replication {
    auto {}
  }

  depends_on = [google_project_service.apis]
}

resource "google_secret_manager_secret_version" "redis_url" {
  secret      = google_secret_manager_secret.redis_url.id
  secret_data = var.create_redis ? "redis://${local.redis_primary.ip_address}:${local.redis_primary.port}" : var.redis_url
}

locals {
  secret_ids = merge(
    { for k, s in google_secret_manager_secret.wo : k => s.id },
    { "redis-url" = google_secret_manager_secret.redis_url.id },
  )
}
