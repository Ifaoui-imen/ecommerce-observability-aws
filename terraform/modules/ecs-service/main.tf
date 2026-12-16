# =====================================================
# Groupe de logs CloudWatch du service
# (logs JSON + lignes EMF -> métriques)
# =====================================================
resource "aws_cloudwatch_log_group" "service" {
  name              = "/ecs/${var.project}/${var.name}"
  retention_in_days = var.log_retention_days # au-delà, supprimés (coût maîtrisé)
}

# =====================================================
# Définition de tâche : la "recette"
#   - conteneur principal : le microservice
#   - sidecar : le démon X-Ray
# =====================================================
resource "aws_ecs_task_definition" "service" {
  family                   = "${var.project}-${var.name}"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc" # une carte réseau (IP + SG) par tâche
  cpu                      = tostring(var.cpu)
  memory                   = tostring(var.memory)
  execution_role_arn       = var.execution_role_arn # ECS : tirer l'image, écrire les logs
  task_role_arn            = var.task_role_arn      # le code : EventBridge, SQS, X-Ray

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = "X86_64" # nos images sont construites en amd64
  }

  container_definitions = jsonencode([
    {
      name      = var.name
      image     = var.image
      essential = true # s'il s'arrête, toute la tâche s'arrête

      portMappings = [{ containerPort = var.container_port, protocol = "tcp" }]

      # map { CLE = valeur } -> liste [{ name = CLE, value = valeur }] attendue par ECS
      environment = [for k, v in var.environment : { name = k, value = v }]

      logConfiguration = {
        logDriver = "awslogs"
        options = {
          "awslogs-group"         = aws_cloudwatch_log_group.service.name
          "awslogs-region"        = var.aws_region
          "awslogs-stream-prefix" = "app"
        }
      }
    },
    {
      name              = "xray-daemon"
      image             = "public.ecr.aws/xray/aws-xray-daemon:latest"
      essential         = false # s'il plante, le service continue (sans traces)
      cpu               = 32
      memoryReservation = 64

      portMappings = [{ containerPort = 2000, protocol = "udp" }]
      environment  = [{ name = "AWS_REGION", value = var.aws_region }]

      logConfiguration = {
        logDriver = "awslogs"
        options = {
          "awslogs-group"         = aws_cloudwatch_log_group.service.name
          "awslogs-region"        = var.aws_region
          "awslogs-stream-prefix" = "xray"
        }
      }
    }
  ])
}




# =====================================================
# Service ECS : garde "desired_count" tâches en marche
# =====================================================
resource "aws_ecs_service" "service" {
  name            = var.name
  cluster         = var.cluster_id
  task_definition = aws_ecs_task_definition.service.arn
  desired_count   = var.desired_count
  launch_type     = "FARGATE"

  network_configuration {
    subnets          = var.subnet_ids
    security_groups  = var.security_group_ids
    assign_public_ip = true # pas de NAT : l'IP publique permet de joindre ECR, SQS...
  }

  # Inscription dans un groupe cible de l'ALB (étape 2.6).
  # "dynamic" : le bloc n'est créé que si target_group_arn est fourni.
  dynamic "load_balancer" {
    for_each = var.target_group_arn == null ? [] : [var.target_group_arn]
    content {
      target_group_arn = load_balancer.value
      container_name   = var.name
      container_port   = var.container_port
    }
  }

  # Laisser au service le temps de démarrer (Spring Boot) avant les contrôles de santé
  health_check_grace_period_seconds = var.target_group_arn == null ? null : 120
}