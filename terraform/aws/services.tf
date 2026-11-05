locals {
  image = { for k, w in local.workloads : k => "${var.image_repository}/${w.image}:${var.image_version}" }

  go_env = {
    NAMS_DEPLOYMENT        = "self-hosted"
    GAYLORD_ENV            = "production"
    NEO4J_URI              = var.ops_db_uri
    NEO4J_USERNAME         = var.ops_db_user
    NEO4J_DATABASE         = var.ops_db_database
    JWT_ISSUER             = local.origin
    OIDC_ISSUER            = local.oidc_issuer
    OIDC_CLIENT_ID         = local.oidc_client_id
    OIDC_AUDIENCE          = local.oidc_audience
    GAYLORD_SITE_URL       = local.origin
    GAYLORD_MCP_BASE_URL   = local.origin
    CORS_ALLOWED_ORIGINS   = local.origin
    GAYLORD_AUTH_URL       = local.internal_url.auth
    GAYLORD_TENANTS_URL    = local.internal_url.tenants
    GAYLORD_MCP_URL        = local.internal_url.mcp
    EXTRACTION_SERVICE_URL = local.internal_url.extraction
    EMBEDDING_DIMENSIONS   = "1024"
    FEEDBACK_ENABLED       = "false"
    TELEMETRY_ENABLED      = tostring(var.telemetry_enabled)
    TELEMETRY_REGION       = var.region
    ALLOWED_DATABASE_CIDRS = join(",", var.allowed_database_cidrs)
    # The worker spends up to 10s stopping its readers and 10s flushing
    # counters around the drain; all of it must fit in worker_stop_timeout.
    WORKER_DRAIN_GRACE_SECS = "60"
  }
  worker_stop_timeout = 90

  go_secrets = {
    NEO4J_PASSWORD            = "ops-db-password"
    REDIS_URL                 = "redis-url"
    CREDENTIAL_ENCRYPTION_KEY = "credential-encryption-key"
    JWT_PUBLIC_KEY_PEM        = "jwt-public-key"
    EXTRACTION_SERVICE_TOKEN  = "extraction-service-token"
  }
  signing_secrets = { JWT_PRIVATE_KEY_PEM = "jwt-private-key" }

  frontend_env = merge(
    {
      NODE_ENV            = "production"
      GAYLORD_API_URL     = local.internal_url.api
      GAYLORD_AUTH_URL    = local.internal_url.auth
      GAYLORD_TENANTS_URL = local.internal_url.tenants
      SITE_URL            = local.origin
      APP_BASE_URL        = local.origin
      MCP_URL             = local.origin
      OIDC_ISSUER         = local.oidc_issuer
      OIDC_CLIENT_ID      = local.oidc_client_id
      OIDC_AUDIENCE       = local.oidc_audience
      # Next.js must keep an idle connection open longer than the load
      # balancer does, or a request on a connection the server just closed
      # comes back as a 502.
      KEEP_ALIVE_TIMEOUT = tostring((local.alb_idle_timeout_secs + 5) * 1000)
    },
    local.identity_frontend_env,
  )

  extraction_env = {
    LLM_PROVIDER           = "bedrock"
    BEDROCK_REGION         = var.region
    BEDROCK_CHAT_MODEL_ID  = local.bedrock_chat_models[var.region]
    BEDROCK_EMBED_MODEL_ID = local.titan_v2
    EMBEDDING_DIMENSIONS   = "1024"
    NEO4J_URI              = var.ops_db_uri
    NEO4J_USERNAME         = var.ops_db_user
    NEO4J_DATABASE         = var.ops_db_database
    UVICORN_WORKERS        = "1"
    TORCH_NUM_THREADS      = tostring(max(1, floor(local.size.extraction.cpu / 1024)))
  }

  workload_env = {
    frontend   = local.frontend_env
    auth       = local.go_env
    api        = local.go_env
    mcp        = local.go_env
    tenants    = local.go_env
    worker     = local.go_env
    extraction = local.extraction_env
  }

  # Environment variable => secret name, per workload.
  workload_secrets = {
    frontend = { SESSION_SECRET = "session-secret", OIDC_CLIENT_SECRET = "oidc-client-secret" }
    auth     = merge(local.go_secrets, local.signing_secrets)
    api = merge(local.go_secrets, {
      SKILL_ATTEST_PRIVATE_KEY_PEM = "skill-attest-private-key"
      SKILL_ATTEST_PUBLIC_KEY_PEM  = "skill-attest-public-key"
    })
    mcp     = merge(local.go_secrets, local.signing_secrets, { OIDC_CLIENT_SECRET = "oidc-client-secret" })
    tenants = local.go_secrets
    worker  = local.go_secrets
    extraction = {
      NEO4J_PASSWORD            = "ops-db-password"
      CREDENTIAL_ENCRYPTION_KEY = "credential-encryption-key"
      EXTRACTION_SERVICE_TOKEN  = "extraction-service-token"
    }
  }

  # Models load for 30-60s before /health answers.
  extraction_health_check = {
    command     = ["CMD-SHELL", "python -c \"import urllib.request; urllib.request.urlopen('http://127.0.0.1:8085/health', timeout=5)\""]
    interval    = 30
    timeout     = 10
    retries     = 3
    startPeriod = 300
  }

  container_definitions = {
    for k, w in local.workloads : k => merge(
      {
        name         = k
        image        = local.image[k]
        essential    = true
        environment  = [for name in sort(keys(local.workload_env[k])) : { name = name, value = local.workload_env[k][name] }]
        secrets      = [for name in sort(keys(local.workload_secrets[k])) : { name = name, valueFrom = local.secret_arns[local.workload_secrets[k][name]] }]
        portMappings = w.port == null ? [] : [{ containerPort = w.port, protocol = "tcp" }]
        logConfiguration = {
          logDriver = "awslogs"
          options = {
            awslogs-group         = aws_cloudwatch_log_group.svc[k].name
            awslogs-region        = var.region
            awslogs-stream-prefix = k
          }
        }
      },
      k == "worker" ? { stopTimeout = local.worker_stop_timeout } : {},
      k == "extraction" ? { healthCheck = local.extraction_health_check } : {},
    )
  }

  autoscaled = { for k, s in local.size : k => s if s.max > s.count }
}

resource "aws_cloudwatch_log_group" "svc" {
  for_each = local.workloads

  name              = "/nams/${var.name_prefix}/${each.key}"
  retention_in_days = var.log_retention_days
  kms_key_id        = var.kms_key_arn != "" ? var.kms_key_arn : null
}

resource "aws_ecs_cluster" "this" {
  name = var.name_prefix

  setting {
    name  = "containerInsights"
    value = "enabled"
  }
}

resource "aws_service_discovery_private_dns_namespace" "this" {
  name = local.namespace
  vpc  = local.vpc_id
}

resource "aws_service_discovery_service" "svc" {
  for_each = local.listening

  name = each.key

  dns_config {
    namespace_id   = aws_service_discovery_private_dns_namespace.this.id
    routing_policy = "MULTIVALUE"

    dns_records {
      type = "A"
      ttl  = 10
    }
  }
}

resource "aws_ecs_task_definition" "svc" {
  for_each = local.workloads

  family                   = "${var.name_prefix}-${each.key}"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = tostring(local.size[each.key].cpu)
  memory                   = tostring(local.size[each.key].memory)
  execution_role_arn       = aws_iam_role.execution[each.key].arn
  task_role_arn            = each.key == "extraction" ? aws_iam_role.extraction.arn : null

  runtime_platform {
    cpu_architecture        = "X86_64"
    operating_system_family = "LINUX"
  }

  # The extraction image carries its models.
  dynamic "ephemeral_storage" {
    for_each = each.key == "extraction" ? [50] : []
    content {
      size_in_gib = ephemeral_storage.value
    }
  }

  container_definitions = jsonencode([local.container_definitions[each.key]])
}

resource "aws_ecs_service" "svc" {
  for_each = local.workloads

  name             = "${var.name_prefix}-${each.key}"
  cluster          = aws_ecs_cluster.this.id
  task_definition  = aws_ecs_task_definition.svc[each.key].arn
  desired_count    = local.size[each.key].count
  launch_type      = "FARGATE"
  platform_version = "LATEST"

  deployment_minimum_healthy_percent = 100
  deployment_maximum_percent         = 200
  health_check_grace_period_seconds  = each.value.routed ? 120 : null

  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }

  network_configuration {
    subnets          = local.private_subnet_ids
    security_groups  = [aws_security_group.services.id]
    assign_public_ip = false
  }

  dynamic "load_balancer" {
    for_each = each.value.routed ? [each.value.port] : []
    content {
      target_group_arn = aws_lb_target_group.svc[each.key].arn
      container_name   = each.key
      container_port   = load_balancer.value
    }
  }

  dynamic "service_registries" {
    for_each = each.value.port != null ? [1] : []
    content {
      registry_arn = aws_service_discovery_service.svc[each.key].arn
    }
  }

  # Tasks read their secrets at start, so a rotation restarts them.
  force_new_deployment = true
  triggers = {
    secret_version = tostring(var.secret_version)
  }

  # The scalable target owns the count: it enforces the size's minimum and
  # maximum on every apply.
  lifecycle {
    ignore_changes = [desired_count]
  }

  depends_on = [
    aws_lb_listener.https,
    aws_lb_listener_rule.route,
    aws_secretsmanager_secret_version.write_only,
    aws_secretsmanager_secret_version.stateful,
    aws_iam_role_policy.execution,
    aws_iam_role_policy.extraction_bedrock,
    aws_route_table_association.private,
    aws_nat_gateway.this,
  ]
}

resource "aws_appautoscaling_target" "svc" {
  for_each = local.workloads

  service_namespace  = "ecs"
  scalable_dimension = "ecs:service:DesiredCount"
  resource_id        = "service/${aws_ecs_cluster.this.name}/${aws_ecs_service.svc[each.key].name}"
  min_capacity       = local.size[each.key].count
  max_capacity       = local.size[each.key].max
}

resource "aws_appautoscaling_policy" "cpu" {
  for_each = local.autoscaled

  name               = "${var.name_prefix}-${each.key}-cpu"
  policy_type        = "TargetTrackingScaling"
  service_namespace  = aws_appautoscaling_target.svc[each.key].service_namespace
  scalable_dimension = aws_appautoscaling_target.svc[each.key].scalable_dimension
  resource_id        = aws_appautoscaling_target.svc[each.key].resource_id

  target_tracking_scaling_policy_configuration {
    target_value       = 60
    scale_in_cooldown  = 300
    scale_out_cooldown = 60

    predefined_metric_specification {
      predefined_metric_type = "ECSServiceAverageCPUUtilization"
    }
  }
}
