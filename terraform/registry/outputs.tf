output "repository_urls" {
  description = "URL de chaque dépôt, à utiliser pour docker push et dans ECS"
  value       = { for k, r in aws_ecr_repository.service : k => r.repository_url }
}