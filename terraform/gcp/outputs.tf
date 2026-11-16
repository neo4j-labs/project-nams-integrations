output "url" {
  description = "Console URL. The managed certificate can take up to an hour to become active."
  value       = local.origin
}

output "mcp_url" {
  description = "MCP server URL for agents."
  value       = "${local.origin}/mcp"
}

output "load_balancer_ip" {
  description = "Load balancer address, internal when load_balancer is internal. Without a zone for the A record, point hostname here."
  value       = local.lb_address
}

output "certificate_dns_record" {
  description = "With the internal load balancer and no dns_zone, publish this CNAME in public DNS so the certificate can be issued."
  value       = try(google_certificate_manager_dns_authorization.internal_lb[0].dns_resource_record[0], null)
}

output "egress_ip" {
  description = "Source address of every outbound connection, for allowlists."
  value       = google_compute_address.nat.address
}
