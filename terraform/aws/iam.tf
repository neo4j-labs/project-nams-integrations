locals {
  # <account>.dkr.ecr.<region>.amazonaws.com/<path>: the execution roles get
  # pull access to exactly the NAMS repositories under <path>.
  ecr_match = try(regex("^([0-9]{12})\\.dkr\\.ecr\\.([a-z0-9-]+)\\.amazonaws\\.com(?:\\.cn)?/(.+)$", var.image_repository), null)
  is_ecr    = local.ecr_match != null
  ecr       = local.is_ecr ? local.ecr_match : ["", "", ""]

  ecs_tasks_trust = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "ecs-tasks.amazonaws.com" }
      Action    = "sts:AssumeRole"
      Condition = { StringEquals = { "aws:SourceAccount" = local.account_id } }
    }]
  })
}

# One execution role per workload: each reads only the secrets its container
# is given.
resource "aws_iam_role" "execution" {
  for_each = local.workloads

  name               = "${var.name_prefix}-${each.key}-execution"
  description        = "NAMS ${each.key}: pull the image, write logs, read its secrets"
  assume_role_policy = local.ecs_tasks_trust
}

resource "aws_iam_role_policy" "execution" {
  for_each = local.workloads

  name = "execution"
  role = aws_iam_role.execution[each.key].id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = concat(
      [for statement in [
        { Sid = "EcrAuth", Effect = "Allow", Action = "ecr:GetAuthorizationToken", Resource = "*" },
        {
          Sid      = "EcrPull"
          Effect   = "Allow"
          Action   = ["ecr:BatchGetImage", "ecr:GetDownloadUrlForLayer", "ecr:BatchCheckLayerAvailability"]
          Resource = "arn:${local.partition}:ecr:${local.ecr[1]}:${local.ecr[0]}:repository/${local.ecr[2]}/${each.value.image}"
        },
      ] : statement if local.is_ecr],
      [
        {
          Sid      = "Logs"
          Effect   = "Allow"
          Action   = ["logs:CreateLogStream", "logs:PutLogEvents"]
          Resource = "${aws_cloudwatch_log_group.svc[each.key].arn}:*"
        },
        {
          Sid      = "Secrets"
          Effect   = "Allow"
          Action   = "secretsmanager:GetSecretValue"
          Resource = sort(distinct([for env, secret in local.workload_secrets[each.key] : local.secret_arns[secret]]))
        },
      ],
      [for statement in [
        { Sid = "Decrypt", Effect = "Allow", Action = "kms:Decrypt", Resource = var.kms_key_arn },
      ] : statement if var.kms_key_arn != ""],
    )
  })
}

resource "aws_iam_role" "extraction" {
  name               = "${var.name_prefix}-extraction-task"
  description        = "NAMS entity-extraction: invoke the Bedrock models"
  assume_role_policy = local.ecs_tasks_trust
}

# A cross-region inference profile routes to the foundation model in any
# region of its geography, so the foundation-model ARN carries no region.
resource "aws_iam_role_policy" "extraction_bedrock" {
  name = "bedrock"
  role = aws_iam_role.extraction.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect = "Allow"
      Action = ["bedrock:InvokeModel", "bedrock:InvokeModelWithResponseStream"]
      Resource = [
        "arn:${local.partition}:bedrock:${var.region}:${local.account_id}:inference-profile/${local.bedrock_chat_models[var.region]}",
        "arn:${local.partition}:bedrock:*::foundation-model/${local.haiku}",
        "arn:${local.partition}:bedrock:::foundation-model/${local.haiku}",
        "arn:${local.partition}:bedrock:${var.region}::foundation-model/${local.titan_v2}",
      ]
    }]
  })
}
