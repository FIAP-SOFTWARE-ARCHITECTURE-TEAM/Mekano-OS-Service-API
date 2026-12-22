output "sns_topic_arn" {
  description = "ARN do tópico SNS FIFO os-events."
  value       = aws_sns_topic.os_events.arn
}

output "sqs_inbound_queue_url" {
  description = "URL da fila SQS FIFO os-inbound."
  value       = aws_sqs_queue.os_inbound.url
}

output "sqs_inbound_queue_arn" {
  description = "ARN da fila SQS FIFO os-inbound."
  value       = aws_sqs_queue.os_inbound.arn
}

output "sqs_inbound_dlq_url" {
  description = "URL da DLQ SQS FIFO os-inbound-dlq (OS_INBOUND_DLQ_URL)."
  value       = aws_sqs_queue.os_inbound_dlq.url
}

output "sqs_inbound_dlq_arn" {
  description = "ARN da DLQ SQS FIFO os-inbound-dlq."
  value       = aws_sqs_queue.os_inbound_dlq.arn
}

output "irsa_role_arn" {
  description = "ARN da IAM Role (IRSA) vinculada ao ServiceAccount no EKS."
  value       = aws_iam_role.os_service.arn
}
