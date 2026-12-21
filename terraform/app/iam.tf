locals {
  name_prefix          = "${var.service_name}-${var.environment}"
  eks_oidc_issuer_host = replace(data.aws_eks_cluster.shared.identity[0].oidc[0].issuer, "https://", "")
}

data "aws_iam_policy_document" "irsa_assume_role" {
  statement {
    effect  = "Allow"
    actions = ["sts:AssumeRoleWithWebIdentity"]

    principals {
      type        = "Federated"
      identifiers = [data.aws_iam_openid_connect_provider.eks.arn]
    }

    condition {
      test     = "StringEquals"
      variable = "${local.eks_oidc_issuer_host}:aud"
      values   = ["sts.amazonaws.com"]
    }

    condition {
      test     = "StringEquals"
      variable = "${local.eks_oidc_issuer_host}:sub"
      values   = ["system:serviceaccount:${var.k8s_namespace}:${var.service_name}"]
    }
  }
}

resource "aws_iam_role" "os_service" {
  name               = "${local.name_prefix}-irsa-role"
  assume_role_policy = data.aws_iam_policy_document.irsa_assume_role.json

  tags = {
    Name = "${local.name_prefix}-irsa-role"
  }
}

data "aws_iam_policy_document" "os_messaging" {
  statement {
    sid       = "AllowPublishOsEvents"
    effect    = "Allow"
    actions   = ["sns:Publish"]
    resources = [aws_sns_topic.os_events.arn]
  }

  statement {
    sid    = "AllowConsumeOsInboundQueue"
    effect = "Allow"
    actions = [
      "sqs:ReceiveMessage",
      "sqs:DeleteMessage",
      "sqs:GetQueueAttributes",
      "sqs:ChangeMessageVisibility"
    ]
    resources = [aws_sqs_queue.os_inbound.arn]
  }

  # Mensagem inválida é enviada direto à DLQ pelo consumidor, sem reentrega (RN-047)
  statement {
    sid       = "AllowSendInvalidMessagesToDlq"
    effect    = "Allow"
    actions   = ["sqs:SendMessage"]
    resources = [aws_sqs_queue.os_inbound_dlq.arn]
  }
}

resource "aws_iam_role_policy" "os_messaging" {
  name   = "${local.name_prefix}-messaging-policy"
  role   = aws_iam_role.os_service.id
  policy = data.aws_iam_policy_document.os_messaging.json
}
