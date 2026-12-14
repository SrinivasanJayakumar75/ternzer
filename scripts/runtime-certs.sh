#!/usr/bin/env bash
# Generate certificates for Docker's TLS socket on the runtime host.
#
#   RUNTIME_DNS=runtime.example.com RUNTIME_IP=10.0.0.20 \
#     bash scripts/runtime-certs.sh
#
# Output: data/runtime/certs/
#   Control plane: ca.pem, cert.pem, key.pem
#   Runtime host:  ca.pem, server-cert.pem, server-key.pem
set -euo pipefail

out="${1:-data/runtime/certs}"
dns="${RUNTIME_DNS:-runtime}"
ip="${RUNTIME_IP:-}"
days="${CERT_DAYS:-825}"

mkdir -p "$out"
chmod 700 "$out"

if [ ! -f "$out/ca.pem" ]; then
  openssl genrsa -out "$out/ca-key.pem" 4096
  openssl req -x509 -new -nodes -key "$out/ca-key.pem" -sha256 -days "$days" \
    -subj "/CN=Ternzer Runtime CA" -out "$out/ca.pem"
fi

san="DNS:${dns},DNS:localhost,IP:127.0.0.1"
if [ -n "$ip" ]; then san="${san},IP:${ip}"; fi

openssl genrsa -out "$out/server-key.pem" 4096
openssl req -new -key "$out/server-key.pem" -subj "/CN=${dns}" -out "$out/server.csr"
cat > "$out/server.ext" <<EOF
subjectAltName=${san}
extendedKeyUsage=serverAuth
EOF
openssl x509 -req -in "$out/server.csr" -CA "$out/ca.pem" -CAkey "$out/ca-key.pem" \
  -CAcreateserial -out "$out/server-cert.pem" -days "$days" -sha256 -extfile "$out/server.ext"

openssl genrsa -out "$out/key.pem" 4096
openssl req -new -key "$out/key.pem" -subj "/CN=ternzer-control" -out "$out/client.csr"
cat > "$out/client.ext" <<EOF
extendedKeyUsage=clientAuth
EOF
openssl x509 -req -in "$out/client.csr" -CA "$out/ca.pem" -CAkey "$out/ca-key.pem" \
  -CAcreateserial -out "$out/cert.pem" -days "$days" -sha256 -extfile "$out/client.ext"

chmod 600 "$out"/*-key.pem "$out"/key.pem "$out"/ca-key.pem
rm -f "$out"/*.csr "$out"/*.ext "$out"/ca.srl

echo "Runtime certificates written to $out"
echo "Runtime host: ca.pem, server-cert.pem, server-key.pem"
echo "Control plane: ca.pem, cert.pem, key.pem"
