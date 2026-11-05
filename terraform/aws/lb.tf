locals {
  # /v1/auth/* must be matched before /v1/*.
  routes = {
    auth = { priority = 10, paths = ["/.well-known/jwks.json", "/v1/auth/*"] }
    mcp  = { priority = 20, paths = ["/mcp", "/mcp/*", "/.well-known/oauth-authorization-server", "/.well-known/oauth-protected-resource*"] }
    api  = { priority = 30, paths = ["/v1/*", "/.well-known/skill-attest-jwks.json"] }
  }

  alb_idle_timeout_secs = 60
}

resource "aws_lb" "this" {
  name               = var.name_prefix
  internal           = var.load_balancer == "internal"
  load_balancer_type = "application"
  subnets            = var.load_balancer == "internal" ? local.private_subnet_ids : local.public_subnet_ids
  security_groups    = [aws_security_group.alb.id]

  idle_timeout               = local.alb_idle_timeout_secs
  drop_invalid_header_fields = true
  enable_deletion_protection = var.deletion_protection

  depends_on = [aws_internet_gateway.this]
}

resource "aws_lb_target_group" "svc" {
  for_each = local.routed

  name        = "${var.name_prefix}-${each.key}"
  vpc_id      = local.vpc_id
  port        = each.value.port
  protocol    = "HTTP"
  target_type = "ip"

  deregistration_delay = 30

  health_check {
    path                = "/health"
    matcher             = "200"
    interval            = 30
    healthy_threshold   = 2
    unhealthy_threshold = 5
  }
}

resource "aws_lb_listener" "https" {
  load_balancer_arn = aws_lb.this.arn
  port              = 443
  protocol          = "HTTPS"
  ssl_policy        = "ELBSecurityPolicy-TLS13-1-2-Res-2021-06"
  certificate_arn   = local.certificate_arn

  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.svc["frontend"].arn
  }
}

resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.this.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type = "redirect"
    redirect {
      protocol    = "HTTPS"
      port        = "443"
      status_code = "HTTP_301"
    }
  }
}

resource "aws_lb_listener_rule" "route" {
  for_each = local.routes

  listener_arn = aws_lb_listener.https.arn
  priority     = each.value.priority

  condition {
    path_pattern {
      values = each.value.paths
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.svc[each.key].arn
  }
}

# The common rule set is left out: its body rules (size, XSS, LFI) refuse
# memory content such as code snippets and long messages.
resource "aws_wafv2_web_acl" "this" {
  count = var.enable_waf ? 1 : 0

  name  = var.name_prefix
  scope = "REGIONAL"

  default_action {
    allow {}
  }

  dynamic "rule" {
    for_each = ["AWSManagedRulesAmazonIpReputationList", "AWSManagedRulesKnownBadInputsRuleSet"]
    content {
      name     = rule.value
      priority = rule.key

      override_action {
        none {}
      }

      statement {
        managed_rule_group_statement {
          name        = rule.value
          vendor_name = "AWS"
        }
      }

      visibility_config {
        cloudwatch_metrics_enabled = true
        metric_name                = "${var.name_prefix}-${rule.value}"
        sampled_requests_enabled   = true
      }
    }
  }

  visibility_config {
    cloudwatch_metrics_enabled = true
    metric_name                = var.name_prefix
    sampled_requests_enabled   = true
  }
}

resource "aws_wafv2_web_acl_association" "this" {
  count = var.enable_waf ? 1 : 0

  resource_arn = aws_lb.this.arn
  web_acl_arn  = aws_wafv2_web_acl.this[0].arn
}
