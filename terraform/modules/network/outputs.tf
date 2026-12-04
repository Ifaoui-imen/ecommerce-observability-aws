output "vpc_id" {
  value = aws_vpc.main.id
}

output "public_subnet_ids" {
  description = "Liste des ids des sous-réseaux publics"
  value       = [for s in aws_subnet.public : s.id]
}

output "security_group_ids" {
  value = {
    vpclink  = aws_security_group.vpclink.id
    services = aws_security_group.services.id
    redis    = aws_security_group.redis.id
    rds      = aws_security_group.rds.id
  }
}