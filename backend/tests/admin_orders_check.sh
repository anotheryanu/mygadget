#!/usr/bin/env bash
# ==============================================================================
# MyGadget — Skrip Uji Admin Kelola Pesanan (Endpoint 28 & 29, Tahap 7)
#
# Cara pakai:
#   ./tests/admin_orders_check.sh [BASE_URL]
#   Default BASE_URL: http://127.0.0.1/mygadget-api
#
# Catatan keamanan:
# - Tidak pernah mencetak password maupun token JWT.
# - Hanya memakai data uji sementara (uji-admin-ord-* & produk ZZ-UJI-ORDER)
#   dan membersihkannya kembali pada trap EXIT. Stok produk asli tidak disentuh.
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

EMAIL_USER="uji-admin-ord-user@example.com"
EMAIL_ADMIN="uji-admin-ord-admin@example.com"
TEST_PASS="UjiAdmOrd_$(head -c 10 /dev/urandom | od -An -tx1 | tr -d ' \n')"
USER_TOKEN=""
ADMIN_TOKEN=""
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
        $e1 = $argv[1];
        $e2 = $argv[2];
        $pid = (int)$argv[3];
        $stmt = $conn->prepare("DELETE FROM users WHERE email IN (?, ?)");
        $stmt->bind_param("ss", $e1, $e2);
        $stmt->execute();
        $stmt->close();
        if ($pid > 0) {
            $stmt2 = $conn->prepare("DELETE FROM products WHERE id = ? AND name = '\''ZZ-UJI-ORDER'\''");
            $stmt2->bind_param("i", $pid);
            $stmt2->execute();
            $stmt2->close();
        }
    ' "$EMAIL_USER" "$EMAIL_ADMIN" "$TEST_PRODUCT_ID" >/dev/null 2>&1 || true
    unset TEST_PASS USER_TOKEN ADMIN_TOKEN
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
echo " MyGadget — Uji Admin Kelola Pesanan (Endpoint 28 & 29)"
echo " Target API: $BASE_URL"
echo "=============================================================================="

# ------------------------------------------------------------------------------
# Setup data uji sementara: 1 produk + 1 user biasa + 1 admin + 4 pesanan uji
# ------------------------------------------------------------------------------
TEST_PRODUCT_ID=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $stmt = $conn->prepare("DELETE FROM users WHERE email IN (?, ?)");
    $e1 = $argv[1]; $e2 = $argv[2];
    $stmt->bind_param("ss", $e1, $e2);
    $stmt->execute();
    $stmt->close();
    $conn->query("DELETE FROM products WHERE name = '\''ZZ-UJI-ORDER'\''");

    $stmt = $conn->prepare(
        "INSERT INTO products (name, brand, category, price, stock, description, image_url, specifications)
         VALUES ('\''ZZ-UJI-ORDER'\'', '\''UjiBrand'\'', '\''Smartphone'\'', 150000, 10, '\''Produk uji sementara'\'', '\'''\'', '\''{}'\'')"
    );
    $stmt->execute();
    $id = $conn->insert_id;
    $stmt->close();
    echo $id;
' "$EMAIL_USER" "$EMAIL_ADMIN")

http_call POST "api/register" "" "{\"name\":\"Pelanggan Uji\",\"email\":\"$EMAIL_USER\",\"password\":\"$TEST_PASS\",\"password_confirmation\":\"$TEST_PASS\"}"
http_call POST "api/login" "" "{\"email\":\"$EMAIL_USER\",\"password\":\"$TEST_PASS\"}"
USER_TOKEN=$(json_get "$HTTP_BODY" "data.token")

http_call POST "api/register" "" "{\"name\":\"Admin Uji\",\"email\":\"$EMAIL_ADMIN\",\"password\":\"$TEST_PASS\",\"password_confirmation\":\"$TEST_PASS\"}"
php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $stmt = $conn->prepare("UPDATE users SET role = '\''admin'\'' WHERE email = ?");
    $stmt->bind_param("s", $argv[1]);
    $stmt->execute();
    $stmt->close();
' "$EMAIL_ADMIN"
http_call POST "api/login" "" "{\"email\":\"$EMAIL_ADMIN\",\"password\":\"$TEST_PASS\"}"
ADMIN_TOKEN=$(json_get "$HTTP_BODY" "data.token")

if [ -z "$USER_TOKEN" ] || [ -z "$ADMIN_TOKEN" ] || [ "$TEST_PRODUCT_ID" -le 0 ]; then
    fail_test "Setup akun dan produk uji" "gagal inisialisasi data sementara"
    exit 1
fi

create_user_order() {
    http_call POST "api/cart" "$USER_TOKEN" "{\"product_id\":$TEST_PRODUCT_ID,\"quantity\":1}"
    http_call POST "api/orders" "$USER_TOKEN" '{"recipient_name":"Budi Uji","recipient_phone":"081234567890","shipping_address":"Jl. Admin Uji No. 10, Bandung","payment_method":"transfer_bank","courier_code":"jne"}'
    json_get "$HTTP_BODY" "data.id"
}

ORDER_WAIT_ID=$(create_user_order)
ORDER_PAID_1_ID=$(create_user_order)
ORDER_PAID_2_ID=$(create_user_order)
ORDER_CANCEL_ID=$(create_user_order)

http_call POST "api/orders/$ORDER_PAID_1_ID/pay" "$USER_TOKEN"
http_call POST "api/orders/$ORDER_PAID_2_ID/pay" "$USER_TOKEN"
http_call POST "api/orders/$ORDER_CANCEL_ID/cancel" "$USER_TOKEN"

# ------------------------------------------------------------------------------
# [1] Autentikasi & Otorisasi Endpoint 28 & 29
# ------------------------------------------------------------------------------
echo ""
echo "--- [1] Auth & Role Guard (Endpoint 28 & 29) ---"
http_call GET "api/admin/orders" ""
check_code "28 tanpa token -> 401" "401" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORDER_PAID_1_ID/status" "" '{"status":"dikirim"}'
check_code "29 tanpa token -> 401" "401" "$HTTP_CODE"

http_call GET "api/admin/orders" "$USER_TOKEN"
check_code "28 dengan user biasa -> 403" "403" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORDER_PAID_1_ID/status" "$USER_TOKEN" '{"status":"dikirim"}'
check_code "29 dengan user biasa -> 403" "403" "$HTTP_CODE"

# ------------------------------------------------------------------------------
# [2] Endpoint 28: Daftar, Filter Status, Struktur Data, & Paginasi
# ------------------------------------------------------------------------------
echo ""
echo "--- [2] Endpoint 28 (GET /api/admin/orders) ---"
http_call GET "api/admin/orders?page=1&limit=2" "$ADMIN_TOKEN"
check_code "28 admin ambil daftar berhalaman -> 200" "200" "$HTTP_CODE"

STRUCT_CHECK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true);
    if (!is_array($d)) { echo "bad_json"; exit; }
    $meta = $d["meta"] ?? null;
    $list = $d["data"] ?? null;
    if (!is_array($meta) || !isset($meta["page"], $meta["limit"], $meta["total"], $meta["total_pages"])) {
        echo "bad_meta"; exit;
    }
    if ((int)$meta["page"] !== 1 || (int)$meta["limit"] !== 2 || (int)$meta["total"] < 4 || (int)$meta["total_pages"] < 2) {
        echo "wrong_meta_values"; exit;
    }
    if (!is_array($list) || count($list) !== 2) {
        echo "wrong_list_count"; exit;
    }
    $first = $list[0];
    $reqKeys = ["id","order_code","status","total_price","created_at","paid_at","paid_via","user_id","customer_name","customer_email","recipient_name","recipient_phone","shipping_address","payment_method","items"];
    foreach ($reqKeys as $k) {
        if (!array_key_exists($k, $first)) { echo "missing_$k"; exit; }
    }
    if (!is_array($first["items"]) || count($first["items"]) < 1) { echo "empty_items"; exit; }
    $it = $first["items"][0];
    foreach (["product_name","unit_price","quantity","subtotal"] as $ik) {
        if (!array_key_exists($ik, $it)) { echo "missing_item_$ik"; exit; }
    }
    echo "OK";
' "$HTTP_BODY")
if [ "$STRUCT_CHECK" = "OK" ]; then
    pass_test "28 memuat meta paginasi, info pelanggan/penerima, paid_via, dan items[]"
else
    fail_test "28 struktur respons & meta" "detail=$STRUCT_CHECK"
fi

http_call GET "api/admin/orders?status=dibayar&limit=50" "$ADMIN_TOKEN"
check_code "28 filter status valid (dibayar) -> 200" "200" "$HTTP_CODE"
FILTER_OK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true);
    $found = false;
    foreach (($d["data"] ?? []) as $row) {
        if (($row["status"] ?? "") !== "dibayar") { echo "wrong_status"; exit; }
        if ((int)$row["id"] === (int)$argv[2]) $found = true;
    }
    echo $found ? "OK" : "not_found";
' "$HTTP_BODY" "$ORDER_PAID_1_ID")
if [ "$FILTER_OK" = "OK" ]; then
    pass_test "28 filter status=dibayar hanya mengembalikan pesanan dibayar (termasuk milik user lain)"
else
    fail_test "28 isi filter status=dibayar" "hasil=$FILTER_OK"
fi

http_call GET "api/admin/orders?status=status_ngawur" "$ADMIN_TOKEN"
check_code "28 filter status tidak valid -> 400" "400" "$HTTP_CODE"

# ------------------------------------------------------------------------------
# [3] Endpoint 29: Transisi Status Satu Langkah & Penolakan Tidak Valid
# ------------------------------------------------------------------------------
echo ""
echo "--- [3] Endpoint 29 (PUT /api/admin/orders/{id}/status) ---"
http_call PUT "api/admin/orders/99999999/status" "$ADMIN_TOKEN" '{"status":"dikirim"}'
check_code "29 ID pesanan tidak ada -> 404" "404" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORDER_PAID_1_ID/status" "$ADMIN_TOKEN" '{"status":"entah"}'
check_code "29 status tidak valid -> 400" "400" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORDER_WAIT_ID/status" "$ADMIN_TOKEN" '{"status":"dibayar"}'
check_code "29 dari menunggu_pembayaran ke dibayar ditolak -> 409" "409" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORDER_WAIT_ID/status" "$ADMIN_TOKEN" '{"status":"dikirim"}'
check_code "29 dari menunggu_pembayaran ke dikirim ditolak -> 409" "409" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORDER_CANCEL_ID/status" "$ADMIN_TOKEN" '{"status":"dikirim"}'
check_code "29 dari dibatalkan ditolak -> 409" "409" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORDER_PAID_2_ID/status" "$ADMIN_TOKEN" '{"status":"selesai"}'
check_code "29 loncat langkah (dibayar -> selesai) ditolak -> 409" "409" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORDER_PAID_1_ID/status" "$ADMIN_TOKEN" '{"status":"dibatalkan"}'
check_code "29 admin membatalkan lewat endpoint status ditolak -> 409" "409" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORDER_PAID_1_ID/status" "$ADMIN_TOKEN" '{"status":"dikirim","tracking_number":"JNE123456789"}'
check_code "29 admin memajukan pesanan user lain (dibayar -> dikirim) -> 200" "200" "$HTTP_CODE"
NEW_ST1=$(json_get "$HTTP_BODY" "data.status")
if [ "$NEW_ST1" = "dikirim" ]; then
    pass_test "29 respons dibayar -> dikirim mengembalikan status=dikirim"
else
    fail_test "29 respons status=dikirim" "diterima=$NEW_ST1"
fi

http_call PUT "api/admin/orders/$ORDER_PAID_1_ID/status" "$ADMIN_TOKEN" '{"status":"dikirim"}'
check_code "29 status sama (dikirim -> dikirim) ditolak -> 409" "409" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORDER_PAID_1_ID/status" "$ADMIN_TOKEN" '{"status":"dibayar"}'
check_code "29 mundur langkah (dikirim -> dibayar) ditolak -> 409" "409" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORDER_PAID_1_ID/status" "$ADMIN_TOKEN" '{"status":"selesai"}'
check_code "29 admin memajukan (dikirim -> selesai) -> 200" "200" "$HTTP_CODE"
NEW_ST2=$(json_get "$HTTP_BODY" "data.status")
if [ "$NEW_ST2" = "selesai" ]; then
    pass_test "29 respons dikirim -> selesai mengembalikan status=selesai"
else
    fail_test "29 respons status=selesai" "diterima=$NEW_ST2"
fi

http_call PUT "api/admin/orders/$ORDER_PAID_1_ID/status" "$ADMIN_TOKEN" '{"status":"dikirim"}'
check_code "29 pesanan sudah selesai tidak bisa diubah lagi -> 409" "409" "$HTTP_CODE"

echo ""
echo "=============================================================================="
echo " Ringkasan Uji Admin Pesanan: LULUS=$PASS_COUNT | GAGAL=$FAIL_COUNT"
echo "=============================================================================="

if [ "$FAIL_COUNT" -gt 0 ]; then
    exit 1
fi
exit 0
