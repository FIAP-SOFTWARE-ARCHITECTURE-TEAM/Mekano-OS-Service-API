# Rede compartilhada: descoberta por nome e tags (contrato em terraform/README.md, RN-050-13).
# Aplicar `network` antes de `cluster`. Sem state remoto da rede.
data "aws_vpc" "shared" {
  filter {
    name   = "tag:Name"
    values = [var.vpc_name]
  }
}

data "aws_subnets" "private" {
  filter {
    name   = "vpc-id"
    values = [data.aws_vpc.shared.id]
  }

  tags = {
    "kubernetes.io/role/internal-elb" = "1"
  }
}

locals {
  vpc_id             = data.aws_vpc.shared.id
  vpc_cidr_block     = data.aws_vpc.shared.cidr_block
  private_subnet_ids = sort(data.aws_subnets.private.ids)
}
