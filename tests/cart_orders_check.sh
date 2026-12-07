#!/usr/bin/env bash
# ==============================================================================
# MyGadget — Skrip Uji Fungsional Keranjang & Checkout/Pesanan (Endpoint 17-25)
#
# Cara pakai:
#   ./tests/cart_orders_check.sh [BASE_URL]
#   Default BASE_URL: http://127.0.0.1/mygadget-api
#
# Cakupan:
# - Endpoint 17-20: tambah, akumulasi, ubah, hapus item keranjang, summary total.
# - Endpoint 21-25: checkout (harga dihitung server, stok berkurang, keranjang kosong),
#   daftar & detail pesanan, batal (stok kembali), bayar simulasi, dan uji balapan
#   stok terakhir (2 checkout paralel untuk stok=1 -> tepat satu 201, satu 409, stok=0).
#
# Keamanan data: hanya memakai data uji sementara (uji-co-* & ZZ-UJI-ORDER) yang
# dibersihkan otomatis pada trap EXIT. Stok produk asli tidak disentuh.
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

EMAIL_1="uji-co-1@example.com"
EMAIL_2="uji-co-2@example.com"
TEST_PASS="UjiCo_$(head -c 10 /dev/urandom | od -An -tx1 | tr -d ' \n')"
TOKEN_1=""
TOKEN_2=""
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
        $stmt = $conn->prepare("DELETE FROM users WHERE email IN (?, ?)");
        $stmt->bind_param("ss", $argv[1], $argv[2]);
        $stmt->execute();
        $stmt->close();
        $pid = (int)$argv[3];
        if ($pid > 0) {
            $s2 = $conn->prepare("DELETE FROM products WHERE id = ? AND name = '\''ZZ-UJI-ORDER'\''");
            $s2->bind_param("i", $pid);
            $s2->execute();
            $s2->close();
        }
    ' "$EMAIL_1" "$EMAIL_2" "$TEST_PRODUCT_ID" >/dev/null 2>&1 || true
    unset TEST_PASS TOKEN_1 TOKEN_2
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

get_test_stock() {
    php -r '
        require "/var/www/html/mygadget-api/config/database.php";
        $pid = (int)$argv[1];
        $r = $conn->query("SELECT stock FROM products WHERE id = $pid")->fetch_assoc();
        echo $r ? (int)$r["stock"] : -999;
    ' "$TEST_PRODUCT_ID"
}

echo "=============================================================================="
echo " MyGadget — Uji Fungsional Keranjang & Checkout/Pesanan (Endpoint 17-25)"
echo " Target API: $BASE_URL"
echo "=============================================================================="

# Setup produk uji & 2 user uji
TEST_PRODUCT_ID=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $stmt = $conn->prepare("DELETE FROM users WHERE email IN (?, ?)");
    $stmt->bind_param("ss", $argv[1], $argv[2]);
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

http_call POST "api/register" "" "{\"name\":\"Uji CO Satu\",\"email\":\"$EMAIL_1\",\"password\":\"$TEST_PASS\",\"password_confirmation\":\"$TEST_PASS\"}"
http_call POST "api/login" "" "{\"email\":\"$EMAIL_1\",\"password\":\"$TEST_PASS\"}"
TOKEN_1=$(json_get "$HTTP_BODY" "data.token")

http_call POST "api/register" "" "{\"name\":\"Uji CO Dua\",\"email\":\"$EMAIL_2\",\"password\":\"$TEST_PASS\",\"password_confirmation\":\"$TEST_PASS\"}"
http_call POST "api/login" "" "{\"email\":\"$EMAIL_2\",\"password\":\"$TEST_PASS\"}"
TOKEN_2=$(json_get "$HTTP_BODY" "data.token")

if [ -z "$TOKEN_1" ] || [ -z "$TOKEN_2" ] || [ "$TEST_PRODUCT_ID" -le 0 ]; then
    fail_test "Setup produk dan 2 akun uji" "gagal inisialisasi data sementara"
    exit 1
fi

# ------------------------------------------------------------------------------
# [1] Keranjang (Endpoint 17-20): tambah, akumulasi, summary, ubah, hapus
# ------------------------------------------------------------------------------
echo ""
echo "--- [1] Keranjang Belanja (Endpoint 17-20) ---"
http_call POST "api/cart" "$TOKEN_1" "{\"product_id\":$TEST_PRODUCT_ID,\"quantity\":2}"
check_code "18 tambah produk ke keranjang (qty=2)" "201" "$HTTP_CODE"
CART_ID=$(json_get "$HTTP_BODY" "data.id")

http_call POST "api/cart" "$TOKEN_1" "{\"product_id\":$TEST_PRODUCT_ID,\"quantity\":1}"
check_code "18 tambah produk sama lagi mengakumulasi jumlah" "201" "$HTTP_CODE"
ACC_QTY=$(json_get "$HTTP_BODY" "data.quantity")
if [ "$ACC_QTY" = "3" ]; then
    pass_test "Akumulasi keranjang benar (2 + 1 = 3)"
else
    fail_test "Akumulasi keranjang" "diharapkan 3, diterima $ACC_QTY"
fi

http_call GET "api/cart" "$TOKEN_1"
check_code "17 ambil keranjang & summary" "200" "$HTTP_CODE"
SUM_ITEMS=$(json_get "$HTTP_BODY" "summary.total_items")
SUM_PRICE=$(json_get "$HTTP_BODY" "summary.total_price")
if [ "$SUM_ITEMS" = "3" ] && [ "$SUM_PRICE" = "300000" ]; then
    pass_test "Summary keranjang cocok (total_items=3, total_price=300000)"
else
    fail_test "Summary keranjang" "total_items=$SUM_ITEMS total_price=$SUM_PRICE"
fi

http_call PUT "api/cart/$CART_ID" "$TOKEN_1" '{"quantity":2}'
check_code "19 ubah jumlah item keranjang (3 -> 2)" "200" "$HTTP_CODE"

http_call DELETE "api/cart/$CART_ID" "$TOKEN_1"
check_code "20 hapus item dari keranjang" "200" "$HTTP_CODE"

http_call GET "api/cart" "$TOKEN_1"
EMPTY_ITEMS=$(json_get "$HTTP_BODY" "summary.total_items")
if [ "$EMPTY_ITEMS" = "0" ]; then
    pass_test "Keranjang kosong setelah penghapusan (total_items=0)"
else
    fail_test "Keranjang setelah hapus" "total_items=$EMPTY_ITEMS"
fi

# ------------------------------------------------------------------------------
# [2] Checkout, Batal + Restock, & Bayar Simulasi (Endpoint 21-25)
# ------------------------------------------------------------------------------
echo ""
echo "--- [2] Checkout, Batal + Restock, & Bayar Simulasi (Endpoint 21-25) ---"
http_call POST "api/cart" "$TOKEN_1" "{\"product_id\":$TEST_PRODUCT_ID,\"quantity\":2}"
http_call POST "api/orders" "$TOKEN_1" '{"recipient_name":"Budi Santoso","recipient_phone":"081234567890","shipping_address":"Jl. Merdeka No. 10, Jakarta","payment_method":"transfer_bank","courier_code":"jne","shipping_cost":0,"total_price":1,"price":1}'
check_code "21 checkout sukses" "201" "$HTTP_CODE"
ORD_1=$(json_get "$HTTP_BODY" "data.id")
ORD_1_TOTAL=$(json_get "$HTTP_BODY" "data.total_price")
ST_AFTER_CO=$(get_test_stock)

# Produk uji default 500g x 2 = 1000g = 1 kg -> ongkir JNE = 10000 -> total = 200000 + 10000 = 210000
if [ "$ORD_1_TOTAL" = "210000" ]; then
    pass_test "Total pesanan dihitung server (subtotal 200000 + ongkir 10000 = 210000), field palsu klien diabaikan"
else
    fail_test "Perhitungan harga server" "diharapkan 210000, diterima $ORD_1_TOTAL"
fi

if [ "$ST_AFTER_CO" = "3" ]; then
    pass_test "Stok berkurang saat checkout (5 -> 3)"
else
    fail_test "Pengurangan stok checkout" "diharapkan 3, diterima $ST_AFTER_CO"
fi

http_call GET "api/cart" "$TOKEN_1"
CO_CART=$(json_get "$HTTP_BODY" "summary.total_items")
if [ "$CO_CART" = "0" ]; then
    pass_test "Keranjang otomatis kosong setelah checkout"
else
    fail_test "Pengosongan keranjang" "total_items=$CO_CART"
fi

http_call POST "api/orders/$ORD_1/cancel" "$TOKEN_1"
check_code "25 batal pesanan berhasil" "200" "$HTTP_CODE"
ST_AFTER_CANCEL=$(get_test_stock)
if [ "$ST_AFTER_CANCEL" = "5" ]; then
    pass_test "Stok produk kembali setelah pembatalan (3 -> 5)"
else
    fail_test "Pengembalian stok batal" "diharapkan 5, diterima $ST_AFTER_CANCEL"
fi

# Checkout #2 + Bayar Simulasi
http_call POST "api/cart" "$TOKEN_1" "{\"product_id\":$TEST_PRODUCT_ID,\"quantity\":1}"
http_call POST "api/orders" "$TOKEN_1" '{"recipient_name":"Budi Santoso","recipient_phone":"081234567890","shipping_address":"Jl. Merdeka No. 11, Jakarta","payment_method":"cod","courier_code":"jne"}'
ORD_2=$(json_get "$HTTP_BODY" "data.id")

http_call POST "api/orders/$ORD_2/pay" "$TOKEN_1"
check_code "24 bayar simulasi sukses" "200" "$HTTP_CODE"
PAY_ST=$(json_get "$HTTP_BODY" "data.status")
PAY_VIA=$(json_get "$HTTP_BODY" "data.paid_via")
if [ "$PAY_ST" = "dibayar" ] && [ "$PAY_VIA" = "simulasi" ]; then
    pass_test "Bayar simulasi mengubah status=dibayar & paid_via=simulasi"
else
    fail_test "Status bayar simulasi" "status=$PAY_ST paid_via=$PAY_VIA"
fi

# ------------------------------------------------------------------------------
# [3] Uji Balapan Stok Terakhir (2 Checkout Paralel untuk Stok=1)
# ------------------------------------------------------------------------------
echo ""
echo "--- [3] Uji Balapan Stok Terakhir (2 Checkout Bersamaan, Stok=1) ---"
php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $pid = (int)$argv[1];
    $conn->query("UPDATE products SET stock = 1 WHERE id = $pid");
' "$TEST_PRODUCT_ID"

http_call POST "api/cart" "$TOKEN_1" "{\"product_id\":$TEST_PRODUCT_ID,\"quantity\":1}"
http_call POST "api/cart" "$TOKEN_2" "{\"product_id\":$TEST_PRODUCT_ID,\"quantity\":1}"

TMP_R1=$(mktemp)
TMP_R2=$(mktemp)
BODY_RACE='{"recipient_name":"Pembeli Balapan","recipient_phone":"081234567890","shipping_address":"Jl. Transaksi Paralel No. 1, Jakarta","payment_method":"transfer_bank","courier_code":"jne"}'

curl -sS -o /dev/null -w '%{http_code}' -X POST \
    -H "Content-Type: application/json" -H "Accept: application/json" \
    -K <(printf 'header = "Authorization: Bearer %s"\n' "$TOKEN_1") \
    --data-binary "$BODY_RACE" "${BASE_URL}/api/orders" > "$TMP_R1" &
PID1=$!

curl -sS -o /dev/null -w '%{http_code}' -X POST \
    -H "Content-Type: application/json" -H "Accept: application/json" \
    -K <(printf 'header = "Authorization: Bearer %s"\n' "$TOKEN_2") \
    --data-binary "$BODY_RACE" "${BASE_URL}/api/orders" > "$TMP_R2" &
PID2=$!

wait "$PID1" "$PID2"
CODE_R1=$(cat "$TMP_R1")
CODE_R2=$(cat "$TMP_R2")
rm -f "$TMP_R1" "$TMP_R2"

ST_RACE=$(get_test_stock)
if { [ "$CODE_R1" = "201" ] && [ "$CODE_R2" = "409" ]; } || { [ "$CODE_R1" = "409" ] && [ "$CODE_R2" = "201" ]; }; then
    pass_test "Balapan stok terakhir: tepat satu 201 dan satu 409 ($CODE_R1 vs $CODE_R2)"
else
    fail_test "Balapan stok terakhir" "diharapkan satu 201 & satu 409, diterima $CODE_R1 & $CODE_R2"
fi

if [ "$ST_RACE" = "0" ]; then
    pass_test "Stok akhir setelah balapan tepat 0 (tidak oversell/negatif)"
else
    fail_test "Stok akhir balapan" "diharapkan 0, diterima $ST_RACE"
fi

echo ""
echo "=============================================================================="
echo " Ringkasan Uji Keranjang & Pesanan: LULUS=$PASS_COUNT | GAGAL=$FAIL_COUNT"
echo "=============================================================================="

if [ "$FAIL_COUNT" -gt 0 ]; then
    exit 1
fi
exit 0
