mock_provider "aws" {
  source = "./tests/mocks"
}
mock_provider "random" {}
mock_provider "tls" {}

variables {
  region           = "eu-central-1"
  hostname         = "memory.example.com"
  route53_zone_id  = "Z0123456789ABCDEFGHIJ"
  image_repository = "123456789012.dkr.ecr.eu-central-1.amazonaws.com/nams"
  image_version    = "1.0.0"
  ops_db_uri       = "neo4j+s://abcd1234.databases.neo4j.io"
  ops_db_password  = "ops-password"
}

run "oidc_needs_issuer_client_and_secret" {
  command = plan

  variables {
    identity_provider = "oidc"
  }

  expect_failures = [var.oidc_issuer, var.oidc_client_id, var.oidc_client_secret]
}

run "cognito_sets_its_own_scope" {
  command = plan

  variables {
    oidc_scope = "openid"
  }

  expect_failures = [var.oidc_scope]
}

run "existing_vpc_needs_its_subnets" {
  command = plan

  variables {
    create_vpc = false
  }

  expect_failures = [var.vpc_id, var.private_subnet_ids, var.public_subnet_ids]
}

run "internal_load_balancer_in_existing_vpc_needs_no_public_subnets" {
  command = plan

  variables {
    create_vpc         = false
    load_balancer      = "internal"
    vpc_id             = "vpc-0123456789abcdef0"
    private_subnet_ids = ["subnet-0aaaaaaaaaaaaaaaa", "subnet-0bbbbbbbbbbbbbbbb"]
  }
}

run "no_hosted_zone_needs_a_certificate" {
  command = plan

  variables {
    route53_zone_id = ""
  }

  expect_failures = [var.certificate_arn]
}

run "existing_redis_needs_its_url" {
  command = plan

  variables {
    create_redis = false
  }

  expect_failures = [var.redis_url]
}

run "region_without_the_bedrock_models_is_refused" {
  command = plan

  variables {
    region = "me-central-1"
  }

  expect_failures = [var.region]
}
