#!/usr/bin/env bash
# ==============================================================================
# MyGadget — Skrip Uji Statistik Penjualan Admin (Endpoint 35, Tahap 11)
#
# Cara pakai:
#   ./tests/admin_stats_check.sh [BASE_URL]
#   Default BASE_URL: http://127.0.0.1/mygadget-api
#
# Menggunakan pendekatan SELISIH (sebelum vs sesudah data uji sementara)
# sehingga aman dijalankan bersama data nyata dan membersihkan seluruh data uji.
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

EMAIL_U1="uji-stats-u1@example.com"
EMAIL_ADM="uji-stats-adm@example.com"
TEST_PASS="UjiStats_$(head -c 10 /dev/urandom | od -An -tx1 | tr -d ' \n')"
TOK_U1=""
TOK_ADM=""
PROD_TOP_ID=0
PROD_CANCEL_ID=0
PROD_LOW_ID=0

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

cleanup_db() {
    php -r '
        require "/var/www/html/mygadget-api/config/database.php";
        $stmt = $conn->prepare("DELETE FROM users WHERE email IN (?, ?)");
        $stmt->bind_param("ss", $argv[1], $argv[2]);
        $stmt->execute();
        $stmt->close();

        $ids = array_filter([(int)$argv[3], (int)$argv[4], (int)$argv[5]], fn($v) => $v > 0);
        foreach ($ids as $pid) {
            $s2 = $conn->prepare("DELETE FROM products WHERE id = ? AND name LIKE '\''ZZ-UJI-ORDER%'\''");
            $s2->bind_param("i", $pid);
            $s2->execute();
            $s2->close();
        }
        $conn->query("DELETE FROM products WHERE name IN ('\''ZZ-UJI-ORDER-TOP'\'', '\''ZZ-UJI-ORDER-CANCEL'\'', '\''ZZ-UJI-ORDER-LOW'\'')");
    ' "$EMAIL_U1" "$EMAIL_ADM" "$PROD_TOP_ID" "$PROD_CANCEL_ID" "$PROD_LOW_ID" >/dev/null 2>&1 || true
}

cleanup() {
    cleanup_db
    unset TEST_PASS TOK_U1 TOK_ADM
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
            --data-binary "$json_body" "$url")
    elif [ -n "$token" ]; then
        code=$(curl -sS -o "$tmp" -w '%{http_code}' -X "$method" \
            -H "Accept: application/json" \
            -K <(printf 'header = "Authorization: Bearer %s"\n' "$token") \
            "$url")
    elif [ -n "$json_body" ]; then
        code=$(curl -sS -o "$tmp" -w '%{http_code}' -X "$method" \
            -H "Content-Type: application/json" \
            -H "Accept: application/json" \
            --data-binary "$json_body" "$url")
    else
        code=$(curl -sS -o "$tmp" -w '%{http_code}' -X "$method" \
            -H "Accept: application/json" "$url")
    fi

    HTTP_CODE="$code"
    HTTP_BODY=$(cat "$tmp")
    rm -f "$tmp"
}

register_and_login() {
    local name="$1"
    local email="$2"
    local make_admin="${3:-0}"

    http_call POST api/register "" "{\"name\":\"$name\",\"email\":\"$email\",\"password\":\"$TEST_PASS\",\"password_confirmation\":\"$TEST_PASS\"}"
    if [ "$make_admin" = "1" ]; then
        php -r '
            require "/var/www/html/mygadget-api/config/database.php";
            $stmt = $conn->prepare("UPDATE users SET role = '\''admin'\'' WHERE email = ?");
            $stmt->bind_param("s", $argv[1]);
            $stmt->execute();
            $stmt->close();
        ' "$email"
    fi
    http_call POST api/login "" "{\"email\":\"$email\",\"password\":\"$TEST_PASS\"}"
    php -r '
        $d = json_decode(ltrim($argv[1], "\\\xEF\xBB\xBF"), true);
        echo $d["data"]["token"] ?? "";
    ' "$HTTP_BODY"
}

echo "=============================================================================="
echo " MyGadget — Uji Statistik Penjualan Admin (Endpoint 35)"
echo " Target API: $BASE_URL"
echo "=============================================================================="

# Bersihkan sisa uji sebelumnya bila ada
cleanup_db

TOK_U1=$(register_and_login "Uji Stats User" "$EMAIL_U1" 0)
TOK_ADM=$(register_and_login "Uji Stats Admin" "$EMAIL_ADM" 1)

if [ -z "$TOK_U1" ] || [ -z "$TOK_ADM" ]; then
    echo "Error: gagal membuat akun uji sementara."
    exit 1
fi

# Buat 3 produk uji sementara
PROD_IDS=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $s1 = $conn->prepare("INSERT INTO products (name, category, brand, price, stock, description, image_url, specifications) VALUES (?, '\''Smartphone'\'', '\''UjiBrand'\'', 12345, 100, '\''Produk uji terlaris'\'', '\'''\'', '\''{}'\'')");
    $n1 = "ZZ-UJI-ORDER-TOP";
    $s1->bind_param("s", $n1); $s1->execute(); $id1 = $conn->insert_id; $s1->close();

    $s2 = $conn->prepare("INSERT INTO products (name, category, brand, price, stock, description, image_url, specifications) VALUES (?, '\''Smartphone'\'', '\''UjiBrand'\'', 77777, 60, '\''Produk uji batal'\'', '\'''\'', '\''{}'\'')");
    $n2 = "ZZ-UJI-ORDER-CANCEL";
    $s2->bind_param("s", $n2); $s2->execute(); $id2 = $conn->insert_id; $s2->close();

    $s3 = $conn->prepare("INSERT INTO products (name, category, brand, price, stock, description, image_url, specifications) VALUES (?, '\''Aksesoris'\'', '\''UjiBrand'\'', 50000, 1, '\''Produk uji stok kecil'\'', '\'''\'', '\''{}'\'')");
    $n3 = "ZZ-UJI-ORDER-LOW";
    $s3->bind_param("s", $n3); $s3->execute(); $id3 = $conn->insert_id; $s3->close();

    echo "$id1 $id2 $id3";
')
read -r PROD_TOP_ID PROD_CANCEL_ID PROD_LOW_ID <<< "$PROD_IDS"

if [ "${PROD_TOP_ID:-0}" -le 0 ] || [ "${PROD_CANCEL_ID:-0}" -le 0 ] || [ "${PROD_LOW_ID:-0}" -le 0 ]; then
    echo "Error: gagal membuat produk uji sementara."
    exit 1
fi

echo ""
echo "--- [1] Otorisasi (401/403) & Validasi Parameter days (400/200) ---"
http_call GET "api/admin/stats"
check_code "35 tanpa token -> 401" "401" "$HTTP_CODE"

http_call GET "api/admin/stats" "$TOK_U1"
check_code "35 user biasa -> 403" "403" "$HTTP_CODE"

http_call GET "api/admin/stats?days=0" "$TOK_ADM"
check_code "35 days=0 -> 400" "400" "$HTTP_CODE"

http_call GET "api/admin/stats?days=8" "$TOK_ADM"
check_code "35 days=8 -> 400" "400" "$HTTP_CODE"

http_call GET "api/admin/stats?days=abc" "$TOK_ADM"
check_code "35 days=abc -> 400" "400" "$HTTP_CODE"

http_call GET "api/admin/stats?days=7" "$TOK_ADM"
check_code "35 days=7 (admin) -> 200" "200" "$HTTP_CODE"
BEFORE_JSON="$HTTP_BODY"

DB_TODAY=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    echo $conn->query("SELECT CURDATE() AS d")->fetch_assoc()["d"];
')

CHECK_DAYS7=$(php -r '
    $j = json_decode(ltrim($argv[1], "\\\xEF\xBB\xBF"), true);
    $daily = $j["data"]["daily"] ?? [];
    $today = $argv[2];
    if (count($daily) !== 7) { echo "count=" . count($daily); exit(0); }
    for ($i = 1; $i < 7; $i++) {
        $prev = new DateTimeImmutable($daily[$i - 1]["date"]);
        $curr = new DateTimeImmutable($daily[$i]["date"]);
        if ($prev->modify("+1 day")->format("Y-m-d") !== $curr->format("Y-m-d")) {
            echo "non_consecutive"; exit(0);
        }
    }
    if ($daily[6]["date"] !== $today) { echo "last=" . $daily[6]["date"] . " expected=" . $today; exit(0); }
    echo "OK";
' "$BEFORE_JSON" "$DB_TODAY")
if [ "$CHECK_DAYS7" = "OK" ]; then
    pass_test "35 days=7 menghasilkan tepat 7 hari berurutan sampai tanggal DB ($DB_TODAY)"
else
    fail_test "35 days=7 deret tanggal" "$CHECK_DAYS7"
fi

http_call GET "api/admin/stats?days=30" "$TOK_ADM"
check_code "35 days=30 (admin) -> 200" "200" "$HTTP_CODE"
CHECK_DAYS30=$(php -r '
    $j = json_decode(ltrim($argv[1], "\\\xEF\xBB\xBF"), true);
    $daily = $j["data"]["daily"] ?? [];
    $today = $argv[2];
    if (count($daily) !== 30) { echo "count=" . count($daily); exit(0); }
    for ($i = 1; $i < 30; $i++) {
        $prev = new DateTimeImmutable($daily[$i - 1]["date"]);
        $curr = new DateTimeImmutable($daily[$i]["date"]);
        if ($prev->modify("+1 day")->format("Y-m-d") !== $curr->format("Y-m-d")) {
            echo "non_consecutive"; exit(0);
        }
    }
    if ($daily[29]["date"] !== $today) { echo "last=" . $daily[29]["date"] . " expected=" . $today; exit(0); }
    echo "OK";
' "$HTTP_BODY" "$DB_TODAY")
if [ "$CHECK_DAYS30" = "OK" ]; then
    pass_test "35 days=30 menghasilkan tepat 30 hari berurutan sampai tanggal DB ($DB_TODAY)"
else
    fail_test "35 days=30 deret tanggal" "$CHECK_DAYS30"
fi

echo ""
echo "--- [2] Uji Selisih: 1 Pesanan Dibayar (X) + 1 Pesanan Dibatalkan (Y) ---"
# Pesanan 1: PROD_TOP qty=50, harga=12345 (subtotal=617250), berat default 500g x 50 = 25000g (25 kg)
# Ongkir JNE = 10000 + (25-1)*4000 = 106000 -> total_price X = 617250 + 106000 = 723250, status dibayar
http_call POST api/cart "$TOK_U1" "{\"product_id\":$PROD_TOP_ID,\"quantity\":50}"
check_code "Tambah PROD_TOP qty=50 ke keranjang -> 201" "201" "$HTTP_CODE"

http_call POST api/orders "$TOK_U1" '{"recipient_name":"Budi Stats","recipient_phone":"081234567890","shipping_address":"Jl. Statistik No. 1, Bandung","payment_method":"transfer_bank","courier_code":"jne"}'
check_code "Checkout pesanan 1 (akan dibayar) -> 201" "201" "$HTTP_CODE"
ORDER_PAID_ID=$(php -r '$d=json_decode(ltrim($argv[1],"\\\xEF\xBB\xBF"),true); echo (int)($d["data"]["id"]??0);' "$HTTP_BODY")

http_call POST "api/orders/${ORDER_PAID_ID}/pay" "$TOK_U1"
check_code "Bayar simulasi pesanan 1 (dibayar, X=723250) -> 200" "200" "$HTTP_CODE"

# Pesanan 2: PROD_CANCEL qty=45, harga=77777 -> lalu dibatalkan
http_call POST api/cart "$TOK_U1" "{\"product_id\":$PROD_CANCEL_ID,\"quantity\":45}"
check_code "Tambah PROD_CANCEL qty=45 ke keranjang -> 201" "201" "$HTTP_CODE"

http_call POST api/orders "$TOK_U1" '{"recipient_name":"Budi Batal","recipient_phone":"081234567890","shipping_address":"Jl. Statistik No. 2, Bandung","payment_method":"cod","courier_code":"jne"}'
check_code "Checkout pesanan 2 (akan dibatalkan) -> 201" "201" "$HTTP_CODE"
ORDER_CANCEL_ID=$(php -r '$d=json_decode(ltrim($argv[1],"\\\xEF\xBB\xBF"),true); echo (int)($d["data"]["id"]??0);' "$HTTP_BODY")

http_call POST "api/orders/${ORDER_CANCEL_ID}/cancel" "$TOK_U1"
check_code "Batalkan pesanan 2 (dibatalkan, Y=3499965) -> 200" "200" "$HTTP_CODE"

# Ambil snapshot SESUDAH
http_call GET "api/admin/stats?days=7" "$TOK_ADM"
check_code "35 GET sesudah transaksi uji -> 200" "200" "$HTTP_CODE"
AFTER_JSON="$HTTP_BODY"

DELTA_REPORT=$(php -r '
    $b = json_decode(ltrim($argv[1], "\\\xEF\xBB\xBF"), true)["data"] ?? [];
    $a = json_decode(ltrim($argv[2], "\\\xEF\xBB\xBF"), true)["data"] ?? [];
    $prodTopId = (int)$argv[3];
    $prodCancelId = (int)$argv[4];
    $prodLowId = (int)$argv[5];

    $bt = $b["totals"] ?? [];
    $at = $a["totals"] ?? [];

    $checks = [];

    // 1. Revenue delta == 723250 (subtotal 617250 + ongkir JNE 25 kg 106000, hanya pesanan dibayar)
    $dRev = ($at["revenue"] ?? -1) - ($bt["revenue"] ?? -1);
    $checks["rev"] = ($dRev === 723250) ? "OK" : "delta=$dRev";

    // 2. Orders total delta == 2 & by_status bergeser tepat (+1 dibayar, +1 dibatalkan, lainnya 0)
    $dOrd = ($at["orders_total"] ?? -1) - ($bt["orders_total"] ?? -1);
    $bs = $bt["orders_by_status"] ?? [];
    $as = $at["orders_by_status"] ?? [];
    $stOk = ($dOrd === 2)
        && (($as["dibayar"] ?? -1) - ($bs["dibayar"] ?? -1) === 1)
        && (($as["dibatalkan"] ?? -1) - ($bs["dibatalkan"] ?? -1) === 1)
        && (($as["menunggu_pembayaran"] ?? -1) - ($bs["menunggu_pembayaran"] ?? -1) === 0)
        && (($as["dikirim"] ?? -1) - ($bs["dikirim"] ?? -1) === 0)
        && (($as["selesai"] ?? -1) - ($bs["selesai"] ?? -1) === 0);
    $checks["status"] = $stOk ? "OK" : "dOrd=$dOrd";

    // 3. items_sold delta == 50 (pesanan dibatalkan 45 TIDAK ikut)
    $dItems = ($at["items_sold"] ?? -1) - ($bt["items_sold"] ?? -1);
    $checks["items"] = ($dItems === 50) ? "OK" : "delta=$dItems";

    // 4. daily hari ini: revenue +723250, orders +1 (dibatalkan TIDAK ikut)
    $bToday = $b["daily"][count($b["daily"]) - 1] ?? [];
    $aToday = $a["daily"][count($a["daily"]) - 1] ?? [];
    $dDailyRev = ($aToday["revenue"] ?? -1) - ($bToday["revenue"] ?? -1);
    $dDailyOrd = ($aToday["orders"] ?? -1) - ($bToday["orders"] ?? -1);
    $checks["daily"] = ($dDailyRev === 723250 && $dDailyOrd === 1) ? "OK" : "rev=$dDailyRev ord=$dDailyOrd";

    // 5. top_products memuat PROD_TOP (qty=50, rev=617250) dan TIDAK memuat PROD_CANCEL
    $top = $a["top_products"] ?? [];
    $foundTop = false;
    $foundCancel = false;
    foreach ($top as $tp) {
        if ((int)($tp["product_id"] ?? 0) === $prodTopId
            && (int)($tp["quantity_sold"] ?? 0) === 50
            && (int)($tp["revenue"] ?? 0) === 617250) {
            $foundTop = true;
        }
        if ((int)($tp["product_id"] ?? 0) === $prodCancelId) {
            $foundCancel = true;
        }
    }
    $checks["top"] = ($foundTop && !$foundCancel && count($top) <= 5)
        ? "OK"
        : "foundTop=" . ($foundTop ? "1" : "0") . " foundCancel=" . ($foundCancel ? "1" : "0");

    // 6. low_stock memuat PROD_LOW (stock=1) dan semua item stock <= 5 urut naik
    $low = $a["low_stock"] ?? [];
    $foundLow = false;
    $sortedOk = true;
    $prevStock = -1;
    foreach ($low as $ls) {
        $stk = (int)($ls["stock"] ?? 999);
        if ($stk > 5 || $stk < $prevStock) $sortedOk = false;
        $prevStock = $stk;
        if ((int)($ls["id"] ?? 0) === $prodLowId && $stk === 1) {
            $foundLow = true;
        }
    }
    $checks["low"] = ($foundLow && $sortedOk && count($low) <= 10)
        ? "OK"
        : "foundLow=" . ($foundLow ? "1" : "0") . " sorted=" . ($sortedOk ? "1" : "0");

    foreach ($checks as $k => $v) {
        echo "$k=$v\n";
    }
' "$BEFORE_JSON" "$AFTER_JSON" "$PROD_TOP_ID" "$PROD_CANCEL_ID" "$PROD_LOW_ID")

declare -A DRES
while IFS='=' read -r k v; do
    [ -n "$k" ] && DRES["$k"]="$v"
done <<< "$DELTA_REPORT"

if [ "${DRES[rev]:-}" = "OK" ]; then
    pass_test "Selisih revenue naik tepat X=723250 (617250 + ongkir 106000; dibatalkan tidak dihitung)"
else
    fail_test "Selisih revenue" "${DRES[rev]:-kosong}"
fi

if [ "${DRES[status]:-}" = "OK" ]; then
    pass_test "Selisih orders_total (+2) & orders_by_status (+1 dibayar, +1 dibatalkan, lainnya 0) cocok"
else
    fail_test "Selisih orders_by_status" "${DRES[status]:-kosong}"
fi

if [ "${DRES[items]:-}" = "OK" ]; then
    pass_test "Selisih items_sold naik tepat 50 (item pesanan dibatalkan tidak dihitung)"
else
    fail_test "Selisih items_sold" "${DRES[items]:-kosong}"
fi

if [ "${DRES[daily]:-}" = "OK" ]; then
    pass_test "Selisih daily hari ini naik tepat revenue=+723250 & orders=+1 (dibatalkan tidak masuk)"
else
    fail_test "Selisih daily hari ini" "${DRES[daily]:-kosong}"
fi

if [ "${DRES[top]:-}" = "OK" ]; then
    pass_test "top_products memuat ZZ-UJI-ORDER-TOP (qty=50, rev=617250) & tidak memuat produk dibatalkan"
else
    fail_test "top_products" "${DRES[top]:-kosong}"
fi

if [ "${DRES[low]:-}" = "OK" ]; then
    pass_test "low_stock memuat ZZ-UJI-ORDER-LOW (stock=1) & urut stok naik <= 5"
else
    fail_test "low_stock" "${DRES[low]:-kosong}"
fi

echo ""
echo "=============================================================================="
echo " Ringkasan Uji Statistik Admin: LULUS=${PASS_COUNT} | GAGAL=${FAIL_COUNT}"
echo "=============================================================================="

[ "$FAIL_COUNT" -eq 0 ]
