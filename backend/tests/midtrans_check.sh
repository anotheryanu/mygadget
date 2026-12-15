#!/usr/bin/env bash
# ==============================================================================
# MyGadget — Skrip Uji Integrasi Midtrans Snap Sandbox (Tahap 6B)
#
# Cara pakai:
#   ./tests/midtrans_check.sh [BASE_URL]
#   Default BASE_URL: http://127.0.0.1/mygadget-api
#
# Catatan keamanan:
# - Tidak pernah mencetak Server Key, password, maupun token JWT.
# - Hanya memakai data uji sementara (2 akun uji-midtrans-* & produk ZZ-UJI-ORDER)
#   dan membersihkannya kembali pada blok trap EXIT. Stok produk asli tidak disentuh.
# ==============================================================================

set -u

BASE_URL="${1:-http://127.0.0.1/mygadget-api}"
BASE_URL="${BASE_URL%/}"
LIVE_DIR="/var/www/html/mygadget-api"

if ! command -v curl >/dev/null 2>&1 || ! command -v php >/dev/null 2>&1; then
    echo "Error: skrip ini memerlukan 'curl' dan 'php'."
    exit 1
fi

PASS_COUNT=0
FAIL_COUNT=0
SKIP_COUNT=0

EMAIL_1="uji-midtrans-1@example.com"
EMAIL_2="uji-midtrans-2@example.com"
TEST_PASS="UjiMt_$(head -c 12 /dev/urandom | od -An -tx1 | tr -d ' \n')"
TOKEN_1=""
TOKEN_2=""
TEST_PRODUCT_ID=0

pass_test() {
    printf "[LULUS]  %s\n" "$1"
    PASS_COUNT=$((PASS_COUNT + 1))
}

fail_test() {
    printf "[GAGAL]  %s (%s)\n" "$1" "$2"
    FAIL_COUNT=$((FAIL_COUNT + 1))
}

skip_test() {
    printf "[LEWATI] %s (%s)\n" "$1" "$2"
    SKIP_COUNT=$((SKIP_COUNT + 1))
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
    ' "$EMAIL_1" "$EMAIL_2" "$TEST_PRODUCT_ID" >/dev/null 2>&1 || true
    unset TEST_PASS TOKEN_1 TOKEN_2
}
trap cleanup EXIT INT TERM

# Helper HTTP: mengembalikan "HTTP_CODE<newline>BODY" (token lewat -K stdin)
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
        $raw = $argv[1];
        $raw = ltrim($raw, "\xEF\xBB\xBF\\");
        $data = json_decode($raw, true);
        if (!is_array($data)) { echo ""; exit; }
        $keys = explode(".", $argv[2]);
        $cur = $data;
        foreach ($keys as $k) {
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
echo " MyGadget — Uji Integrasi Midtrans Snap (Sandbox)"
echo " Target API: $BASE_URL"
echo "=============================================================================="

# ------------------------------------------------------------------------------
# 1. Unit test midtrans_map_status() (semua kombinasi status)
# ------------------------------------------------------------------------------
echo ""
echo "--- [1] Unit Test midtrans_map_status() ---"
MAP_OUT=$(php -r '
    require "/var/www/html/mygadget-api/config/midtrans_helper.php";
    $cases = [
        ["settlement", null,        "paid"],
        ["settlement", "accept",    "paid"],
        ["capture",    "accept",    "paid"],
        ["capture",    "challenge", "pending"],
        ["capture",    "deny",      "pending"],
        ["capture",    null,        "pending"],
        ["pending",    null,        "pending"],
        ["deny",       null,        "failed"],
        ["cancel",     null,        "failed"],
        ["expire",     null,        "failed"],
        ["failure",    null,        "failed"],
        ["authorize",  null,        "unknown"],
        ["",           null,        "unknown"],
        [null,         null,        "unknown"],
    ];
    $ok = 0;
    foreach ($cases as [$tx, $fraud, $expected]) {
        $got = midtrans_map_status($tx, $fraud);
        if ($got !== $expected) {
            echo "FAIL:" . var_export($tx, true) . "/" . var_export($fraud, true) . " expected=$expected got=$got\n";
            exit(1);
        }
        $ok++;
    }
    echo "OK:$ok";
')
if [[ "$MAP_OUT" == OK:* ]]; then
    pass_test "midtrans_map_status() lulus semua ${MAP_OUT#OK:} kombinasi status"
else
    fail_test "midtrans_map_status()" "$MAP_OUT"
fi

# ------------------------------------------------------------------------------
# 2. Setup data uji sementara (produk ZZ-UJI-ORDER + 2 user uji)
# ------------------------------------------------------------------------------
echo ""
echo "--- [2] Setup Data Uji Sementara ---"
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
         VALUES ('\''ZZ-UJI-ORDER'\'', '\''UjiBrand'\'', '\''Smartphone'\'', 100000, 5, '\''Produk uji sementara'\'', '\'''\'', '\''{}'\'')"
    );
    $stmt->execute();
    $id = $conn->insert_id;
    $stmt->close();
    echo $id;
' "$EMAIL_1" "$EMAIL_2")

if [ -z "$TEST_PRODUCT_ID" ] || [ "$TEST_PRODUCT_ID" -le 0 ] 2>/dev/null; then
    fail_test "Setup produk uji ZZ-UJI-ORDER" "gagal insert ke database"
    exit 1
fi

http_call POST "api/register" "" "{\"name\":\"Uji Midtrans Satu\",\"email\":\"$EMAIL_1\",\"password\":\"$TEST_PASS\",\"password_confirmation\":\"$TEST_PASS\"}"
http_call POST "api/login" "" "{\"email\":\"$EMAIL_1\",\"password\":\"$TEST_PASS\"}"
TOKEN_1=$(json_get "$HTTP_BODY" "data.token")

http_call POST "api/register" "" "{\"name\":\"Uji Midtrans Dua\",\"email\":\"$EMAIL_2\",\"password\":\"$TEST_PASS\",\"password_confirmation\":\"$TEST_PASS\"}"
http_call POST "api/login" "" "{\"email\":\"$EMAIL_2\",\"password\":\"$TEST_PASS\"}"
TOKEN_2=$(json_get "$HTTP_BODY" "data.token")

if [ -z "$TOKEN_1" ] || [ -z "$TOKEN_2" ]; then
    fail_test "Setup 2 akun uji sementara" "gagal mendapatkan token JWT"
    exit 1
fi

# Buat Pesanan #1 (tetap menunggu_pembayaran, belum ada midtrans_order_id)
http_call POST "api/cart" "$TOKEN_1" "{\"product_id\":$TEST_PRODUCT_ID,\"quantity\":1}"
http_call POST "api/orders" "$TOKEN_1" '{"recipient_name":"Budi Uji","recipient_phone":"081234567890","shipping_address":"Jl. Uji Midtrans No. 1, Jakarta","payment_method":"transfer_bank","courier_code":"jne"}'
ORDER_OPEN_ID=$(json_get "$HTTP_BODY" "data.id")
ORDER_OPEN_TOTAL=$(json_get "$HTTP_BODY" "data.total_price")

# Buat Pesanan #2 lalu bayar via simulasi (Endpoint 24) -> status dibayar, paid_via=simulasi
http_call POST "api/cart" "$TOKEN_1" "{\"product_id\":$TEST_PRODUCT_ID,\"quantity\":1}"
http_call POST "api/orders" "$TOKEN_1" '{"recipient_name":"Budi Uji","recipient_phone":"081234567890","shipping_address":"Jl. Uji Midtrans No. 2, Jakarta","payment_method":"e_wallet","courier_code":"jne"}'
ORDER_PAID_SIM_ID=$(json_get "$HTTP_BODY" "data.id")

if [ -z "$ORDER_OPEN_ID" ] || [ -z "$ORDER_PAID_SIM_ID" ]; then
    fail_test "Setup pesanan uji" "gagal membuat pesanan lewat checkout"
    exit 1
fi

# Produk 100000 + ongkir JNE 500g (1 kg) = 10000 -> total_price = 110000
if [ "$ORDER_OPEN_TOTAL" = "110000" ]; then
    pass_test "Total pesanan uji Midtrans mencakup ongkir (100000 + 10000 = 110000)"
else
    fail_test "Total pesanan uji Midtrans" "diharapkan 110000, diterima $ORDER_OPEN_TOTAL"
fi

http_call POST "api/orders/$ORDER_PAID_SIM_ID/pay" "$TOKEN_1"
check_code "Endpoint 24 bayar simulasi sukses" "200" "$HTTP_CODE"
SIM_PAID_VIA=$(json_get "$HTTP_BODY" "data.paid_via")
if [ "$SIM_PAID_VIA" = "simulasi" ]; then
    pass_test "Endpoint 24 mengisi paid_via=simulasi"
else
    fail_test "Endpoint 24 mengisi paid_via=simulasi" "diterima paid_via=$SIM_PAID_VIA"
fi

# Cek field tambahan di Endpoint 23 (show) & Endpoint 22 (index)
http_call GET "api/orders/$ORDER_OPEN_ID" "$TOKEN_1"
OPEN_PAID_VIA=$(json_get "$HTTP_BODY" "data.paid_via")
OPEN_MT_PENDING=$(json_get "$HTTP_BODY" "data.midtrans_pending")
if [ "$HTTP_CODE" = "200" ] && [ "$OPEN_PAID_VIA" = "null" ] && [ "$OPEN_MT_PENDING" = "false" ]; then
    pass_test "Endpoint 23 menyertakan paid_via=null & midtrans_pending=false sebelum Midtrans"
else
    fail_test "Endpoint 23 field tambahan" "HTTP=$HTTP_CODE paid_via=$OPEN_PAID_VIA midtrans_pending=$OPEN_MT_PENDING"
fi

http_call GET "api/orders" "$TOKEN_1"
LIST_HAS_PAID_VIA=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true);
    $ok = is_array($d["data"] ?? null) && count($d["data"]) >= 2 && array_key_exists("paid_via", $d["data"][0]);
    echo $ok ? "yes" : "no";
' "$HTTP_BODY")
if [ "$HTTP_CODE" = "200" ] && [ "$LIST_HAS_PAID_VIA" = "yes" ]; then
    pass_test "Endpoint 22 menyertakan field paid_via pada daftar pesanan"
else
    fail_test "Endpoint 22 field paid_via" "HTTP=$HTTP_CODE has_paid_via=$LIST_HAS_PAID_VIA"
fi

# ------------------------------------------------------------------------------
# 3. Uji autentikasi, kepemilikan, dan guard status (tanpa perlu kunci Midtrans)
# ------------------------------------------------------------------------------
echo ""
echo "--- [3] Uji Guard Auth, Kepemilikan, & Status (Endpoint 26 & 27) ---"
http_call POST "api/orders/$ORDER_OPEN_ID/midtrans" ""
check_code "Endpoint 26 tanpa token JWT -> 401" "401" "$HTTP_CODE"

http_call POST "api/orders/$ORDER_OPEN_ID/payment-sync" ""
check_code "Endpoint 27 tanpa token JWT -> 401" "401" "$HTTP_CODE"

http_call POST "api/orders/$ORDER_OPEN_ID/midtrans" "$TOKEN_2"
check_code "Endpoint 26 pesanan milik user lain -> 404" "404" "$HTTP_CODE"

http_call POST "api/orders/$ORDER_OPEN_ID/payment-sync" "$TOKEN_2"
check_code "Endpoint 27 pesanan milik user lain -> 404" "404" "$HTTP_CODE"

http_call POST "api/orders/$ORDER_PAID_SIM_ID/midtrans" "$TOKEN_1"
check_code "Endpoint 26 pesanan status dibayar (bukan menunggu_pembayaran) -> 409" "409" "$HTTP_CODE"

http_call POST "api/orders/$ORDER_PAID_SIM_ID/payment-sync" "$TOKEN_1"
check_code "Endpoint 27 pesanan status dibayar (bukan menunggu_pembayaran) -> 409" "409" "$HTTP_CODE"

http_call POST "api/orders/$ORDER_OPEN_ID/payment-sync" "$TOKEN_1"
check_code "Endpoint 27 tanpa transaksi Midtrans -> 409" "409" "$HTTP_CODE"

# ------------------------------------------------------------------------------
# 4. Uji status konfigurasi Server Key (tanpa pernah mencetak nilai kunci)
# ------------------------------------------------------------------------------
echo ""
echo "--- [4] Uji Konfigurasi & Integrasi Live Midtrans Sandbox ---"
KEY_STATE=$(php -r '
    require "/var/www/html/mygadget-api/config/midtrans_helper.php";
    echo (midtrans_load_config() !== null) ? "CONFIGURED" : "PLACEHOLDER";
')
echo "Status Server Key di $LIVE_DIR/config/midtrans.php: $KEY_STATE"

if [ "$KEY_STATE" = "PLACEHOLDER" ]; then
    http_call POST "api/orders/$ORDER_OPEN_ID/midtrans" "$TOKEN_1"
    check_code "Endpoint 26 saat Server Key masih placeholder -> 503" "503" "$HTTP_CODE"

    skip_test "Endpoint 26 membuat redirect_url Sandbox (https://app.sandbox.midtrans.com/...)" "belum dijalankan, menunggu pengguna mengisi kunci"
    skip_test "Endpoint 26 dipanggil 2x berturut-turut mengembalikan redirect_url yang SAMA" "belum dijalankan, menunggu pengguna mengisi kunci"
    skip_test "Endpoint 27 langsung sesudahnya mengembalikan payment_state=pending & status tetap menunggu_pembayaran" "belum dijalankan, menunggu pengguna mengisi kunci"
    skip_test "Endpoint 25 batal pesanan ber-Midtrans -> status dibatalkan & stok kembali" "belum dijalankan, menunggu pengguna mengisi kunci"
else
    # Kunci terisi -> jalankan seluruh uji integrasi live ke Midtrans Sandbox
    STOCK_BEFORE=$(php -r '
        require "/var/www/html/mygadget-api/config/database.php";
        $pid = (int)$argv[1];
        $res = $conn->query("SELECT stock FROM products WHERE id = $pid");
        echo (int)$res->fetch_assoc()["stock"];
    ' "$TEST_PRODUCT_ID")

    http_call POST "api/orders/$ORDER_OPEN_ID/midtrans" "$TOKEN_1"
    check_code "Endpoint 26 panggilan ke-1 (buat transaksi Snap Sandbox) -> 200" "200" "$HTTP_CODE"
    URL_1=$(json_get "$HTTP_BODY" "data.redirect_url")
    if [[ "$URL_1" == https://app.sandbox.midtrans.com/* ]]; then
        pass_test "redirect_url berawalan https://app.sandbox.midtrans.com/"
    else
        fail_test "redirect_url Sandbox" "nilai tidak sesuai pola sandbox"
    fi

    http_call GET "api/orders/$ORDER_OPEN_ID" "$TOKEN_1"
    MT_PENDING_AFTER=$(json_get "$HTTP_BODY" "data.midtrans_pending")
    if [ "$MT_PENDING_AFTER" = "true" ]; then
        pass_test "Endpoint 23 midtrans_pending=true setelah transaksi Midtrans dibuat"
    else
        fail_test "Endpoint 23 midtrans_pending=true" "diterima $MT_PENDING_AFTER"
    fi

    http_call POST "api/orders/$ORDER_OPEN_ID/midtrans" "$TOKEN_1"
    check_code "Endpoint 26 panggilan ke-2 (reuse token) -> 200" "200" "$HTTP_CODE"
    URL_2=$(json_get "$HTTP_BODY" "data.redirect_url")
    if [ -n "$URL_1" ] && [ "$URL_1" = "$URL_2" ]; then
        pass_test "Endpoint 26 dipanggil 2x berturut-turut mengembalikan redirect_url yang SAMA"
    else
        fail_test "Reuse redirect_url" "URL panggilan ke-1 dan ke-2 berbeda"
    fi

    http_call POST "api/orders/$ORDER_OPEN_ID/payment-sync" "$TOKEN_1"
    check_code "Endpoint 27 sinkronisasi langsung sesudahnya -> 200" "200" "$HTTP_CODE"
    SYNC_STATE=$(json_get "$HTTP_BODY" "data.payment_state")
    SYNC_STATUS=$(json_get "$HTTP_BODY" "data.order_status")
    if [ "$SYNC_STATE" = "pending" ] && [ "$SYNC_STATUS" = "menunggu_pembayaran" ]; then
        pass_test "Endpoint 27 mengembalikan payment_state=pending & order_status=menunggu_pembayaran"
    else
        fail_test "Endpoint 27 status pending" "payment_state=$SYNC_STATE order_status=$SYNC_STATUS"
    fi

    http_call POST "api/orders/$ORDER_OPEN_ID/cancel" "$TOKEN_1"
    check_code "Endpoint 25 batalkan pesanan ber-Midtrans -> 200" "200" "$HTTP_CODE"
    CANCEL_STATUS=$(json_get "$HTTP_BODY" "data.status")
    STOCK_AFTER=$(php -r '
        require "/var/www/html/mygadget-api/config/database.php";
        $pid = (int)$argv[1];
        $res = $conn->query("SELECT stock FROM products WHERE id = $pid");
        echo (int)$res->fetch_assoc()["stock"];
    ' "$TEST_PRODUCT_ID")
    EXPECTED_STOCK=$((STOCK_BEFORE + 1))
    if [ "$CANCEL_STATUS" = "dibatalkan" ] && [ "$STOCK_AFTER" = "$EXPECTED_STOCK" ]; then
        pass_test "Pesanan menjadi dibatalkan dan stok produk uji kembali ($STOCK_BEFORE -> $STOCK_AFTER)"
    else
        fail_test "Batal + restock" "status=$CANCEL_STATUS stok=$STOCK_AFTER (diharapkan $EXPECTED_STOCK)"
    fi
fi

echo ""
echo "=============================================================================="
echo " Ringkasan Uji Midtrans: LULUS=$PASS_COUNT | GAGAL=$FAIL_COUNT | LEWATI=$SKIP_COUNT"
echo "=============================================================================="

if [ "$FAIL_COUNT" -gt 0 ]; then
    exit 1
fi
exit 0
