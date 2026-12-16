variable "name" {
  description = "Nom du microservice (ex : order-service)"
  type        = string
}

variable "project" {
  type = string
}

variable "aws_region" {
  type = string
}

variable "cluster_id" {
  type = string
}

variable "image" {
  description = "Image ECR complète, avec le tag"
  type        = string
}

variable "container_port" {
  type = number
}

variable "cpu" {
  description = "CPU de la tâche (1024 = 1 vCPU)"
  type        = number
  default     = 512
}

variable "memory" {
  description = "Mémoire de la tâche en Mo"
  type        = number
  default     = 1024
}

variable "environment" {
  description = "Variables d'environnement du conteneur principal"
  type        = map(string)
  default     = {}
}

variable "subnet_ids" {
  type = list(string)
}

variable "security_group_ids" {
  type = list(string)
}

variable "target_group_arn" {
  description = "Groupe cible de l'ALB (null tant que l'ALB n'existe pas)"
  type        = string
  default     = null
}

variable "execution_role_arn" {
  type = string
}

variable "task_role_arn" {
  type = string
}

variable "desired_count" {
  type    = number
  default = 1
}

variable "log_retention_days" {
  type    = number
  default = 7
}