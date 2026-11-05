output "url" {
  description = "Console URL."
  value       = local.origin
}

output "mcp_url" {
  description = "MCP server URL for agents."
  value       = "${local.origin}/mcp"
}

output "alb_dns_name" {
  description = "Point hostname's DNS record here when route53_zone_id is empty."
  value       = aws_lb.this.dns_name
}

output "egress_ip" {
  description = "Source address of every outbound connection, for allowlists. Null with an existing VPC."
  value       = var.create_vpc ? aws_eip.nat[0].public_ip : null
}

output "cognito_user_pool_id" {
  description = "Add console users to this user pool. Null with identity_provider oidc."
  value       = local.cognito ? aws_cognito_user_pool.this[0].id : null
}

output "oidc_redirect_uris" {
  description = "Redirect URIs to allow on the identity provider's client."
  value       = local.redirect_uris
}

output "alarm_topic_arn" {
  description = "SNS topic the alarms notify."
  value       = aws_sns_topic.alarms.arn
}
