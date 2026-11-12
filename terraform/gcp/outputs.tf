output "url" {
  description = "Console URL. The managed certificate can take up to an hour to become active."
  value       = local.origin
}

output "mcp_url" {
  description = "MCP server URL for agents."
  value       = "${local.origin}/mcp"
}

output "load_balancer_ip" {
  description = "Load balancer address. Without dns_zone, point hostname's A record here."
  value       = google_compute_global_address.lb.address
}

output "egress_ip" {
  description = "Source address of every outbound connection, for allowlists."
  value       = google_compute_address.nat.address
}
