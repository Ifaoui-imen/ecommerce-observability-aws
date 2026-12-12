output "vpc_id" {
  value = module.network.vpc_id
}

output "public_subnet_ids" {
  value = module.network.public_subnet_ids
}

output "security_group_ids" {
  value = module.network.security_group_ids
}

output "event_bus" {
  value = module.messaging.bus_name
}

output "queue_urls" {
  value = module.messaging.queue_urls
}

output "db_address" {
  value = module.data.db_address
}