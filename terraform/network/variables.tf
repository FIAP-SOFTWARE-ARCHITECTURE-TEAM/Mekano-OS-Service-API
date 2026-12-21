variable "aws_region" {
  description = "Região AWS da rede compartilhada."
  type        = string
  default     = "us-east-1"
}

variable "project_name" {
  description = "Nome do projeto (prefixo dos recursos compartilhados)."
  type        = string
  default     = "mekano"
}

variable "service_name" {
  description = "Repositório/serviço dono desta stack (a rede é criada só pela OS, ADR-021)."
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

variable "cluster_name" {
  description = "Nome do cluster EKS compartilhado (usado nas tags de descoberta de sub-redes do Kubernetes)."
  type        = string
  default     = "mekano-eks"
}

variable "vpc_cidr" {
  description = "Bloco CIDR da VPC compartilhada."
  type        = string
  default     = "10.20.0.0/16"
}

variable "availability_zones" {
  description = "Zonas de disponibilidade utilizadas (mínimo 2, exigência do EKS e do RDS)."
  type        = list(string)
  default     = ["us-east-1a", "us-east-1b"]

  validation {
    condition     = length(var.availability_zones) >= 2
    error_message = "Informe ao menos 2 zonas de disponibilidade."
  }
}

variable "public_subnet_cidrs" {
  description = "CIDRs das sub-redes públicas (1 por AZ, mesma ordem de availability_zones)."
  type        = list(string)
  default     = ["10.20.0.0/20", "10.20.16.0/20"]
}

variable "private_subnet_cidrs" {
  description = "CIDRs das sub-redes privadas (1 por AZ, mesma ordem de availability_zones)."
  type        = list(string)
  default     = ["10.20.128.0/20", "10.20.144.0/20"]
}

variable "single_nat_gateway" {
  description = "Se true, usa um único NAT Gateway (menor custo, sem redundância por AZ)."
  type        = bool
  default     = true
}
