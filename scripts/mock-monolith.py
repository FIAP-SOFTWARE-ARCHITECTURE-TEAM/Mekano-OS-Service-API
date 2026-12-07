#!/usr/bin/env python3
"""Mock HTTP leve de Registry + Supplies (/api/v4) para testes funcionais isolados (Newman/CI)."""

import json
import re
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer


class MockServicesHandler(BaseHTTPRequestHandler):
    def do_GET(self):
        if m := re.match(r"^/api/v4/clientes/([^/]+)$", self.path):
            self._json(200, {"uuid": m.group(1), "isActive": True})
        elif m := re.match(r"^/api/v4/veiculos/([^/]+)$", self.path):
            self._json(200, {
                "uuid": m.group(1),
                "clienteUuid": "11111111-1111-4111-8111-111111111111",
                "isActive": True,
            })
        elif m := re.match(r"^/api/v4/pecas/([^/]+)$", self.path):
            self._json(200, {
                "uuid": m.group(1),
                "descricao": "Pastilha de freio",
                "valorUnitario": 120.00,
                "isActive": True,
            })
        elif m := re.match(r"^/api/v4/servicos/([^/]+)$", self.path):
            self._json(200, {
                "uuid": m.group(1),
                "nome": "Alinhamento",
                "descricao": "Alinhamento e balanceamento",
                "valorUnitario": 90.00,
                "isActive": True,
            })
        else:
            self._json(404, {"error": "not found"})

    def do_POST(self):
        if self.path == "/api/v4/internal/estoque/movimentos":
            self._json(201, {"idempotente": False})
        else:
            self._json(404, {"error": "not found"})

    def _json(self, code, body):
        raw = json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def log_message(self, format, *args):
        pass


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 18080
    HTTPServer(("0.0.0.0", port), MockServicesHandler).serve_forever()
