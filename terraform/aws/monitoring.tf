resource "aws_sns_topic" "alarms" {
  name              = "${var.name_prefix}-alarms"
  display_name      = "NAMS alarms"
  kms_master_key_id = var.kms_key_arn != "" ? var.kms_key_arn : null
}

resource "aws_sns_topic_subscription" "email" {
  count = var.alert_email != "" ? 1 : 0

  topic_arn = aws_sns_topic.alarms.arn
  protocol  = "email"
  endpoint  = var.alert_email
}

resource "aws_cloudwatch_metric_alarm" "unhealthy" {
  for_each = local.routed

  alarm_name          = "${var.name_prefix}-${each.key}-unhealthy"
  alarm_description   = "NAMS ${each.key}: no healthy target behind the load balancer."
  namespace           = "AWS/ApplicationELB"
  metric_name         = "HealthyHostCount"
  statistic           = "Minimum"
  period              = 60
  evaluation_periods  = 5
  threshold           = 1
  comparison_operator = "LessThanThreshold"
  treat_missing_data  = "breaching"
  dimensions = {
    LoadBalancer = aws_lb.this.arn_suffix
    TargetGroup  = aws_lb_target_group.svc[each.key].arn_suffix
  }
  alarm_actions = [aws_sns_topic.alarms.arn]
  ok_actions    = [aws_sns_topic.alarms.arn]
}

resource "aws_cloudwatch_metric_alarm" "target_5xx" {
  alarm_name          = "${var.name_prefix}-5xx"
  alarm_description   = "NAMS: more than 25 5xx responses in 5 minutes."
  namespace           = "AWS/ApplicationELB"
  metric_name         = "HTTPCode_Target_5XX_Count"
  statistic           = "Sum"
  period              = 300
  evaluation_periods  = 1
  threshold           = 25
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
  dimensions = {
    LoadBalancer = aws_lb.this.arn_suffix
  }
  alarm_actions = [aws_sns_topic.alarms.arn]
  ok_actions    = [aws_sns_topic.alarms.arn]
}

# Neither has a load balancer target, so no other alarm notices them gone.
resource "aws_cloudwatch_metric_alarm" "no_tasks" {
  for_each = toset(["worker", "extraction"])

  alarm_name          = "${var.name_prefix}-${each.key}-no-tasks"
  alarm_description   = "NAMS ${each.key}: no task running."
  namespace           = "ECS/ContainerInsights"
  metric_name         = "RunningTaskCount"
  statistic           = "Minimum"
  period              = 300
  evaluation_periods  = 2
  threshold           = 1
  comparison_operator = "LessThanThreshold"
  treat_missing_data  = "breaching"
  dimensions = {
    ClusterName = aws_ecs_cluster.this.name
    ServiceName = aws_ecs_service.svc[each.key].name
  }
  alarm_actions = [aws_sns_topic.alarms.arn]
  ok_actions    = [aws_sns_topic.alarms.arn]
}

# With noeviction a full Valkey refuses writes, and queued extraction work
# with them. ElastiCache names a replication group's nodes <id>-001, -002.
resource "aws_cloudwatch_metric_alarm" "redis_memory" {
  count = var.create_redis ? (var.redis_multi_az ? 2 : 1) : 0

  alarm_name          = "${var.name_prefix}-redis-memory-${count.index + 1}"
  alarm_description   = "NAMS Valkey: memory above 80%."
  namespace           = "AWS/ElastiCache"
  metric_name         = "DatabaseMemoryUsagePercentage"
  statistic           = "Maximum"
  period              = 300
  evaluation_periods  = 2
  threshold           = 80
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
  dimensions = {
    CacheClusterId = format("%s-%03d", aws_elasticache_replication_group.redis[0].id, count.index + 1)
  }
  alarm_actions = [aws_sns_topic.alarms.arn]
  ok_actions    = [aws_sns_topic.alarms.arn]
}
