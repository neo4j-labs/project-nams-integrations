# terraform/aws

The Terraform template that runs NAMS on ECS Fargate in an operator's account.
Design and decisions: `docs/infrastructure.md`.

- **The container settings follow the NAMS `docs/self-hosted.adoc`.**
  `services.tf` holds them in `go_env`, `frontend_env`, `extraction_env` and
  `workload_secrets`. A variable added to or removed from that page changes
  these maps too.
- **`workload_secrets` is the only list of who reads what.** The execution
  roles in `iam.tf` are built from it, and `tests/wiring.tftest.hcl` fails when
  a role grants a secret its container is not given. Only nams-auth and
  nams-mcp hold `JWT_PRIVATE_KEY_PEM`.
- **`credential-encryption-key` is written once** (`fixed_secrets` in
  `secrets.tf`): `secret_version` rotates every other generated key. A new
  value makes every stored workspace-database password unreadable.
- **Generated and supplied secrets reach no state or plan file**: ephemeral
  values, write-only versions, and `for_each` over secret names, never values.
  The Cognito client secret and a supplied `redis_url` are the two exceptions,
  stated in the README.
- **`region` must be a key of `bedrock_chat_models`** in `main.tf`. Check an
  addition against the Bedrock API (`aws bedrock list-inference-profiles`) for
  Claude Haiku 4.5 and Titan Text Embeddings V2 in that region.
- **Tests run with mock providers** (`terraform test`, `tests/mocks/`). The
  mocks give ARNs only to resources whose ARN the provider validates; the secret
  ARNs stay random so each is distinct. Terraform 1.11 cannot mock ephemeral
  resources, so CI validates on 1.11 and tests on a later release.
