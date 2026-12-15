output "app_url" {
  description = "Public URL of the application."
  value       = local.public_url
}

output "ecr_repositories" {
  description = "Image repositories for CI to push to."
  value       = { for key, repo in aws_ecr_repository.app : key => repo.repository_url }
}

output "ecs_cluster" {
  description = "ECS cluster name."
  value       = aws_ecs_cluster.main.name
}

output "ecs_services" {
  description = "ECS service names."
  value       = { backend = aws_ecs_service.backend.name, frontend = aws_ecs_service.frontend.name }
}

output "task_definition_families" {
  description = "Task definition families, used by the deploy workflow."
  value       = { backend = aws_ecs_task_definition.backend.family, frontend = aws_ecs_task_definition.frontend.family }
}

output "database_endpoint" {
  description = "RDS endpoint (private)."
  value       = aws_db_instance.main.endpoint
}

output "database_secret_arn" {
  description = "Secrets Manager secret holding the RDS-managed master credentials."
  value       = local.db_secret_arn
}

output "github_deploy_role_arn" {
  description = "Role for the GitHub Actions deploy workflow (set as the AWS_DEPLOY_ROLE_ARN repository variable)."
  value       = local.github_deploy ? aws_iam_role.github_deploy[0].arn : null
}
