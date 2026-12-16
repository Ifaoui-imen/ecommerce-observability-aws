# =====================================================
# Infos du compte : ARN de LabRole et adresse du registre ECR
# =====================================================
data "aws_caller_identity" "current" {}

locals {
  account_id   = data.aws_caller_identity.current.account_id
  lab_role_arn = "arn:aws:iam::${local.account_id}:role/LabRole"
  ecr_registry = "${local.account_id}.dkr.ecr.${var.aws_region}.amazonaws.com"

  # Variables communes à tous les microservices Java sur AWS
  common_env = {
    AWS_REGION                     = var.aws_region
    APP_AWS_REGION                 = var.aws_region
    SPRING_CLOUD_AWS_REGION_STATIC = var.aws_region
    AWS_XRAY_DAEMON_ADDRESS        = "127.0.0.1:2000" # sidecar de la même tâche
    AWS_XRAY_CONTEXT_MISSING       = "IGNORE_ERROR"
    AWS_EMF_ENVIRONMENT            = "Local" # EMF sur stdout -> awslogs -> CloudWatch
    JAVA_TOOL_OPTIONS              = "-XX:MaxRAMPercentage=70"
  }

  databases = ["auth_service_db", "userdb", "ai_ecommerce_db", "inventorydb", "order_service"]
}

# =====================================================
# Cluster + annuaire
# =====================================================
module "ecs_cluster" {
  source  = "./modules/ecs-cluster"
  project = var.project

}

# =====================================================
# Tâche ponctuelle db-init : crée les 5 bases (rejouable)
# =====================================================
locals {
  # Pour chaque base : la créer seulement si elle n'existe pas, puis lister les bases
  db_init_script = join(" && ", concat(
    [for db in local.databases :
    "(psql -tAc \"SELECT 1 FROM pg_database WHERE datname='${db}'\" | grep -q 1 || psql -c \"CREATE DATABASE ${db}\")"],
    ["psql -c '\\l'"]
  ))
}

resource "aws_cloudwatch_log_group" "db_init" {
  name              = "/ecs/${var.project}/db-init"
  retention_in_days = 7
}

resource "aws_ecs_task_definition" "db_init" {
  family                   = "${var.project}-db-init"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = "256"
  memory                   = "512"
  execution_role_arn       = local.lab_role_arn
  task_role_arn            = local.lab_role_arn

  container_definitions = jsonencode([{
    name      = "db-init"
    image     = "public.ecr.aws/docker/library/postgres:16-alpine" # contient psql
    essential = true
    command   = ["sh", "-c", local.db_init_script]
    environment = [
      { name = "PGHOST", value = module.data.db_address },
      { name = "PGUSER", value = "postgres" },
      { name = "PGPASSWORD", value = var.db_password },
      { name = "PGDATABASE", value = "postgres" }
    ]
    logConfiguration = {
      logDriver = "awslogs"
      options = {
        "awslogs-group"         = aws_cloudwatch_log_group.db_init.name
        "awslogs-region"        = var.aws_region
        "awslogs-stream-prefix" = "db-init"
      }
    }
  }])
}

# =====================================================
# Premier microservice : order-service
# =====================================================
module "order_service" {
  source = "./modules/ecs-service"

  name           = "order-service"
  project        = var.project
  aws_region     = var.aws_region
  cluster_id     = module.ecs_cluster.cluster_id
  image          = "${local.ecr_registry}/ecommerce/order-service:latest"
  container_port = 8094

  environment = merge(local.common_env, {
    SERVER_PORT                = "8094"
    SPRING_DATASOURCE_URL      = "jdbc:postgresql://${module.data.db_address}:5432/order_service"
    SPRING_DATASOURCE_USERNAME = "postgres"
    SPRING_DATASOURCE_PASSWORD = var.db_password
    AWS_EMF_SERVICE_NAME       = "order-service"
  })

  subnet_ids         = module.network.public_subnet_ids
  security_group_ids = [module.network.security_group_ids["services"]]

  execution_role_arn = local.lab_role_arn
  task_role_arn      = local.lab_role_arn
}