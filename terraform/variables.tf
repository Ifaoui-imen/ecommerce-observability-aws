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