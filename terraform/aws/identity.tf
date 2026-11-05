locals {
  cognito = var.identity_provider == "cognito"

  redirect_uris = ["${local.origin}/auth/callback", "${local.origin}/mcp/oauth/callback"]

  oidc_issuer    = local.cognito ? "https://cognito-idp.${var.region}.amazonaws.com/${aws_cognito_user_pool.this[0].id}" : var.oidc_issuer
  oidc_client_id = local.cognito ? aws_cognito_user_pool_client.this[0].id : var.oidc_client_id
  # Cognito access tokens carry no aud; nams matches them to the client id.
  oidc_audience = local.cognito ? "" : var.oidc_audience

  # Cognito refuses offline_access, which the console requests by default,
  # and its discovery document names no end_session_endpoint.
  identity_frontend_env = local.cognito ? {
    OIDC_SCOPE           = "openid profile email"
    OIDC_END_SESSION_URL = "https://${aws_cognito_user_pool_domain.this[0].domain}.auth.${var.region}.amazoncognito.com/logout"
  } : var.oidc_scope != "" ? { OIDC_SCOPE = var.oidc_scope } : {}
}

resource "aws_cognito_user_pool" "this" {
  count = local.cognito ? 1 : 0

  name                     = "${var.name_prefix}-users"
  username_attributes      = ["email"]
  auto_verified_attributes = ["email"]
  mfa_configuration        = "OPTIONAL"
  deletion_protection      = var.deletion_protection ? "ACTIVE" : "INACTIVE"

  # Access is granted by adding a user to the pool.
  admin_create_user_config {
    allow_admin_create_user_only = true
  }

  software_token_mfa_configuration {
    enabled = true
  }

  password_policy {
    minimum_length    = 12
    require_lowercase = true
    require_uppercase = true
    require_numbers   = true
    require_symbols   = false
  }

  account_recovery_setting {
    recovery_mechanism {
      name     = "verified_email"
      priority = 1
    }
  }
}

# A Cognito domain prefix must be unique in the region.
resource "random_id" "cognito_domain" {
  count = local.cognito ? 1 : 0

  byte_length = 4
}

resource "aws_cognito_user_pool_domain" "this" {
  count = local.cognito ? 1 : 0

  user_pool_id          = aws_cognito_user_pool.this[0].id
  domain                = "${var.name_prefix}-${random_id.cognito_domain[0].hex}"
  managed_login_version = 2
}

resource "aws_cognito_user_pool_client" "this" {
  count = local.cognito ? 1 : 0

  name         = var.name_prefix
  user_pool_id = aws_cognito_user_pool.this[0].id

  generate_secret                      = true
  allowed_oauth_flows_user_pool_client = true
  allowed_oauth_flows                  = ["code"]
  allowed_oauth_scopes                 = ["openid", "email", "profile"]
  supported_identity_providers         = ["COGNITO"]
  callback_urls                        = local.redirect_uris
  logout_urls                          = ["${local.origin}/"]
  explicit_auth_flows                  = ["ALLOW_REFRESH_TOKEN_AUTH"]

  access_token_validity  = 60
  id_token_validity      = 60
  refresh_token_validity = 30
  token_validity_units {
    access_token  = "minutes"
    id_token      = "minutes"
    refresh_token = "days"
  }

  prevent_user_existence_errors = "ENABLED"
  enable_token_revocation       = true
}

resource "aws_cognito_managed_login_branding" "this" {
  count = local.cognito ? 1 : 0

  user_pool_id                = aws_cognito_user_pool.this[0].id
  client_id                   = aws_cognito_user_pool_client.this[0].id
  use_cognito_provided_values = true
}
