variable "aws_region" {
  description = "Região AWS onde a infraestrutura compartilhada está provisionada."
  type        = string
  default     = "us-east-1"
}

variable "project_name" {
  description = "Nome do projeto."
  type        = string
  default     = "mekano"
}

variable "service_name" {
  description = "Nome do microserviço."
  type        = string
  default     = "mekano-os-service"
}

variable "environment" {
  description = "Ambiente de implantação (dev, hml, prod)."
  type        = string
  default     = "prod"

  validation {
    condition     = contains(["dev", "hml", "prod"], var.environment)
    error_message = "environment deve ser dev, hml ou prod."
  }
}

# -----------------------------------------------------------------------------
# Infraestrutura Compartilhada (EKS OIDC para IRSA)
# -----------------------------------------------------------------------------
variable "eks_cluster_name" {
  description = "Nome do cluster EKS compartilhado."
  type        = string
}

variable "k8s_namespace" {
  description = "Namespace Kubernetes do ServiceAccount (usado na trust policy do IRSA)."
  type        = string
  default     = "mekano"
}

# -----------------------------------------------------------------------------
# Mensageria (SNS + SQS FIFO)
# -----------------------------------------------------------------------------
variable "sns_topic_name" {
  description = "Nome base do tópico SNS FIFO de eventos da OS."
  type        = string
  default     = "os-events"
}

variable "sqs_inbound_queue_name" {
  description = "Nome base da fila SQS FIFO de entrada da OS."
  type        = string
  default     = "os-inbound"
}

variable "sqs_max_receive_count" {
  description = "Tentativas antes de enviar mensagem para a DLQ."
  type        = number
  default     = 5
}
