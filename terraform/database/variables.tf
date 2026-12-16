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
# Infraestrutura Compartilhada
# -----------------------------------------------------------------------------
variable "vpc_id" {
  description = "ID explícito da VPC compartilhada (opcional). Quando informado, tem prioridade sobre eks_cluster_name e vpc_name."
  type        = string
  default     = ""
}

variable "eks_cluster_name" {
  description = "Nome do cluster EKS compartilhado (opcional). Quando informado e vpc_id estiver vazio, resolve a VPC exata do cluster via vpc_config."
  type        = string
  default     = ""
}

variable "vpc_name" {
  description = "Valor da tag Name da VPC compartilhada (fallback quando vpc_id e eks_cluster_name não forem informados)."
  type        = string
  default     = "mekano-vpc"
}

variable "private_subnet_tags" {
  description = "Mapa de tags para localizar as subnets privadas/banco na VPC compartilhada."
  type        = map(string)
  default = {
    "kubernetes.io/role/internal-elb" = "1"
  }
}

variable "eks_nodes_security_group_id" {
  description = "ID opcional do Security Group dos worker nodes do EKS. Se vazio, usa o CIDR da VPC."
  type        = string
  default     = ""
}

# -----------------------------------------------------------------------------
# Banco de Dados (RDS PostgreSQL exclusivo)
# -----------------------------------------------------------------------------
variable "db_name" {
  description = "Nome do banco de dados PostgreSQL."
  type        = string
  default     = "mekano_os"
}

variable "db_username" {
  description = "Usuário mestre do banco PostgreSQL."
  type        = string
  default     = "mekano_os"
}

variable "db_instance_class" {
  description = "Classe da instância RDS."
  type        = string
  default     = "db.t4g.micro"
}

variable "db_allocated_storage" {
  description = "Armazenamento inicial do RDS em GB."
  type        = number
  default     = 20
}

variable "db_max_allocated_storage" {
  description = "Limite máximo de autoscaling de disco do RDS em GB."
  type        = number
  default     = 100
}

variable "db_multi_az" {
  description = "Habilita Multi-AZ no RDS."
  type        = bool
  default     = false
}

variable "db_backup_retention_period" {
  description = "Dias de retenção de backup automático do RDS."
  type        = number
  default     = 7
}

variable "db_deletion_protection" {
  description = "Proteção contra exclusão acidental do RDS."
  type        = bool
  default     = false
}

variable "db_skip_final_snapshot" {
  description = "Pular snapshot final ao destruir o RDS."
  type        = bool
  default     = true
}
