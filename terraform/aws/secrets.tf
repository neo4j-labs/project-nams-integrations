# Keys are generated as ephemeral values and written as write-only secret
# versions, so they reach neither state nor plan files.

# The issuer warns at startup on an RSA key below 3072 bits (minRSAKeyBits).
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
  write_only_secrets = merge(
    {
      "credential-encryption-key" = ephemeral.random_bytes.credential_encryption_key.hex
      "jwt-private-key"           = ephemeral.tls_private_key.jwt.private_key_pem
      "jwt-public-key"            = ephemeral.tls_private_key.jwt.public_key_pem
      "skill-attest-private-key"  = ephemeral.tls_private_key.skill_attest.private_key_pem_pkcs8
      "skill-attest-public-key"   = ephemeral.tls_private_key.skill_attest.public_key_pem
      "session-secret"            = ephemeral.random_password.session_secret.result
      "extraction-service-token"  = ephemeral.random_password.extraction_token.result
      "ops-db-password"           = var.ops_db_password
    },
    local.cognito ? {} : { "oidc-client-secret" = var.oidc_client_secret },
  )

  # Names are not secret, so they can drive for_each; the values cannot.
  write_only_secret_names = toset(concat(
    ["credential-encryption-key", "jwt-private-key", "jwt-public-key", "skill-attest-private-key",
    "skill-attest-public-key", "session-secret", "extraction-service-token", "ops-db-password"],
    local.cognito ? [] : ["oidc-client-secret"],
  ))

  # The credential encryption key decrypts every stored workspace-database
  # password, so a new value would lock out every connected workspace.
  fixed_secrets = toset(["credential-encryption-key"])

  # Derived from resources in state, or supplied as a variable.
  stateful_secrets = merge(
    { "redis-url" = local.redis_url },
    local.cognito ? { "oidc-client-secret" = aws_cognito_user_pool_client.this[0].client_secret } : {},
  )
  stateful_secret_names = toset(concat(["redis-url"], local.cognito ? ["oidc-client-secret"] : []))

  secret_names = setunion(local.write_only_secret_names, local.stateful_secret_names)
}

resource "aws_secretsmanager_secret" "this" {
  for_each = local.secret_names

  name                    = "${var.name_prefix}/${each.key}"
  kms_key_id              = var.kms_key_arn != "" ? var.kms_key_arn : null
  recovery_window_in_days = var.deletion_protection ? 7 : 0
}

resource "aws_secretsmanager_secret_version" "write_only" {
  for_each = local.write_only_secret_names

  secret_id                = aws_secretsmanager_secret.this[each.key].id
  secret_string_wo         = local.write_only_secrets[each.key]
  secret_string_wo_version = contains(local.fixed_secrets, each.key) ? 1 : var.secret_version
}

resource "aws_secretsmanager_secret_version" "stateful" {
  for_each = local.stateful_secret_names

  secret_id     = aws_secretsmanager_secret.this[each.key].id
  secret_string = local.stateful_secrets[each.key]
}

locals {
  secret_arns = { for k, s in aws_secretsmanager_secret.this : k => s.arn }
}
