data "aws_eks_cluster" "shared" {
  count = var.vpc_id == "" && var.eks_cluster_name != "" ? 1 : 0
  name  = var.eks_cluster_name
}

locals {
  resolved_vpc_id = var.vpc_id != "" ? var.vpc_id : (
    var.eks_cluster_name != "" ? data.aws_eks_cluster.shared[0].vpc_config[0].vpc_id : null
  )
}

data "aws_vpc" "shared" {
  id = local.resolved_vpc_id

  dynamic "filter" {
    for_each = local.resolved_vpc_id == null ? [1] : []
    content {
      name   = "tag:Name"
      values = [var.vpc_name]
    }
  }
}

data "aws_subnets" "private" {
  filter {
    name   = "vpc-id"
    values = [data.aws_vpc.shared.id]
  }

  tags = var.private_subnet_tags
}
