mock_provider "aws" {
  source = "./tests/mocks"
}
mock_provider "random" {}
mock_provider "tls" {}

variables {
  region           = "eu-central-1"
  hostname         = "memory.example.com"
  route53_zone_id  = "Z0123456789ABCDEFGHIJ"
  image_repository = "123456789012.dkr.ecr.eu-central-1.amazonaws.com/nams"
  image_version    = "1.0.0"
  ops_db_uri       = "neo4j+s://abcd1234.databases.neo4j.io"
  ops_db_password  = "ops-password"
}

run "cognito_signs_in_without_offline_access_and_logs_out_at_its_domain" {
  variables {
    secret_version = 3
  }

  assert {
    condition     = ({ for e in jsondecode(aws_ecs_task_definition.svc["frontend"].container_definitions)[0].environment : e.name => e.value }).OIDC_SCOPE == "openid profile email"
    error_message = "Cognito refuses offline_access, so the console must not request it."
  }

  assert {
    condition     = ({ for e in jsondecode(aws_ecs_task_definition.svc["frontend"].container_definitions)[0].environment : e.name => e.value }).OIDC_END_SESSION_URL == "https://${aws_cognito_user_pool_domain.this[0].domain}.auth.eu-central-1.amazoncognito.com/logout"
    error_message = "OIDC_END_SESSION_URL must be the user pool domain's logout endpoint."
  }

  assert {
    condition = alltrue([
      ({ for e in jsondecode(aws_ecs_task_definition.svc["frontend"].container_definitions)[0].environment : e.name => e.value }).OIDC_ISSUER == "https://cognito-idp.eu-central-1.amazonaws.com/${aws_cognito_user_pool.this[0].id}",
      ({ for e in jsondecode(aws_ecs_task_definition.svc["auth"].container_definitions)[0].environment : e.name => e.value }).OIDC_ISSUER == ({ for e in jsondecode(aws_ecs_task_definition.svc["frontend"].container_definitions)[0].environment : e.name => e.value }).OIDC_ISSUER,
      ({ for e in jsondecode(aws_ecs_task_definition.svc["auth"].container_definitions)[0].environment : e.name => e.value }).OIDC_CLIENT_ID == aws_cognito_user_pool_client.this[0].id,
      ({ for e in jsondecode(aws_ecs_task_definition.svc["auth"].container_definitions)[0].environment : e.name => e.value }).OIDC_AUDIENCE == "",
    ])
    error_message = "The services must trust the created user pool and its client."
  }

  assert {
    condition = alltrue([
      aws_secretsmanager_secret_version.write_only["credential-encryption-key"].secret_string_wo_version == 1,
      aws_secretsmanager_secret_version.write_only["jwt-private-key"].secret_string_wo_version == 3,
    ])
    error_message = "secret_version must rotate the keys but never the credential encryption key."
  }
}

run "oidc_passes_the_operators_provider_through" {
  variables {
    identity_provider  = "oidc"
    oidc_issuer        = "https://login.example.com/"
    oidc_client_id     = "nams-client"
    oidc_client_secret = "client-secret"
    oidc_audience      = "https://memory.example.com/api"
  }

  assert {
    condition     = length(aws_cognito_user_pool.this) == 0
    error_message = "No user pool is created for an operator's provider."
  }

  assert {
    condition = alltrue([
      ({ for e in jsondecode(aws_ecs_task_definition.svc["frontend"].container_definitions)[0].environment : e.name => e.value }).OIDC_ISSUER == "https://login.example.com/",
      ({ for e in jsondecode(aws_ecs_task_definition.svc["auth"].container_definitions)[0].environment : e.name => e.value }).OIDC_CLIENT_ID == "nams-client",
      ({ for e in jsondecode(aws_ecs_task_definition.svc["auth"].container_definitions)[0].environment : e.name => e.value }).OIDC_AUDIENCE == "https://memory.example.com/api",
      !contains(keys(({ for e in jsondecode(aws_ecs_task_definition.svc["frontend"].container_definitions)[0].environment : e.name => e.value })), "OIDC_SCOPE"),
      !contains(keys(({ for e in jsondecode(aws_ecs_task_definition.svc["frontend"].container_definitions)[0].environment : e.name => e.value })), "OIDC_END_SESSION_URL"),
    ])
    error_message = "An operator's provider is passed through with the console's default scope and discovery."
  }
}

run "oidc_scope_reaches_the_console" {
  variables {
    identity_provider  = "oidc"
    oidc_issuer        = "https://accounts.google.com"
    oidc_client_id     = "nams-client"
    oidc_client_secret = "client-secret"
    oidc_scope         = "openid profile email"
  }

  assert {
    condition     = ({ for e in jsondecode(aws_ecs_task_definition.svc["frontend"].container_definitions)[0].environment : e.name => e.value }).OIDC_SCOPE == "openid profile email"
    error_message = "oidc_scope replaces the console's default scopes, which some providers refuse (offline_access)."
  }
}

run "each_workload_reads_only_its_own_secrets" {
  assert {
    condition     = sort([for k, t in aws_ecs_task_definition.svc : k if contains(jsondecode(t.container_definitions)[0].secrets[*].name, "JWT_PRIVATE_KEY_PEM")]) == tolist(["auth", "mcp"])
    error_message = "Only nams-auth and nams-mcp may hold the JWT signing key."
  }

  assert {
    condition = alltrue([
      for k, t in aws_ecs_task_definition.svc :
      sort(distinct(jsondecode(t.container_definitions)[0].secrets[*].valueFrom)) == sort(one([for s in jsondecode(aws_iam_role_policy.execution[k].policy).Statement : s.Resource if s.Sid == "Secrets"]))
    ])
    error_message = "An execution role must grant exactly the secrets its container is given."
  }

  assert {
    condition     = sort([for k, t in aws_ecs_task_definition.svc : k if t.task_role_arn != null]) == tolist(["extraction"])
    error_message = "Only entity-extraction has a task role (Bedrock)."
  }
}

run "auth_routes_are_matched_before_the_api" {
  command = plan

  assert {
    condition = alltrue([
      contains(flatten([for c in aws_lb_listener_rule.route["auth"].condition : [for p in c.path_pattern : p.values]]), "/v1/auth/*"),
      contains(flatten([for c in aws_lb_listener_rule.route["api"].condition : [for p in c.path_pattern : p.values]]), "/v1/*"),
      aws_lb_listener_rule.route["auth"].priority < aws_lb_listener_rule.route["api"].priority,
    ])
    error_message = "/v1/auth/* must reach nams-auth before /v1/* sends it to nams-api."
  }
}

run "service_discovery_is_stable_across_applies" {
  command = plan

  assert {
    condition     = alltrue([for s in aws_service_discovery_service.svc : length(s.health_check_custom_config) == 0])
    error_message = "Cloud Map does not store an empty health_check_custom_config, so every later plan replaces the services and the delete fails while tasks are registered."
  }
}
