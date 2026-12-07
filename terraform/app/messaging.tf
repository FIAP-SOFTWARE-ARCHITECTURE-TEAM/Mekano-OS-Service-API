# Tópico SNS FIFO de eventos de domínio da Ordem de Serviço
resource "aws_sns_topic" "os_events" {
  name                        = "${var.sns_topic_name}.fifo"
  fifo_topic                  = true
  content_based_deduplication = true

  tags = {
    Name = "${var.sns_topic_name}.fifo"
  }
}

# Dead-Letter Queue (DLQ) para mensagens inbound que falharem após maxReceiveCount
resource "aws_sqs_queue" "os_inbound_dlq" {
  name       = "${var.sqs_inbound_queue_name}-dlq.fifo"
  fifo_queue = true

  message_retention_seconds = 1209600 # 14 dias

  tags = {
    Name = "${var.sqs_inbound_queue_name}-dlq.fifo"
  }
}

# Fila SQS FIFO de consumo de eventos recebidos pela OS (Orçamento / Pagamento)
resource "aws_sqs_queue" "os_inbound" {
  name                        = "${var.sqs_inbound_queue_name}.fifo"
  fifo_queue                  = true
  content_based_deduplication = true
  visibility_timeout_seconds  = 60

  redrive_policy = jsonencode({
    deadLetterTargetArn = aws_sqs_queue.os_inbound_dlq.arn
    maxReceiveCount     = var.sqs_max_receive_count
  })

  tags = {
    Name = "${var.sqs_inbound_queue_name}.fifo"
  }
}
