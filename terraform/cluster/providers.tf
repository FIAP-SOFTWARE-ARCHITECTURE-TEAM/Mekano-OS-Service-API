terraform {
  required_version = ">= 1.6.0"

  # Configurado via -backend-config=backend.hcl (state independente: cluster compartilhado)
  backend "s3" {}

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.0"
    }
    helm = {
      source  = "hashicorp/helm"
      version = "~> 2.16"
    }
  }
}

provider "aws" {
  region = var.aws_region

  default_tags {
    tags = {
      Project     = var.project_name
      Service     = var.service_name
      Component   = "shared-cluster"
      Environment = var.environment
      ManagedBy   = "terraform"
    }
  }
}

# O helm só é usado após o cluster existir (helm_release depende de module.eks).
provider "helm" {
  kubernetes {
    host                   = module.eks.cluster_endpoint
    cluster_ca_certificate = base64decode(module.eks.cluster_certificate_authority_data)

    exec {
      api_version = "client.authentication.k8s.io/v1beta1"
      command     = "aws"
      args        = ["eks", "get-token", "--cluster-name", module.eks.cluster_name, "--region", var.aws_region]
    }
  }
}
