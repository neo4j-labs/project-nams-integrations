resource "google_compute_network" "vpc" {
  count = var.create_vpc ? 1 : 0

  name                    = "${var.name_prefix}-vpc"
  auto_create_subnetworks = false

  depends_on = [google_project_service.apis]
}

resource "google_compute_subnetwork" "subnet" {
  count = var.create_vpc ? 1 : 0

  name                     = "${var.name_prefix}-${var.region}"
  region                   = var.region
  network                  = google_compute_network.vpc[0].id
  ip_cidr_range            = var.subnet_cidr
  private_ip_google_access = true
}

data "google_compute_network" "existing" {
  count = var.create_vpc ? 0 : 1
  name  = var.network
}

data "google_compute_subnetwork" "existing" {
  count  = var.create_vpc ? 0 : 1
  name   = var.subnetwork
  region = var.region
}

locals {
  network_id      = var.create_vpc ? google_compute_network.vpc[0].id : data.google_compute_network.existing[0].id
  subnetwork_id   = var.create_vpc ? google_compute_subnetwork.subnet[0].id : data.google_compute_subnetwork.existing[0].id
  subnetwork_name = var.create_vpc ? google_compute_subnetwork.subnet[0].name : var.subnetwork
}

resource "google_compute_router" "router" {
  name    = "${var.name_prefix}-router"
  region  = var.region
  network = local.network_id
}

# A reserved address, so an operator can allowlist NAMS on a Neo4j or API that
# filters by source IP.
resource "google_compute_address" "nat" {
  name   = "${var.name_prefix}-nat"
  region = var.region

  depends_on = [google_project_service.apis]
}

resource "google_compute_router_nat" "nat" {
  name                               = "${var.name_prefix}-nat"
  router                             = google_compute_router.router.name
  region                             = var.region
  nat_ip_allocate_option             = "MANUAL_ONLY"
  nat_ips                            = [google_compute_address.nat.self_link]
  source_subnetwork_ip_ranges_to_nat = "LIST_OF_SUBNETWORKS"

  subnetwork {
    name                    = local.subnetwork_id
    source_ip_ranges_to_nat = ["ALL_IP_RANGES"]
  }
}
