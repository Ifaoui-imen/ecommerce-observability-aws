output "bus_name" {
  value = aws_cloudwatch_event_bus.main.name
}

output "bus_arn" {
  value = aws_cloudwatch_event_bus.main.arn
}

output "queue_urls" {
  value = { for k, q in aws_sqs_queue.main : k => q.id }
}

output "queue_arns" {
  value = { for k, q in aws_sqs_queue.main : k => q.arn }
}

output "dlq_names" {
  description = "Noms des DLQ (pour les alarmes de la phase 3)"
  value       = { for k, q in aws_sqs_queue.dlq : k => q.name }
}