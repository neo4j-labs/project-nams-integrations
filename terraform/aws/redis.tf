resource "aws_security_group" "redis" {
  count = var.create_redis ? 1 : 0

  name        = "${var.name_prefix}-redis"
  description = "NAMS Valkey"
  vpc_id      = local.vpc_id
}

resource "aws_vpc_security_group_ingress_rule" "redis" {
  count = var.create_redis ? 1 : 0

  security_group_id            = aws_security_group.redis[0].id
  description                  = "Valkey from the services"
  referenced_security_group_id = aws_security_group.services.id
  ip_protocol                  = "tcp"
  from_port                    = 6379
  to_port                      = 6379
}

resource "aws_elasticache_subnet_group" "redis" {
  count = var.create_redis ? 1 : 0

  name       = var.name_prefix
  subnet_ids = local.private_subnet_ids
}

resource "aws_elasticache_parameter_group" "redis" {
  count = var.create_redis ? 1 : 0

  name   = "${var.name_prefix}-valkey9"
  family = "valkey9"

  # The default evicts TTL'd keys first: the extraction token bucket and the
  # resolve locks, both of which fail open. Any allkeys-* policy can evict the
  # stream key with its consumer groups.
  parameter {
    name  = "maxmemory-policy"
    value = "noeviction"
  }
}

resource "aws_elasticache_replication_group" "redis" {
  count = var.create_redis ? 1 : 0

  replication_group_id = var.name_prefix
  description          = "NAMS queues, locks and OAuth state"
  engine               = "valkey"
  engine_version       = "9.1"
  node_type            = var.redis_node_type
  parameter_group_name = aws_elasticache_parameter_group.redis[0].name
  port                 = 6379

  num_cache_clusters         = var.redis_multi_az ? 2 : 1
  automatic_failover_enabled = var.redis_multi_az
  multi_az_enabled           = var.redis_multi_az

  subnet_group_name  = aws_elasticache_subnet_group.redis[0].name
  security_group_ids = [aws_security_group.redis[0].id]

  at_rest_encryption_enabled = true
  kms_key_id                 = var.kms_key_arn != "" ? var.kms_key_arn : null
  transit_encryption_enabled = true
  transit_encryption_mode    = "required"

  maintenance_window = "sun:05:00-sun:07:00"
  apply_immediately  = true
}

locals {
  redis_url = var.create_redis ? "rediss://${aws_elasticache_replication_group.redis[0].primary_endpoint_address}:6379" : var.redis_url
}
