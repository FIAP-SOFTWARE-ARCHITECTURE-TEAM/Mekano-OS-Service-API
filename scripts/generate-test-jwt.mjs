#!/usr/bin/env node
// Gera par Ed25519 temporário e um JWT EdDSA assinado (issuer mekano-api) para testes Newman/CI.
import { generateKeyPairSync, sign, randomUUID } from 'node:crypto';
import { writeFileSync } from 'node:fs';

const publicKeyOut = process.argv[2] || '/tmp/os-test-publicKey.pem';
const { publicKey, privateKey } = generateKeyPairSync('ed25519');

writeFileSync(publicKeyOut, publicKey.export({ type: 'spki', format: 'pem' }));

const now = Math.floor(Date.now() / 1000);
const b64url = (obj) => Buffer.from(JSON.stringify(obj)).toString('base64url');
const header = b64url({ alg: 'EdDSA', typ: 'JWT' });
const payload = b64url({
  iss: 'mekano-api',
  aud: 'mekano-api',
  sub: '00000000-0000-0000-0000-000000000099',
  groups: ['admin', 'atendente', 'mecanico'],
  iat: now,
  nbf: now,
  exp: now + 3600,
  jti: randomUUID(),
});

const signingInput = `${header}.${payload}`;
const signature = sign(null, Buffer.from(signingInput), privateKey).toString('base64url');
process.stdout.write(`${signingInput}.${signature}`);
