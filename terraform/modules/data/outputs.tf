output "db_address" {
  description = "Nom DNS de la base (à mettre dans SPRING_DATASOURCE_URL)"
  value       = aws_db_instance.postgres.address
}

output "db_port" {
  value = aws_db_instance.postgres.port
}

output "db_identifier" {
  value = aws_db_instance.postgres.identifier
}