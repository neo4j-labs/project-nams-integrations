data "aws_partition" "current" {}

data "aws_caller_identity" "current" {}

locals {
  partition  = data.aws_partition.current.partition
  account_id = data.aws_caller_identity.current.account_id

  origin    = "https://${var.hostname}"
  namespace = "${var.name_prefix}.internal"

  # port is the image's listen port; routed services sit behind the load
  # balancer, the rest are reached only through Cloud Map.
  workloads = {
    frontend   = { image = "nams-frontend", port = 3000, routed = true }
    auth       = { image = "nams-auth", port = 8081, routed = true }
    api        = { image = "nams-api", port = 8080, routed = true }
    mcp        = { image = "nams-mcp", port = 9090, routed = true }
    tenants    = { image = "nams-tenants", port = 8082, routed = false }
    extraction = { image = "entity-extraction", port = 8085, routed = false }
    worker     = { image = "nams-memory-worker", port = null, routed = false }
  }
  routed       = { for k, w in local.workloads : k => w if w.routed }
  listening    = { for k, w in local.workloads : k => w if w.port != null }
  internal_url = { for k, w in local.listening : k => "http://${k}.${local.namespace}:${w.port}" }

  haiku    = "anthropic.claude-haiku-4-5-20251001-v1:0"
  titan_v2 = "amazon.titan-embed-text-v2:0"

  # Claude Haiku 4.5 has no in-region on-demand id, so chat goes through a
  # cross-region inference profile, the narrowest the region offers; Titan Text
  # Embeddings V2 is in-region only.
  bedrock_profile_prefix = {
    "us-east-1"      = "us"
    "us-east-2"      = "us"
    "us-west-2"      = "us"
    "ca-central-1"   = "us"
    "sa-east-1"      = "global"
    "eu-central-1"   = "eu"
    "eu-west-1"      = "eu"
    "eu-west-2"      = "eu"
    "eu-west-3"      = "eu"
    "eu-north-1"     = "eu"
    "ap-northeast-1" = "jp"
    "ap-northeast-2" = "global"
    "ap-northeast-3" = "jp"
    "ap-southeast-2" = "au"
    # The in. profile does not support structured outputs, which extraction uses.
    "ap-south-1" = "global"
  }
  bedrock_chat_models = { for region, prefix in local.bedrock_profile_prefix : region => "${prefix}.${local.haiku}" }

  # Fargate CPU units and MiB. max above count turns on CPU autoscaling.
  sizes = {
    small = {
      frontend   = { cpu = 512, memory = 1024, count = 1, max = 1 }
      api        = { cpu = 512, memory = 1024, count = 1, max = 2 }
      auth       = { cpu = 256, memory = 512, count = 1, max = 1 }
      tenants    = { cpu = 256, memory = 512, count = 1, max = 1 }
      mcp        = { cpu = 256, memory = 512, count = 1, max = 1 }
      worker     = { cpu = 512, memory = 1024, count = 1, max = 2 }
      extraction = { cpu = 1024, memory = 6144, count = 1, max = 2 }
    }
    medium = {
      frontend   = { cpu = 512, memory = 1024, count = 2, max = 2 }
      api        = { cpu = 1024, memory = 2048, count = 2, max = 4 }
      auth       = { cpu = 512, memory = 1024, count = 2, max = 2 }
      tenants    = { cpu = 512, memory = 1024, count = 2, max = 2 }
      mcp        = { cpu = 512, memory = 1024, count = 2, max = 2 }
      worker     = { cpu = 1024, memory = 2048, count = 2, max = 4 }
      extraction = { cpu = 2048, memory = 8192, count = 2, max = 4 }
    }
    large = {
      frontend   = { cpu = 1024, memory = 2048, count = 2, max = 2 }
      api        = { cpu = 2048, memory = 4096, count = 3, max = 8 }
      auth       = { cpu = 512, memory = 1024, count = 2, max = 2 }
      tenants    = { cpu = 512, memory = 1024, count = 2, max = 2 }
      mcp        = { cpu = 1024, memory = 2048, count = 2, max = 2 }
      worker     = { cpu = 2048, memory = 4096, count = 3, max = 8 }
      extraction = { cpu = 4096, memory = 16384, count = 3, max = 8 }
    }
  }
  size = local.sizes[var.deployment_size]
}
