#!/usr/bin/env bash
# Generate a private CA, BuildKit server cert and worker client cert.
#
#   bash scripts/buildkit-certs.sh
#   BUILDKIT_DNS=build.example.com BUILDKIT_IP=10.0.0.20 bash scripts/buildkit-certs.sh
#
# Output: data/buildkit/certs/{ca.pem,server-cert.pem,server-key.pem,
#                              client-cert.pem,client-key.pem}
set -euo pipefail

out="${1:-data/buildkit/certs}"
dns="${BUILDKIT_DNS:-buildkit}"
ip="${BUILDKIT_IP:-}"
days="${CERT_DAYS:-825}"

mkdir -p "$out"
chmod 700 "$out"

if [ ! -f "$out/ca.pem" ]; then
  openssl genrsa -out "$out/ca-key.pem" 4096
  openssl req -x509 -new -nodes -key "$out/ca-key.pem" -sha256 -days "$days" \
    -subj "/CN=Ternzer BuildKit CA" -out "$out/ca.pem"
fi

server_san="DNS:${dns},DNS:localhost,IP:127.0.0.1"
if [ -n "$ip" ]; then
  server_san="${server_san},IP:${ip}"
fi

openssl genrsa -out "$out/server-key.pem" 4096
openssl req -new -key "$out/server-key.pem" \
  -subj "/CN=${dns}" -out "$out/server.csr"
cat > "$out/server.ext" <<EOF
subjectAltName=${server_san}
extendedKeyUsage=serverAuth
EOF
openssl x509 -req -in "$out/server.csr" -CA "$out/ca.pem" -CAkey "$out/ca-key.pem" \
  -CAcreateserial -out "$out/server-cert.pem" -days "$days" -sha256 \
  -extfile "$out/server.ext"

openssl genrsa -out "$out/client-key.pem" 4096
openssl req -new -key "$out/client-key.pem" \
  -subj "/CN=ternzer-worker" -out "$out/client.csr"
cat > "$out/client.ext" <<EOF
extendedKeyUsage=clientAuth
EOF
openssl x509 -req -in "$out/client.csr" -CA "$out/ca.pem" -CAkey "$out/ca-key.pem" \
  -CAcreateserial -out "$out/client-cert.pem" -days "$days" -sha256 \
  -extfile "$out/client.ext"

chmod 600 "$out"/*-key.pem "$out"/ca-key.pem
# The rootless BuildKit image runs as UID 1000 and must be able to read its certs.
chown -R "${BUILDKIT_UID:-1000}:${BUILDKIT_GID:-1000}" "$out" 2>/dev/null || true
rm -f "$out"/*.csr "$out"/*.ext "$out"/ca.srl

echo "BuildKit certificates written to $out"
echo "Copy server cert/key + ca.pem to the BuildKit host."
echo "Keep client cert/key + ca.pem on the control plane."
