terraform {
  required_version = ">= 1.6.0"

  # Configurado via -backend-config=backend.hcl (state independente dos recursos AWS da aplicação)
  backend "s3" {}

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.0"
    }
  }
}

provider "aws" {
  region = var.aws_region

  default_tags {
    tags = {
      Project     = var.project_name
      Service     = var.service_name
      Component   = "app-aws"
      Environment = var.environment
      ManagedBy   = "terraform"
    }
  }
}
