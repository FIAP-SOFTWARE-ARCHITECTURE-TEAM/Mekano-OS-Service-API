#!/usr/bin/env bash
# Lê do Secrets Manager os segredos de autenticação criados pelo Mekano-Serverless (infra/terraform/secrets.tf).
# Uso: auth-secrets.sh <diretório de saída> [identificador do serviço]
#   grava <saida>/publicKey.pem (chave pública Ed25519) e, com identificador, <saida>/service-secret.
# Variável AUTH_SECRETS_PREFIX: padrão mekano/dev/auth (o Serverless usa o sufixo "dev", ADR-023).
set -euo pipefail

saida="$1"
identificador="${2:-}"
prefixo="${AUTH_SECRETS_PREFIX:-mekano/dev/auth}"
umask 077
mkdir -p "$saida"

ler() {
  local valor
  if ! valor=$(aws secretsmanager get-secret-value --secret-id "$1" --query SecretString --output text); then
    echo "::error::Deploy abortado: não foi possível ler o segredo '$1' no Secrets Manager (inexistente, sem valor gravado ou sem permissão secretsmanager:GetSecretValue)." >&2
    exit 1
  fi
  if [ -z "${valor//[[:space:]]/}" ] || [ "$valor" = "None" ] || [[ "$valor" == REPLACE_WITH_* ]]; then
    echo "::error::Deploy abortado: o segredo '$1' está vazio ou com placeholder." >&2
    exit 1
  fi
  printf '%s' "$valor"
}

# A chave pode estar gravada como PEM, PEM em Base64 ou só o corpo Base64 (DER); o resultado é sempre PEM.
chave=$(ler "$prefixo/jwt-public-key")
if [[ "$chave" != *"BEGIN PUBLIC KEY"* ]]; then
  decodificada=$(printf '%s' "$chave" | tr -d '[:space:]' | base64 -d 2>/dev/null | tr -d '\0' || true)
  if [[ "$decodificada" == *"BEGIN PUBLIC KEY"* ]]; then
    chave="$decodificada"
  else
    chave=$(printf -- '-----BEGIN PUBLIC KEY-----\n%s\n-----END PUBLIC KEY-----' "$(printf '%s' "$chave" | tr -d '[:space:]')")
  fi
fi
printf '%s\n' "$chave" | tr -d '\r' > "$saida/publicKey.pem"
if ! openssl pkey -pubin -in "$saida/publicKey.pem" -noout -text 2>/dev/null | grep -q 'ED25519'; then
  echo "::error::Deploy abortado: '$prefixo/jwt-public-key' não contém uma chave pública Ed25519 válida." >&2
  exit 1
fi

if [ -n "$identificador" ]; then
  segredo=$(ler "$prefixo/servico/$identificador")
  echo "::add-mask::$segredo"
  printf '%s' "$segredo" > "$saida/service-secret"
fi
