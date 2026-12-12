variable "project" {
  type = string
}

variable "subnet_ids" {
  description = "Sous-réseaux où RDS peut se placer (2 AZ minimum)"
  type        = list(string)
}

variable "rds_sg_id" {
  description = "Security Group de la base (port 5432 depuis les services)"
  type        = string
}

variable "db_username" {
  type    = string
  default = "postgres"
}

variable "db_password" {
  type      = string
  sensitive = true
}

variable "instance_class" {
  type    = string
  default = "db.t3.micro"
}