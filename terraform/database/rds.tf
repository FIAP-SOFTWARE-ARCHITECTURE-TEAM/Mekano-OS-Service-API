locals {
  name_prefix = "${var.service_name}-${var.environment}"
}

resource "aws_db_subnet_group" "os" {
  name        = "${local.name_prefix}-db-subnet-group"
  description = "Subnets privadas para o RDS exclusivo do ${var.service_name} (${var.environment})"
  subnet_ids  = data.aws_subnets.private.ids

  tags = {
    Name = "${local.name_prefix}-db-subnet-group"
  }
}

resource "aws_security_group" "rds" {
  name        = "${local.name_prefix}-rds-sg"
  description = "Permite acesso PostgreSQL (5432) apenas a partir do EKS na VPC compartilhada"
  vpc_id      = data.aws_vpc.shared.id

  ingress {
    description     = "PostgreSQL from EKS nodes or shared VPC"
    from_port       = 5432
    to_port         = 5432
    protocol        = "tcp"
    security_groups = var.eks_nodes_security_group_id != "" ? [var.eks_nodes_security_group_id] : null
    cidr_blocks     = var.eks_nodes_security_group_id == "" ? [data.aws_vpc.shared.cidr_block] : null
  }

  tags = {
    Name = "${local.name_prefix}-rds-sg"
  }
}

resource "random_password" "db" {
  length           = 24
  special          = true
  override_special = "!#$%&*()-_=+[]{}<>:?"
}

resource "aws_db_instance" "os" {
  identifier     = "${local.name_prefix}-db"
  engine         = "postgres"
  engine_version = "16"
  instance_class = var.db_instance_class

  allocated_storage     = var.db_allocated_storage
  max_allocated_storage = var.db_max_allocated_storage
  storage_type          = "gp3"
  storage_encrypted     = true

  db_name  = var.db_name
  username = var.db_username
  password = random_password.db.result
  port     = 5432

  db_subnet_group_name   = aws_db_subnet_group.os.name
  vpc_security_group_ids = [aws_security_group.rds.id]
  publicly_accessible    = false
  multi_az               = var.db_multi_az

  backup_retention_period   = var.db_backup_retention_period
  deletion_protection       = var.db_deletion_protection
  skip_final_snapshot       = var.db_skip_final_snapshot
  final_snapshot_identifier = var.db_skip_final_snapshot ? null : "${local.name_prefix}-final-snapshot"

  tags = {
    Name = "${local.name_prefix}-db"
  }
}

resource "aws_secretsmanager_secret" "db" {
  name                    = "${var.project_name}/${var.environment}/${var.service_name}/db"
  description             = "Credenciais do RDS PostgreSQL do ${var.service_name}"
  recovery_window_in_days = var.environment == "prod" ? 30 : 0
}

resource "aws_secretsmanager_secret_version" "db" {
  secret_id = aws_secretsmanager_secret.db.id
  secret_string = jsonencode({
    username = aws_db_instance.os.username
    password = random_password.db.result
    dbname   = aws_db_instance.os.db_name
    host     = aws_db_instance.os.address
    port     = aws_db_instance.os.port
    jdbc_url = "jdbc:postgresql://${aws_db_instance.os.address}:${aws_db_instance.os.port}/${aws_db_instance.os.db_name}"
  })
}
