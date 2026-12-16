output "vpc_id" {
  value = module.network.vpc_id
}

output "public_subnet_ids" {
  value = module.network.public_subnet_ids
}

output "security_group_ids" {
  value = module.network.security_group_ids
}

output "event_bus" {
  value = module.messaging.bus_name
}

output "queue_urls" {
  value = module.messaging.queue_urls
}

output "db_address" {
  value = module.data.db_address
}

output "cluster_name" {
  value = module.ecs_cluster.cluster_name
}

output "db_init_run_command" {
  description = "Commande prête à l'emploi pour lancer la tâche db-init"
  value = join(" ", [
    "aws ecs run-task",
    "--cluster ${module.ecs_cluster.cluster_name}",
    "--launch-type FARGATE",
    "--task-definition ${aws_ecs_task_definition.db_init.family}",
    "--network-configuration \"awsvpcConfiguration={subnets=[${join(",", module.network.public_subnet_ids)}],securityGroups=[${module.network.security_group_ids["services"]}],assignPublicIp=ENABLED}\"",
    "--query 'tasks[0].taskArn' --output text"
  ])
}