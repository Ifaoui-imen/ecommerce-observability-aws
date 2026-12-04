# =====================================================
# VPC : le "quartier privé", sur toute la région
# =====================================================
resource "aws_vpc" "main" {
  cidr_block           = var.vpc_cidr
  enable_dns_support   = true # résolution DNS dans le VPC
  enable_dns_hostnames = true # nécessaire pour Cloud Map (noms privés)

  tags = { Name = "${var.project}-vpc" }
}

# =====================================================
# Internet Gateway : le "portail" vers Internet
# =====================================================
resource "aws_internet_gateway" "main" {
  vpc_id = aws_vpc.main.id

  tags = { Name = "${var.project}-igw" }
}

# =====================================================
# Sous-réseaux publics : un par AZ (for_each sur la map)
# =====================================================
resource "aws_subnet" "public" {
  for_each = var.public_subnets

  vpc_id                  = aws_vpc.main.id
  cidr_block              = each.value.cidr
  availability_zone       = each.value.az
  map_public_ip_on_launch = true # IP publique automatique (pas de NAT)

  tags = { Name = "${var.project}-public-${each.key}" }
}

# =====================================================
# Table de routage : "tout ce qui sort du VPC -> IGW"
# =====================================================
resource "aws_route_table" "public" {
  vpc_id = aws_vpc.main.id

  route {
    cidr_block = "0.0.0.0/0"
    gateway_id = aws_internet_gateway.main.id
  }

  tags = { Name = "${var.project}-public-rt" }
}

# Association de la table à CHAQUE sous-réseau public
resource "aws_route_table_association" "public" {
  for_each = aws_subnet.public

  subnet_id      = each.value.id
  route_table_id = aws_route_table.public.id
}

# =====================================================
# Security Groups : les "vigiles"
# =====================================================

# 1. ENI du VPC Link (API Gateway -> services)
resource "aws_security_group" "vpclink" {
  name        = "${var.project}-vpclink-sg"
  description = "ENI du VPC Link API Gateway"
  vpc_id      = aws_vpc.main.id
  tags        = { Name = "${var.project}-vpclink-sg" }
}

# 2. Tâches ECS des microservices Java
resource "aws_security_group" "services" {
  name        = "${var.project}-services-sg"
  description = "Taches ECS des microservices"
  vpc_id      = aws_vpc.main.id
  tags        = { Name = "${var.project}-services-sg" }
}

# 3. Tâche Redis
resource "aws_security_group" "redis" {
  name        = "${var.project}-redis-sg"
  description = "Tache Redis"
  vpc_id      = aws_vpc.main.id
  tags        = { Name = "${var.project}-redis-sg" }
}

# 4. Base RDS PostgreSQL
resource "aws_security_group" "rds" {
  name        = "${var.project}-rds-sg"
  description = "Base RDS PostgreSQL"
  vpc_id      = aws_vpc.main.id
  tags        = { Name = "${var.project}-rds-sg" }
}

# ---------- Règles ENTRANTES : qui peut appeler qui ----------

# Services : ports 8080-8099, UNIQUEMENT depuis le VPC Link
resource "aws_vpc_security_group_ingress_rule" "services_from_vpclink" {
  security_group_id            = aws_security_group.services.id
  referenced_security_group_id = aws_security_group.vpclink.id
  ip_protocol                  = "tcp"
  from_port                    = var.service_port_from
  to_port                      = var.service_port_to
  description                  = "API Gateway (VPC Link) vers microservices"
}

# Redis : port 6379, UNIQUEMENT depuis les services
resource "aws_vpc_security_group_ingress_rule" "redis_from_services" {
  security_group_id            = aws_security_group.redis.id
  referenced_security_group_id = aws_security_group.services.id
  ip_protocol                  = "tcp"
  from_port                    = 6379
  to_port                      = 6379
  description                  = "Microservices vers Redis"
}

# RDS : port 5432, UNIQUEMENT depuis les services
resource "aws_vpc_security_group_ingress_rule" "rds_from_services" {
  security_group_id            = aws_security_group.rds.id
  referenced_security_group_id = aws_security_group.services.id
  ip_protocol                  = "tcp"
  from_port                    = 5432
  to_port                      = 5432
  description                  = "Microservices vers PostgreSQL"
}

# ---------- Règles SORTANTES : tout autorisé ----------
# (atteindre SQS, EventBridge, ECR, CloudWatch, X-Ray, Redis, RDS)
locals {
  all_sgs = {
    vpclink  = aws_security_group.vpclink.id
    services = aws_security_group.services.id
    redis    = aws_security_group.redis.id
    rds      = aws_security_group.rds.id
  }
}

resource "aws_vpc_security_group_egress_rule" "all_out" {
  for_each = local.all_sgs

  security_group_id = each.value
  ip_protocol       = "-1" # tous les protocoles
  cidr_ipv4         = "0.0.0.0/0"
  description       = "Sortie libre"
}