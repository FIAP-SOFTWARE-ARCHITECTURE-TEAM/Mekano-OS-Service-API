# Terraform da OS (Mekano-OS-Service-API)

Este repositório provisiona a infraestrutura da OS e, **só ele**, a **rede e o cluster compartilhados** pelos 5 serviços (RN-050-13, ADR-021). Billing, Execution, Registry e Supplies fazem deploy no cluster criado aqui, com namespace, banco e pipeline próprios; nenhum deles cria rede nem cluster.

## Stacks e ordem de aplicação

| Ordem | Pasta | O que cria | State (chave) |
|---|---|---|---|
| 1 | `network/` | VPC, sub-redes públicas e privadas, IGW, NAT, route tables, SG padrão sem regras | `services/os-service/<env>/network/terraform.tfstate` |
| 2 | `cluster/` | EKS (node group, add-ons coredns, kube-proxy, vpc-cni, metrics-server, EBS CSI com IRSA), ingress-nginx (NLB interno), access entries | `services/os-service/<env>/cluster/terraform.tfstate` |
| 3 | `database/` | RDS PostgreSQL da OS | `.../database/...` |
| 4 | `app/` | SNS, SQS e IRSA da OS | `.../app/...` |

`network` e `cluster` são aplicados pelo workflow manual `infra-shared.yml` (plan/apply; sem destroy). `database` e `app` seguem como antes (`infra-database.yml` e `cd.yml`). **Os outros serviços só fazem deploy depois de `network` e `cluster` aplicados.**

## Contrato de descoberta (por tags e nomes)

Os outros serviços descobrem a rede e o cluster **por nomes e tags**, como `terraform/app` e `terraform/database` já fazem. Não há leitura do state desta stack. O consumidor só precisa de permissões de leitura (`ec2:Describe*`, `eks:DescribeCluster`).

| Recurso | Como descobrir |
|---|---|
| VPC | `data "aws_vpc"` com filtro `tag:Name = mekano-vpc` |
| Sub-redes privadas (EKS, RDS, cargas internas) | `data "aws_subnets"` com `vpc-id` da VPC e tag `kubernetes.io/role/internal-elb = 1` |
| Sub-redes públicas | `data "aws_subnets"` com `vpc-id` da VPC e tag `kubernetes.io/role/elb = 1` |
| Cluster EKS | `data "aws_eks_cluster"` com `name = mekano-eks` (traz endpoint, issuer OIDC, SG e `vpc_config`) |
| Provedor OIDC (trust do IRSA) | `data "aws_iam_openid_connect_provider"` com a URL do issuer retornado pelo cluster |

As sub-redes também levam a tag `kubernetes.io/cluster/mekano-eks = shared`. Os mesmos valores existem como `output` do Terraform de cada stack (`vpc_id`, `private_subnet_ids`, `cluster_name`, `cluster_endpoint`, `oidc_provider_arn`, `node_security_group_id` etc.), úteis a quem opera as stacks. Os nomes `mekano-vpc` e `mekano-eks` são o contrato: não os altere sem avisar os demais serviços.

## Ambiente único e risco aceito

- **Ambiente único na AWS (ADR-023):** existe um só ambiente, por isso os nomes acima não levam sufixo de ambiente. A variável `environment` só alimenta a tag `Environment` e a chave do state.
- **Endpoint público do EKS aberto (ADR-022):** `cluster_endpoint_public_access = true` com CIDR `0.0.0.0/0` é risco aceito pelo operador, pois a CD no GitHub Actions precisa aplicar manifestos no cluster. A autenticação segue por IAM e access entries. Se o risco deixar de ser aceito, restrinja `cluster_endpoint_public_access_cidrs`.

Decisões em `Mekano/DECISIONS.md`.

## Uso local (sem credenciais)

```
terraform -chdir=terraform/network fmt -check
terraform -chdir=terraform/network init -backend=false
terraform -chdir=terraform/network validate
```

Idem para `cluster`, `database` e `app`. Para plan/apply real, copie `backend.hcl.example` e `terraform.tfvars.example` (que não são versionados quando preenchidos) e use credenciais por OIDC/SSO; **nunca** versione `*.tfvars`, `*.tfstate` ou credenciais.

## Acesso ao cluster

A role que executa o apply do `cluster` recebe admin por ser a criadora. Roles de CD diferentes (dos outros serviços) entram em `admin_principal_arns` (variável do workflow: `EKS_ADMIN_PRINCIPAL_ARNS`, lista JSON de ARNs).
