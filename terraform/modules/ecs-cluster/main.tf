# Le cluster : un regroupement logique (aucune machine avec Fargate)
resource "aws_ecs_cluster" "main" {
  name = "${var.project}-cluster"

  setting {
    name  = "containerInsights"
    value = "disabled" # métriques détaillées payantes : on garde nos métriques EMF
  }
}

