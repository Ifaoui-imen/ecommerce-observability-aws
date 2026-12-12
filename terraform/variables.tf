variable "aws_region" {
  description = "Région AWS (imposée par le Learner Lab)"
  type        = string
  default     = "us-east-1"
}

variable "project" {
  description = "Préfixe des noms de ressources"
  type        = string
  default     = "ecommerce"
}

variable "db_password" {
  description = "Mot de passe maître de RDS (défini dans terraform.tfvars, jamais commité)"
  type        = string
  sensitive   = true
}