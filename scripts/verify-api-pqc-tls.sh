#!/usr/bin/env bash
set -euo pipefail

# Weekly / CI TLS 1.3, X25519MLKEM768, and March 15, 2027 ECDSA P-256 CA Distrust Audit
#
# Usage:
#   ./scripts/verify-api-pqc-tls.sh [domain1 domain2 ...]
#
# Environment variables:
#   API_DOMAINS   Space-separated list of target API domains (overridden by CLI args)
#   OPENSSL_BIN   Explicit path to OpenSSL >= 3.5.0 binary (optional)

DEFAULT_DOMAINS="opacly-backend-development.up.railway.app generativelanguage.googleapis.com"
DOMAINS_INPUT="${*:-${API_DOMAINS:-$DEFAULT_DOMAINS}}"

detect_openssl() {
  if [[ -n "${OPENSSL_BIN:-}" ]] && [[ -x "${OPENSSL_BIN}" ]]; then
    echo "${OPENSSL_BIN}"
    return 0
  fi

  local candidates=(
    "/home/linuxbrew/.linuxbrew/opt/openssl@3/bin/openssl"
    "/opt/homebrew/opt/openssl@3/bin/openssl"
    "/usr/local/opt/openssl@3/bin/openssl"
    "$(command -v openssl || true)"
  )

  for bin in "${candidates[@]}"; do
    if [[ -n "${bin}" ]] && [[ -x "${bin}" ]]; then
      echo "${bin}"
      return 0
    fi
  done

  return 1
}

OPENSSL_CMD="$(detect_openssl || true)"
if [[ -z "${OPENSSL_CMD}" ]]; then
  echo "ERROR: openssl binary not found." >&2
  exit 1
fi

OPENSSL_VERSION_STR="$("${OPENSSL_CMD}" version)"
echo "Using OpenSSL: ${OPENSSL_VERSION_STR} (${OPENSSL_CMD})"

# Extract MAJOR.MINOR version to check X25519MLKEM768 support (>= 3.5)
OPENSSL_VER_NUM="$(echo "${OPENSSL_VERSION_STR}" | awk '{print $2}' | sed 's/[^0-9.].*//')"
OPENSSL_MAJOR="$(echo "${OPENSSL_VER_NUM}" | cut -d. -f1)"
OPENSSL_MINOR="$(echo "${OPENSSL_VER_NUM}" | cut -d. -f2)"

if (( OPENSSL_MAJOR < 3 )) || (( OPENSSL_MAJOR == 3 && OPENSSL_MINOR < 5 )); then
  echo "ERROR: OpenSSL >= 3.5.0 is required to test X25519MLKEM768 (found ${OPENSSL_VER_NUM})." >&2
  exit 1
fi

failures=0

audit_domain() {
  local domain="$1"
  echo ""
  echo "=================================================================="
  echo "Auditing TLS 1.3 / PQC / CA Chain for: ${domain}:443"
  echo "=================================================================="

  local raw_output
  if ! raw_output="$(echo "" | "${OPENSSL_CMD}" s_client -showcerts -servername "${domain}" -connect "${domain}:443" -groups X25519MLKEM768 2>&1)"; then
    echo "FAIL [${domain}]: TLS handshake with X25519MLKEM768 failed:"
    echo "${raw_output}" | head -n 25
    failures=$((failures + 1))
    return
  fi

  local protocol cipher negotiated_group verify_line
  protocol="$(echo "${raw_output}" | grep -E "^\s*Protocol\s*:" | tail -n 1 | awk -F: '{print $2}' | xargs || true)"
  cipher="$(echo "${raw_output}" | grep -E "^\s*Cipher\s*:" | tail -n 1 | awk -F: '{print $2}' | xargs || true)"
  if [[ -z "${cipher}" ]]; then
    cipher="$(echo "${raw_output}" | grep -E "Cipher is " | tail -n 1 | sed -E 's/.*Cipher is ([^ ]+).*/\1/' | xargs || true)"
  fi
  negotiated_group="$(echo "${raw_output}" | grep -E "Negotiated TLS1\.3 group:" | tail -n 1 | awk -F: '{print $2}' | xargs || true)"
  verify_line="$(echo "${raw_output}" | grep -E "Verification:" | tail -n 1 || true)"

  echo "  Protocol          : ${protocol:-unknown}"
  echo "  Cipher            : ${cipher:-unknown}"
  echo "  Negotiated Group  : ${negotiated_group:-unknown}"
  echo "  Chain Verification: ${verify_line:-unknown}"

  if [[ "${protocol}" != "TLSv1.3" ]]; then
    echo "FAIL [${domain}]: Expected Protocol TLSv1.3, got '${protocol}'."
    failures=$((failures + 1))
  fi

  if [[ "${negotiated_group}" != *"X25519MLKEM768"* ]]; then
    echo "FAIL [${domain}]: Server did not negotiate X25519MLKEM768 (got '${negotiated_group}')."
    failures=$((failures + 1))
  fi

  if [[ "${verify_line}" != *"OK"* ]]; then
    echo "FAIL [${domain}]: Certificate chain verification failed (${verify_line})."
    failures=$((failures + 1))
  fi

  # Split PEM certificates from s_client output into temp files and inspect each CA cert (index >= 1)
  local tmp_dir
  tmp_dir="$(mktemp -d)"
  trap 'rm -rf "${tmp_dir}"' RETURN

  awk -v outdir="${tmp_dir}" '
    /-----BEGIN CERTIFICATE-----/ { in_cert=1; idx++; file=sprintf("%s/cert_%02d.pem", outdir, idx) }
    in_cert { print > file }
    /-----END CERTIFICATE-----/ { in_cert=0; close(file) }
  ' <<< "${raw_output}"

  local cert_files=("${tmp_dir}"/cert_*.pem)
  if [[ ${#cert_files[@]} -lt 2 ]]; then
    echo "FAIL [${domain}]: Incomplete certificate chain returned (only ${#cert_files[@]} cert(s))."
    failures=$((failures + 1))
    return
  fi

  local idx=0
  for cert_file in "${cert_files[@]}"; do
    local subject issuer cert_text key_info
    subject="$("${OPENSSL_CMD}" x509 -in "${cert_file}" -noout -subject | sed 's/^subject=//')"
    issuer="$("${OPENSSL_CMD}" x509 -in "${cert_file}" -noout -issuer | sed 's/^issuer=//')"
    cert_text="$("${OPENSSL_CMD}" x509 -in "${cert_file}" -noout -text)"
    key_info="$(echo "${cert_text}" | grep -E "Public Key Algorithm:|Public-Key:|ASN1 OID:|NIST CURVE:" | xargs)"

    if (( idx == 0 )); then
      echo "  [Leaf depth=0] ${subject}"
      echo "    Key: ${key_info}"
      if echo "${cert_text}" | grep -qiE "prime256v1|secp256r1|NIST CURVE: P-256"; then
        echo "    INFO: Leaf certificate uses ECDSA P-256 (allowed, though P-384/RSA recommended for long-lived certs)."
      fi
    else
      echo "  [CA   depth=${idx}] ${subject}"
      echo "    Issuer: ${issuer}"
      echo "    Key   : ${key_info}"
      if echo "${cert_text}" | grep -qiE "prime256v1|secp256r1|NIST CURVE: P-256"; then
        echo "FAIL [${domain}]: Intermediate/Root CA at depth=${idx} uses ECDSA P-256 (violates March 15, 2027 CA distrust policy)!"
        failures=$((failures + 1))
      fi
    fi

    idx=$((idx + 1))
  done
}

for domain in ${DOMAINS_INPUT}; do
  audit_domain "${domain}"
done

echo ""
if (( failures > 0 )); then
  echo "AUDIT FAILED: ${failures} check(s) failed."
  exit 1
fi

echo "AUDIT PASSED: All domains support TLS 1.3, X25519MLKEM768, and non-P-256 CA chains."
