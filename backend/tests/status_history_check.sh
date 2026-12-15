#!/usr/bin/env bash
# ==============================================================================
# MyGadget — Skrip Uji Timeline Status & Endpoint 30 "Pesanan Diterima" (Tahap 9)
#
# Cara pakai:
#   ./tests/status_history_check.sh [BASE_URL]
#   Default BASE_URL: http://127.0.0.1/mygadget-api
#
# Keamanan data: hanya memakai data uji sementara (uji-osh-* & ZZ-UJI-ORDER)
# yang dibersihkan otomatis pada trap EXIT. Stok produk asli tidak disentuh.
# ==============================================================================

set -u

BASE_URL="${1:-http://127.0.0.1/mygadget-api}"
BASE_URL="${BASE_URL%/}"

if ! command -v curl >/dev/null 2>&1 || ! command -v php >/dev/null 2>&1; then
    echo "Error: skrip ini memerlukan 'curl' dan 'php'."
    exit 1
fi

PASS_COUNT=0
FAIL_COUNT=0

EMAIL_U1="uji-osh-u1@example.com"
EMAIL_U2="uji-osh-u2@example.com"
EMAIL_ADM="uji-osh-adm@example.com"
TEST_PASS="UjiOsh_$(head -c 10 /dev/urandom | od -An -tx1 | tr -d ' \n')"
TOK_U1=""
TOK_U2=""
TOK_ADM=""
TEST_PRODUCT_ID=0

pass_test() {
    printf "[LULUS] %s\n" "$1"
    PASS_COUNT=$((PASS_COUNT + 1))
}

fail_test() {
    printf "[GAGAL] %s (%s)\n" "$1" "$2"
    FAIL_COUNT=$((FAIL_COUNT + 1))
}

check_code() {
    local label="$1"
    local expected="$2"
    local actual="$3"
    if [ "$actual" = "$expected" ]; then
        pass_test "$label (HTTP $actual)"
    else
        fail_test "$label" "diharapkan HTTP $expected, diterima HTTP $actual"
    fi
}

cleanup() {
    php -r '
        require "/var/www/html/mygadget-api/config/database.php";
        $stmt = $conn->prepare("DELETE FROM users WHERE email IN (?, ?, ?)");
        $stmt->bind_param("sss", $argv[1], $argv[2], $argv[3]);
        $stmt->execute();
        $stmt->close();
        $pid = (int)$argv[4];
        if ($pid > 0) {
            $s2 = $conn->prepare("DELETE FROM products WHERE id = ? AND name = '\''ZZ-UJI-ORDER'\''");
            $s2->bind_param("i", $pid);
            $s2->execute();
            $s2->close();
        }
    ' "$EMAIL_U1" "$EMAIL_U2" "$EMAIL_ADM" "$TEST_PRODUCT_ID" >/dev/null 2>&1 || true
    unset TEST_PASS TOK_U1 TOK_U2 TOK_ADM
}
trap cleanup EXIT INT TERM

http_call() {
    local method="$1"
    local path="$2"
    local token="${3:-}"
    local json_body="${4:-}"
    local url="${BASE_URL}/${path#/}"
    local tmp
    tmp=$(mktemp)

    local code
    if [ -n "$token" ] && [ -n "$json_body" ]; then
        code=$(curl -sS -o "$tmp" -w '%{http_code}' -X "$method" \
            -H "Content-Type: application/json" \
            -H "Accept: application/json" \
            -K <(printf 'header = "Authorization: Bearer %s"\n' "$token") \
            --data-binary "$json_body" \
            "$url")
    elif [ -n "$token" ]; then
        code=$(curl -sS -o "$tmp" -w '%{http_code}' -X "$method" \
            -H "Accept: application/json" \
            -K <(printf 'header = "Authorization: Bearer %s"\n' "$token") \
            "$url")
    elif [ -n "$json_body" ]; then
        code=$(curl -sS -o "$tmp" -w '%{http_code}' -X "$method" \
            -H "Content-Type: application/json" \
            -H "Accept: application/json" \
            --data-binary "$json_body" \
            "$url")
    else
        code=$(curl -sS -o "$tmp" -w '%{http_code}' -X "$method" \
            -H "Accept: application/json" \
            "$url")
    fi

    HTTP_CODE="$code"
    HTTP_BODY=$(cat "$tmp")
    rm -f "$tmp"
}

json_get() {
    local body="$1"
    local expr="$2"
    php -r '
        $raw = ltrim($argv[1], "\xEF\xBB\xBF\\");
        $data = json_decode($raw, true);
        if (!is_array($data)) { echo ""; exit; }
        $cur = $data;
        foreach (explode(".", $argv[2]) as $k) {
            if (is_array($cur) && array_key_exists($k, $cur)) {
                $cur = $cur[$k];
            } else {
                echo "";
                exit;
            }
        }
        if (is_bool($cur)) echo $cur ? "true" : "false";
        elseif ($cur === null) echo "null";
        elseif (is_scalar($cur)) echo (string)$cur;
        else echo json_encode($cur);
    ' "$body" "$expr"
}

echo "=============================================================================="
echo " MyGadget — Uji Timeline Status & Pesanan Diterima (Endpoint 23 & 30)"
echo " Target API: $BASE_URL"
echo "=============================================================================="

# Cek read-only: tidak ada pesanan nyata tanpa riwayat setelah migrasi 004
NO_HIST_COUNT=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    echo $conn->query("SELECT COUNT(*) c FROM orders o WHERE NOT EXISTS (SELECT 1 FROM order_status_history h WHERE h.order_id = o.id)")->fetch_assoc()["c"];
')
if [ "$NO_HIST_COUNT" = "0" ]; then
    pass_test "Semua pesanan nyata di database memiliki minimal 1 baris riwayat (tanpa riwayat=0)"
else
    fail_test "Backfill pesanan nyata" "ditemukan $NO_HIST_COUNT pesanan tanpa riwayat"
fi

# Setup data uji sementara
TEST_PRODUCT_ID=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $stmt = $conn->prepare("DELETE FROM users WHERE email IN (?, ?, ?)");
    $stmt->bind_param("sss", $argv[1], $argv[2], $argv[3]);
    $stmt->execute();
    $stmt->close();
    $conn->query("DELETE FROM products WHERE name = '\''ZZ-UJI-ORDER'\''");

    $s = $conn->prepare("INSERT INTO products (name, brand, category, price, stock, description, image_url, specifications) VALUES ('\''ZZ-UJI-ORDER'\'', '\''UjiBrand'\'', '\''Smartphone'\'', 120000, 10, '\''Uji'\'', '\'''\'', '\''{}'\'')");
    $s->execute();
    $id = $conn->insert_id;
    $s->close();
    echo $id;
' "$EMAIL_U1" "$EMAIL_U2" "$EMAIL_ADM")

http_call POST "api/register" "" "{\"name\":\"Uji OSH U1\",\"email\":\"$EMAIL_U1\",\"password\":\"$TEST_PASS\",\"password_confirmation\":\"$TEST_PASS\"}"
http_call POST "api/login" "" "{\"email\":\"$EMAIL_U1\",\"password\":\"$TEST_PASS\"}"
TOK_U1=$(json_get "$HTTP_BODY" "data.token")

http_call POST "api/register" "" "{\"name\":\"Uji OSH U2\",\"email\":\"$EMAIL_U2\",\"password\":\"$TEST_PASS\",\"password_confirmation\":\"$TEST_PASS\"}"
http_call POST "api/login" "" "{\"email\":\"$EMAIL_U2\",\"password\":\"$TEST_PASS\"}"
TOK_U2=$(json_get "$HTTP_BODY" "data.token")

http_call POST "api/register" "" "{\"name\":\"Uji OSH Adm\",\"email\":\"$EMAIL_ADM\",\"password\":\"$TEST_PASS\",\"password_confirmation\":\"$TEST_PASS\"}"
php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $stmt = $conn->prepare("UPDATE users SET role = '\''admin'\'' WHERE email = ?");
    $stmt->bind_param("s", $argv[1]);
    $stmt->execute();
    $stmt->close();
' "$EMAIL_ADM"
http_call POST "api/login" "" "{\"email\":\"$EMAIL_ADM\",\"password\":\"$TEST_PASS\"}"
TOK_ADM=$(json_get "$HTTP_BODY" "data.token")

if [ -z "$TOK_U1" ] || [ -z "$TOK_U2" ] || [ -z "$TOK_ADM" ] || [ "$TEST_PRODUCT_ID" -le 0 ]; then
    fail_test "Setup akun & produk uji" "gagal inisialisasi"
    exit 1
fi

create_u1_order() {
    http_call POST "api/cart" "$TOK_U1" "{\"product_id\":$TEST_PRODUCT_ID,\"quantity\":1}"
    http_call POST "api/orders" "$TOK_U1" '{"recipient_name":"Budi Timeline","recipient_phone":"081234567890","shipping_address":"Jl. Timeline No. 9, Jakarta","payment_method":"transfer_bank","courier_code":"jne"}'
    json_get "$HTTP_BODY" "data.id"
}

# ------------------------------------------------------------------------------
# [1] Siklus Penuh & Guard Endpoint 30
# ------------------------------------------------------------------------------
echo ""
echo "--- [1] Siklus Penuh Timeline + Endpoint 30 (Pesanan Diterima) ---"
ORD_FULL=$(create_u1_order)

http_call POST "api/orders/$ORD_FULL/complete" ""
check_code "30 tanpa token -> 401" "401" "$HTTP_CODE"

http_call POST "api/orders/$ORD_FULL/complete" "$TOK_U2"
check_code "30 pesanan milik user lain -> 404" "404" "$HTTP_CODE"

http_call POST "api/orders/$ORD_FULL/complete" "$TOK_U1"
check_code "30 pada status menunggu_pembayaran -> 409" "409" "$HTTP_CODE"

http_call POST "api/orders/$ORD_FULL/pay" "$TOK_U1"
check_code "24 bayar simulasi -> 200" "200" "$HTTP_CODE"

http_call POST "api/orders/$ORD_FULL/complete" "$TOK_U1"
check_code "30 pada status dibayar (belum dikirim) -> 409" "409" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORD_FULL/status" "$TOK_ADM" '{"status":"dikirim","tracking_number":"JNE-TIMELINE-01"}'
check_code "29 admin tandai dikirim -> 200" "200" "$HTTP_CODE"

http_call POST "api/orders/$ORD_FULL/complete" "$TOK_U1"
check_code "30 pelanggan menekan Pesanan Diterima (dikirim -> selesai) -> 200" "200" "$HTTP_CODE"
COMP_STATUS=$(json_get "$HTTP_BODY" "data.status")
if [ "$COMP_STATUS" = "selesai" ]; then
    pass_test "30 respons mengembalikan status=selesai"
else
    fail_test "30 respons status=selesai" "diterima=$COMP_STATUS"
fi

http_call POST "api/orders/$ORD_FULL/complete" "$TOK_U1"
check_code "30 panggilan kedua setelah selesai -> 409" "409" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORD_FULL/status" "$TOK_ADM" '{"status":"selesai"}'
check_code "29 admin menandai selesai setelah pelanggan menyelesaikan -> 409" "409" "$HTTP_CODE"

http_call GET "api/orders/$ORD_FULL" "$TOK_U1"
FULL_HIST_CHECK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true);
    $h = $d["data"]["status_history"] ?? null;
    if (!is_array($h) || count($h) !== 4) { echo "count=" . (is_array($h) ? count($h) : "null"); exit; }
    $exp = [
        ["menunggu_pembayaran", "pelanggan", null],
        ["dibayar",             "pelanggan", "Simulasi"],
        ["dikirim",             "admin",     "Resi: JNE-TIMELINE-01"],
        ["selesai",             "pelanggan", null],
    ];
    foreach ($exp as $i => [$st, $actor, $note]) {
        if (($h[$i]["status"] ?? null) !== $st || ($h[$i]["actor_role"] ?? null) !== $actor || ($h[$i]["note"] ?? null) !== $note || empty($h[$i]["created_at"])) {
            echo "mismatch_idx_$i:" . json_encode($h[$i]);
            exit;
        }
    }
    echo "OK";
' "$HTTP_BODY")
if [ "$FULL_HIST_CHECK" = "OK" ]; then
    pass_test "23 status_history siklus penuh urut (4 baris: menunggu_pembayaran/pelanggan -> dibayar/pelanggan/Simulasi -> dikirim/admin -> selesai/pelanggan)"
else
    fail_test "23 status_history siklus penuh" "$FULL_HIST_CHECK"
fi

# ------------------------------------------------------------------------------
# [2] Pembatalan mencatat dibatalkan tepat 1 kali
# ------------------------------------------------------------------------------
echo ""
echo "--- [2] Timeline Pembatalan ---"
ORD_CANCEL=$(create_u1_order)
http_call POST "api/orders/$ORD_CANCEL/cancel" "$TOK_U1"
check_code "25 batal pesanan -> 200" "200" "$HTTP_CODE"

http_call GET "api/orders/$ORD_CANCEL" "$TOK_U1"
CANCEL_HIST_CHECK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true);
    $h = $d["data"]["status_history"] ?? null;
    if (!is_array($h) || count($h) !== 2) { echo "count=" . (is_array($h) ? count($h) : "null"); exit; }
    if ($h[0]["status"] === "menunggu_pembayaran" && $h[0]["actor_role"] === "pelanggan"
        && $h[1]["status"] === "dibatalkan" && $h[1]["actor_role"] === "pelanggan") {
        echo "OK";
    } else {
        echo json_encode($h);
    }
' "$HTTP_BODY")
if [ "$CANCEL_HIST_CHECK" = "OK" ]; then
    pass_test "Pembatalan mencatat status dibatalkan sekali dengan actor_role=pelanggan"
else
    fail_test "Timeline pembatalan" "$CANCEL_HIST_CHECK"
fi

# ------------------------------------------------------------------------------
# [3] Balapan Admin (29) vs Pelanggan (30) Bersamaan pada status dikirim
# ------------------------------------------------------------------------------
echo ""
echo "--- [3] Balapan Admin (29) vs Pelanggan (30) ---"
ORD_RACE=$(create_u1_order)
http_call POST "api/orders/$ORD_RACE/pay" "$TOK_U1"
http_call PUT "api/admin/orders/$ORD_RACE/status" "$TOK_ADM" '{"status":"dikirim","tracking_number":"JNE-TIMELINE-02"}'

TMP_A=$(mktemp)
TMP_U=$(mktemp)
curl -sS -o /dev/null -w '%{http_code}' -X PUT \
    -H "Content-Type: application/json" -H "Accept: application/json" \
    -K <(printf 'header = "Authorization: Bearer %s"\n' "$TOK_ADM") \
    --data-binary '{"status":"selesai"}' "${BASE_URL}/api/admin/orders/$ORD_RACE/status" > "$TMP_A" &
P1=$!

curl -sS -o /dev/null -w '%{http_code}' -X POST \
    -H "Accept: application/json" \
    -K <(printf 'header = "Authorization: Bearer %s"\n' "$TOK_U1") \
    "${BASE_URL}/api/orders/$ORD_RACE/complete" > "$TMP_U" &
P2=$!

wait "$P1" "$P2"
CODE_A=$(cat "$TMP_A")
CODE_U=$(cat "$TMP_U")
rm -f "$TMP_A" "$TMP_U"

if { [ "$CODE_A" = "200" ] && [ "$CODE_U" = "409" ]; } || { [ "$CODE_A" = "409" ] && [ "$CODE_U" = "200" ]; }; then
    pass_test "Balapan Admin(29) vs Pelanggan(30): tepat satu 200 dan satu 409 ($CODE_A vs $CODE_U)"
else
    fail_test "Balapan Admin vs Pelanggan" "diharapkan satu 200 & satu 409, diterima $CODE_A & $CODE_U"
fi

# ------------------------------------------------------------------------------
# [4] Simulasi Rollback Atomik saat order_log_status() Gagal
# ------------------------------------------------------------------------------
echo ""
echo "--- [4] Simulasi Rollback Atomik ---"
ORD_ATOM=$(create_u1_order)
http_call POST "api/orders/$ORD_ATOM/pay" "$TOK_U1"
http_call PUT "api/admin/orders/$ORD_ATOM/status" "$TOK_ADM" '{"status":"dikirim","tracking_number":"JNE-TIMELINE-03"}'

ATOM_CHECK=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    require "/var/www/html/mygadget-api/config/orders.php";
    $oid = (int)$argv[1];
    $conn->begin_transaction();
    try {
        $stmt = $conn->prepare("UPDATE orders SET status = '\''selesai'\'' WHERE id = ?");
        $stmt->bind_param("i", $oid);
        $stmt->execute();
        $stmt->close();
        // Paksa kegagalan pada order_log_status() dengan actor_role tidak valid
        order_log_status($conn, $oid, "selesai", "aktor_rusak");
        $conn->commit();
    } catch (Throwable $e) {
        $conn->rollback();
    }
    $st = $conn->query("SELECT status FROM orders WHERE id = $oid")->fetch_assoc()["status"];
    $hc = (int)$conn->query("SELECT COUNT(*) c FROM order_status_history WHERE order_id = $oid AND status = '\''selesai'\''")->fetch_assoc()["c"];
    echo ($st === "dikirim" && $hc === 0) ? "OK" : "status=$st selesai_hist=$hc";
' "$ORD_ATOM")
if [ "$ATOM_CHECK" = "OK" ]; then
    pass_test "Rollback atomik: kegagalan order_log_status() membatalkan perubahan orders.status (tetap dikirim, riwayat selesai=0)"
else
    fail_test "Rollback atomik" "$ATOM_CHECK"
fi

echo ""
echo "=============================================================================="
echo " Ringkasan Uji Timeline & Pesanan Diterima: LULUS=$PASS_COUNT | GAGAL=$FAIL_COUNT"
echo "=============================================================================="

if [ "$FAIL_COUNT" -gt 0 ]; then
    exit 1
fi
exit 0
