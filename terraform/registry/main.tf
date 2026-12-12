variable "aws_region" {
  type    = string
  default = "us-east-1"
}

variable "project" {
  type    = string
  default = "ecommerce"
}

locals {
  services = toset([
    "auth-service",
    "user-service",
    "product-service",
    "cart-service",
    "order-service",
    "payment-service",
    "inventory-service",
    "notification-service",
  ])
}

# Un dépôt ECR par microservice : ecommerce/order-service, etc.
resource "aws_ecr_repository" "service" {
  for_each = local.services

  name                 = "${var.project}/${each.key}"
  image_tag_mutability = "MUTABLE" # on pourra re-pousser :latest
  force_delete         = true      # destroy possible même avec des images dedans

  image_scanning_configuration {
    scan_on_push = true # analyse de vulnérabilités à chaque push (bonus sécurité)
  }
}

# Ne garder que les 3 dernières images par dépôt (limite le coût de stockage)
resource "aws_ecr_lifecycle_policy" "keep_last_3" {
  for_each   = aws_ecr_repository.service
  repository = each.value.name

  policy = jsonencode({
    rules = [{
      rulePriority = 1
      description  = "Garder environ 3 versions (3 elements par push)"
      selection = {
        tagStatus   = "any"
        countType   = "imageCountMoreThan"
        countNumber = 10
      }
      action = { type = "expire" }
    }]
  })
}