output "vpc_id" {
  description = "ID da VPC compartilhada."
  value       = aws_vpc.this.id
}

output "vpc_cidr_block" {
  description = "Bloco CIDR da VPC compartilhada."
  value       = aws_vpc.this.cidr_block
}

output "public_subnet_ids" {
  description = "IDs das sub-redes públicas."
  value       = aws_subnet.public[*].id
}

output "private_subnet_ids" {
  description = "IDs das sub-redes privadas (EKS, RDS e demais cargas)."
  value       = aws_subnet.private[*].id
}

output "private_route_table_ids" {
  description = "IDs das route tables privadas."
  value       = aws_route_table.private[*].id
}

output "availability_zones" {
  description = "Zonas de disponibilidade configuradas."
  value       = var.availability_zones
}
