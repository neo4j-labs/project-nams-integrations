# project-nams-integrations

Templates and integrations that run alongside
[NAMS](https://github.com/neo4j-labs/project-nams), the Neo4j Agent Memory
Service.

## Terraform templates

Each directory under `terraform/` is a root module that deploys NAMS in
self-hosted mode (`NAMS_DEPLOYMENT=self-hosted`) in the operator's own cloud
account. The settings they write are described in the NAMS
[self-hosted guide](https://github.com/neo4j-labs/project-nams/blob/development/docs/self-hosted.adoc).

| Template | Runs NAMS on |
|---|---|
| [`terraform/aws`](terraform/aws) | ECS Fargate, ElastiCache for Valkey, Cognito or your OIDC provider, Bedrock |

No template deploys Neo4j: the ops database and the workspace databases are the
operator's.
