#!/usr/bin/env bash
# ==============================================================================
# MyGadget — Runner Pengujian Terpadu (Tahap 8A)
#
# Menjalankan seluruh skrip uji di tests/ berurutan:
#   1. tests/verify_docs.py
#   2. tests/security_check.sh (memakai akun uji sementara yang dihapus di akhir)
#   3. tests/cart_orders_check.sh
#   4. tests/midtrans_check.sh
#   5. tests/admin_orders_check.sh
#
# Cara pakai:
#   ./tests/run_all.sh [BASE_URL]
#   Default BASE_URL: http://127.0.0.1/mygadget-api
# ==============================================================================

set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BASE_URL="${1:-http://127.0.0.1/mygadget-api}"
BASE_URL="${BASE_URL%/}"

SEC_USER="uji-runall-user@example.com"
SEC_ADMIN="uji-runall-admin@example.com"
SEC_PASS="UjiRunAll_$(head -c 10 /dev/urandom | od -An -tx1 | tr -d ' \n')"

cleanup() {
    if command -v php >/dev/null 2>&1 && [ -r /var/www/html/mygadget-api/config/database.php ]; then
        php -r '
            require "/var/www/html/mygadget-api/config/database.php";
            $stmt = $conn->prepare("DELETE FROM users WHERE email IN (?, ?)");
            $stmt->bind_param("ss", $argv[1], $argv[2]);
            $stmt->execute();
            $stmt->close();
        ' "$SEC_USER" "$SEC_ADMIN" >/dev/null 2>&1 || true
    fi
    unset SEC_PASS
}
trap cleanup EXIT INT TERM

TOTAL_PASS=0
TOTAL_FAIL=0
TOTAL_SKIP=0
OVERALL_FAIL=0

declare -a SUMMARY_ROWS=()

record_summary() {
    local name="$1"
    local exit_code="$2"
    local output="$3"
    local p f s status

    p=$(printf '%s\n' "$output" | grep -c '^\[LULUS\]' || true)
    f=$(printf '%s\n' "$output" | grep -c '^\[GAGAL\]' || true)
    s=$(printf '%s\n' "$output" | grep -c '^\[LEWATI\]' || true)

    TOTAL_PASS=$((TOTAL_PASS + p))
    TOTAL_FAIL=$((TOTAL_FAIL + f))
    TOTAL_SKIP=$((TOTAL_SKIP + s))

    if [ "$exit_code" -eq 0 ] && [ "$f" -eq 0 ]; then
        if [ "$s" -gt 0 ]; then
            status="LULUS (ada dilewati)"
        else
            status="LULUS"
        fi
    else
        status="GAGAL (exit=$exit_code)"
        OVERALL_FAIL=1
    fi

    SUMMARY_ROWS+=("$(printf '%-26s | %5d | %5d | %6d | %s' "$name" "$p" "$f" "$s" "$status")")
}

echo "=============================================================================="
echo " MyGadget — Pengujian Terpadu (run_all.sh)"
echo " Target API: $BASE_URL"
echo "=============================================================================="

# 1. verify_docs.py
echo ""
echo ">>> [1/11] Menjalankan tests/verify_docs.py"
OUT=$(python3 "$SCRIPT_DIR/verify_docs.py" 2>&1)
RC=$?
printf '%s\n' "$OUT"
record_summary "verify_docs.py" "$RC" "$OUT"

# 2. security_check.sh (siapkan 2 akun sementara agar semua grup A-H teruji penuh)
echo ""
echo ">>> [2/11] Menjalankan tests/security_check.sh"
curl -sS -o /dev/null -X POST -H "Content-Type: application/json" \
    --data-binary "{\"name\":\"Uji RunAll User\",\"email\":\"$SEC_USER\",\"password\":\"$SEC_PASS\",\"password_confirmation\":\"$SEC_PASS\"}" \
    "${BASE_URL}/api/register"
curl -sS -o /dev/null -X POST -H "Content-Type: application/json" \
    --data-binary "{\"name\":\"Uji RunAll Admin\",\"email\":\"$SEC_ADMIN\",\"password\":\"$SEC_PASS\",\"password_confirmation\":\"$SEC_PASS\"}" \
    "${BASE_URL}/api/register"
if command -v php >/dev/null 2>&1 && [ -r /var/www/html/mygadget-api/config/database.php ]; then
    php -r '
        require "/var/www/html/mygadget-api/config/database.php";
        $stmt = $conn->prepare("UPDATE users SET role = '\''admin'\'' WHERE email = ?");
        $stmt->bind_param("s", $argv[1]);
        $stmt->execute();
        $stmt->close();
    ' "$SEC_ADMIN"
fi
OUT=$(printf '%s\n%s\n%s\n%s\n' "$SEC_USER" "$SEC_PASS" "$SEC_ADMIN" "$SEC_PASS" \
    | "$SCRIPT_DIR/security_check.sh" "$BASE_URL" 2>&1)
RC=$?
printf '%s\n' "$OUT"
record_summary "security_check.sh" "$RC" "$OUT"
cleanup

# 3. cart_orders_check.sh
echo ""
echo ">>> [3/11] Menjalankan tests/cart_orders_check.sh"
OUT=$("$SCRIPT_DIR/cart_orders_check.sh" "$BASE_URL" 2>&1)
RC=$?
printf '%s\n' "$OUT"
record_summary "cart_orders_check.sh" "$RC" "$OUT"

# 4. midtrans_check.sh
echo ""
echo ">>> [4/11] Menjalankan tests/midtrans_check.sh"
OUT=$("$SCRIPT_DIR/midtrans_check.sh" "$BASE_URL" 2>&1)
RC=$?
printf '%s\n' "$OUT"
record_summary "midtrans_check.sh" "$RC" "$OUT"

# 5. admin_orders_check.sh
echo ""
echo ">>> [5/11] Menjalankan tests/admin_orders_check.sh"
OUT=$("$SCRIPT_DIR/admin_orders_check.sh" "$BASE_URL" 2>&1)
RC=$?
printf '%s\n' "$OUT"
record_summary "admin_orders_check.sh" "$RC" "$OUT"

# 6. status_history_check.sh
echo ""
echo ">>> [6/11] Menjalankan tests/status_history_check.sh"
OUT=$("$SCRIPT_DIR/status_history_check.sh" "$BASE_URL" 2>&1)
RC=$?
printf '%s\n' "$OUT"
record_summary "status_history_check.sh" "$RC" "$OUT"

# 7. reviews_check.sh
echo ""
echo ">>> [7/11] Menjalankan tests/reviews_check.sh"
OUT=$("$SCRIPT_DIR/reviews_check.sh" "$BASE_URL" 2>&1)
RC=$?
printf '%s\n' "$OUT"
record_summary "reviews_check.sh" "$RC" "$OUT"

# 8. admin_stats_check.sh
echo ""
echo ">>> [8/11] Menjalankan tests/admin_stats_check.sh"
OUT=$("$SCRIPT_DIR/admin_stats_check.sh" "$BASE_URL" 2>&1)
RC=$?
printf '%s\n' "$OUT"
record_summary "admin_stats_check.sh" "$RC" "$OUT"

# 9. shipping_check.sh
echo ""
echo ">>> [9/11] Menjalankan tests/shipping_check.sh"
OUT=$("$SCRIPT_DIR/shipping_check.sh" "$BASE_URL" 2>&1)
RC=$?
printf '%s\n' "$OUT"
record_summary "shipping_check.sh" "$RC" "$OUT"

# 10. refund_check.sh
echo ""
echo ">>> [10/11] Menjalankan tests/refund_check.sh"
OUT=$("$SCRIPT_DIR/refund_check.sh" "$BASE_URL" 2>&1)
RC=$?
printf '%s\n' "$OUT"
record_summary "refund_check.sh" "$RC" "$OUT"

# 11. rajaongkir_check.sh (mode simulasi/cadangan, tanpa key & tanpa kuota API)
echo ""
echo ">>> [11/11] Menjalankan tests/rajaongkir_check.sh"
OUT=$("$SCRIPT_DIR/rajaongkir_check.sh" "$BASE_URL" 2>&1)
RC=$?
printf '%s\n' "$OUT"
record_summary "rajaongkir_check.sh" "$RC" "$OUT"

echo ""
echo "=============================================================================="
echo " RINGKASAN TOTAL PENGUJIAN MYGADGET"
echo "------------------------------------------------------------------------------"
printf "%-26s | %5s | %5s | %6s | %s\n" "Skrip" "LULUS" "GAGAL" "LEWATI" "Status"
echo "------------------------------------------------------------------------------"
for row in "${SUMMARY_ROWS[@]}"; do
    printf "%s\n" "$row"
done
echo "------------------------------------------------------------------------------"
printf "%-26s | %5d | %5d | %6d | %s\n" "TOTAL" "$TOTAL_PASS" "$TOTAL_FAIL" "$TOTAL_SKIP" \
    "$([ "$OVERALL_FAIL" -eq 0 ] && echo "SEMUA LULUS" || echo "ADA YANG GAGAL")"
echo "=============================================================================="

exit "$OVERALL_FAIL"
