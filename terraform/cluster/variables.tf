variable "aws_region" {
  description = "Região AWS do cluster compartilhado."
  type        = string
  default     = "us-east-1"
}

variable "project_name" {
  description = "Nome do projeto."
  type        = string
  default     = "mekano"
}

variable "service_name" {
  description = "Repositório/serviço dono desta stack (o cluster é criado só pela OS, ADR-021)."
  type        = string
  default     = "mekano-os-service"
}

variable "environment" {
  description = "Ambiente de implantação (dev, hml, prod). Usado na tag Environment."
  type        = string
  default     = "prod"

  validation {
    condition     = contains(["dev", "hml", "prod"], var.environment)
    error_message = "environment deve ser dev, hml ou prod."
  }
}

variable "vpc_name" {
  description = "Valor da tag Name da VPC compartilhada criada por terraform/network."
  type        = string
  default     = "mekano-vpc"
}

variable "cluster_name" {
  description = "Nome do cluster EKS compartilhado (a CD dos serviços usa mekano-eks por padrão)."
  type        = string
  default     = "mekano-eks"
}

variable "cluster_version" {
  description = "Versão do Kubernetes no EKS."
  type        = string
  default     = "1.32"
}

variable "cluster_endpoint_public_access" {
  description = "Habilita o endpoint público da API do EKS (necessário para a CD no GitHub Actions aplicar manifestos no cluster)."
  type        = bool
  default     = true
}

variable "cluster_endpoint_public_access_cidrs" {
  description = "CIDRs autorizados no endpoint público da API do EKS. Restrinja quando possível."
  type        = list(string)
  default     = ["0.0.0.0/0"]
}

variable "node_instance_types" {
  description = "Tipos de instância EC2 do node group gerenciado."
  type        = list(string)
  default     = ["t3.medium"]
}

variable "node_capacity_type" {
  description = "Tipo de capacidade do node group (ON_DEMAND ou SPOT)."
  type        = string
  default     = "ON_DEMAND"
}

variable "node_min_size" {
  description = "Quantidade mínima de nós."
  type        = number
  default     = 2
}

variable "node_max_size" {
  description = "Quantidade máxima de nós."
  type        = number
  default     = 5
}

variable "node_desired_size" {
  description = "Quantidade desejada de nós."
  type        = number
  default     = 2
}

variable "admin_principal_arns" {
  description = <<-EOT
    ARNs de roles/usuários IAM adicionais com acesso de administrador ao cluster (access entries).
    A role que executa o apply (CD da OS) já recebe admin por ser a criadora do cluster; as roles de CD
    dos outros serviços, quando diferentes, devem ser listadas aqui. Não repita a role criadora.
    Valores são ARNs (não são segredos); informe via tfvars/variável do pipeline, não versione contas reais.
  EOT
  type        = list(string)
  default     = []
}

variable "ingress_nginx_chart_version" {
  description = "Versão do Helm chart ingress-nginx (as ingress dos serviços usam ingressClassName nginx)."
  type        = string
  default     = "4.11.3"
}

variable "ingress_nginx_replicas" {
  description = "Réplicas do controller ingress-nginx."
  type        = number
  default     = 2
}
