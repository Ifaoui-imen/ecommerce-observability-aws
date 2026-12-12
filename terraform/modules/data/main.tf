# =====================================================
# DB Subnet Group : où RDS a le droit de se placer
# (AWS exige 2 sous-réseaux dans 2 AZ)
# =====================================================
resource "aws_db_subnet_group" "main" {
  name       = "${var.project}-db-subnets"
  subnet_ids = var.subnet_ids

  tags = { Name = "${var.project}-db-subnets" }
}

# =====================================================
# Instance RDS PostgreSQL
# =====================================================
resource "aws_db_instance" "postgres" {
  identifier = "${var.project}-db"

  engine         = "postgres"
  engine_version = "16" # même version majeure qu'en local (postgres:16)
  instance_class = var.instance_class

  allocated_storage = 20 # Go, le minimum
  storage_type      = "gp3"

  username = var.db_username
  password = var.db_password

  db_subnet_group_name   = aws_db_subnet_group.main.name
  vpc_security_group_ids = [var.rds_sg_id]
  publicly_accessible    = false # aucune IP publique : joignable seulement depuis le VPC
  multi_az               = false # pas de secours dans l'autre AZ (budget)

  # Observabilité : les logs PostgreSQL partent dans CloudWatch Logs
  enabled_cloudwatch_logs_exports = ["postgresql"]

  # Réglages "projet étudiant" : destruction rapide et sans frais cachés
  backup_retention_period = 0     # pas de sauvegarde automatique
  skip_final_snapshot     = true  # pas de snapshot au destroy
  deletion_protection     = false # destroy autorisé
  apply_immediately       = true

  tags = { Name = "${var.project}-db" }
}