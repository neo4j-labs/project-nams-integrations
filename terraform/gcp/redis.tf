resource "google_network_connectivity_service_connection_policy" "memorystore" {
  count = var.create_redis ? 1 : 0

  name          = "${var.name_prefix}-memorystore"
  location      = var.region
  service_class = "gcp-memorystore"
  network       = local.network_id

  psc_config {
    subnetworks = [local.subnetwork_id]
  }

  depends_on = [google_project_service.apis]
}

resource "google_memorystore_instance" "redis" {
  count = var.create_redis ? 1 : 0

  instance_id   = "${var.name_prefix}-valkey"
  location      = var.region
  mode          = "CLUSTER_DISABLED"
  shard_count   = 1
  replica_count = var.deployment_size == "small" ? 0 : 1
  node_type     = var.deployment_size == "small" ? "SHARED_CORE_NANO" : "STANDARD_SMALL"

  # The default evicts TTL'd keys first: the extraction token bucket and the
  # resolve locks, both of which fail open. Any allkeys-* policy can evict the
  # stream key with its consumer groups.
  engine_configs = {
    "maxmemory-policy" = "noeviction"
  }

  desired_auto_created_endpoints {
    network    = local.network_id
    project_id = var.project_id
  }

  deletion_protection_enabled = var.deletion_protection

  depends_on = [google_network_connectivity_service_connection_policy.memorystore]
}

locals {
  redis_primary = var.create_redis ? one([
    for c in flatten([
      for e in google_memorystore_instance.redis[0].endpoints : [for conn in e.connections : conn.psc_auto_connection]
    ]) : c if c.connection_type == "CONNECTION_TYPE_PRIMARY"
  ]) : null
}
