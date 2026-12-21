output "cluster_name" {
  description = "Nome do cluster EKS compartilhado."
  value       = module.eks.cluster_name
}

output "cluster_endpoint" {
  description = "Endpoint da API do cluster EKS."
  value       = module.eks.cluster_endpoint
}

output "cluster_version" {
  description = "Versão do Kubernetes do cluster."
  value       = module.eks.cluster_version
}

output "oidc_provider_arn" {
  description = "ARN do provedor OIDC do EKS (trust policy do IRSA dos serviços)."
  value       = module.eks.oidc_provider_arn
}

output "oidc_provider" {
  description = "Issuer OIDC do EKS sem o prefixo https:// (condições aud/sub do IRSA)."
  value       = module.eks.oidc_provider
}

output "node_security_group_id" {
  description = "Security Group dos nós (origem das regras de entrada dos bancos dos serviços)."
  value       = module.eks.node_security_group_id
}

output "cluster_security_group_id" {
  description = "Security Group do control plane."
  value       = module.eks.cluster_security_group_id
}
