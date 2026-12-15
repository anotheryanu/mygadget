#!/usr/bin/env bash
# ==============================================================================
# MyGadget — Skrip Uji Ongkir Asli RajaOngkir (Revisi 5, mode simulasi/cadangan)
#
# Cara pakai:
#   ./tests/rajaongkir_check.sh [BASE_URL]
#   Default BASE_URL: http://127.0.0.1/mygadget-api
#
# Prinsip: TIDAK bergantung pada API key dan TIDAK memakai kuota API.
# Diasumsikan config/rajaongkir.php TIDAK ada (mode simulasi penuh).
#
# Cakupan:
# - Parser offline (tests/rajaongkir_parse_test.php)
# - GET /api/shipping/destinations: 401 tanpa token, 400 < 3 karakter, 503 saat API tidak aktif
# - GET /api/shipping/options?destination_id=...: 200 opsi simulasi + source=simulasi + fallback_reason
# - POST /api/orders: "jne:REG" tanpa destination_id -> 400; "jne:REG" saat API tidak aktif -> 409;
#   checkout simulasi lama ("jne") -> 201 dengan snapshot shipping_source=simulasi
# - Detail pesanan memuat field snapshot baru
# - Pesanan lama tetap terbuka
# - config/rajaongkir.php & config/rajaongkir_helper.php via HTTP -> 403
#
# Keamanan data: hanya memakai akun uji-ro-*@example.com dan produk ZZ-UJI-RO,
# dibersihkan otomatis pada trap EXIT (produk uji dihapus sebelum akun uji),
# termasuk baris uji di rajaongkir_cache.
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

EMAIL_U1="uji-ro-u1@example.com"
EMAIL_ADM="uji-ro-adm@example.com"
TEST_PASS="UjiRajaOngkir_$(head -c 10 /dev/urandom | od -An -tx1 | tr -d ' \n')"
TOK_U1=""
TOK_ADM=""
PROD_ID=0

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
        // Hapus produk uji lebih dulu sebelum akun uji
        $pid = (int)$argv[4];
        if ($pid > 0) {
            $sp = $conn->prepare("DELETE FROM products WHERE id = ? AND name LIKE '\''ZZ-UJI-RO%'\''");
            $sp->bind_param("i", $pid);
            $sp->execute();
            $sp->close();
        }
        $conn->query("DELETE FROM products WHERE name LIKE '\''ZZ-UJI-RO%'\''");

        $su = $conn->prepare("DELETE FROM users WHERE email IN (?, ?)");
        $su->bind_param("ss", $argv[1], $argv[2]);
        $su->execute();
        $su->close();

        // Bersihkan baris cache uji (pola cache_key dest:*) yang dibuat pengujian ini
        $conn->query("DELETE FROM rajaongkir_cache WHERE cache_key LIKE '\''dest:%'\''");
    ' "$EMAIL_U1" "$EMAIL_ADM" "$PROD_ID" >/dev/null 2>&1 || true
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
echo " MyGadget — Uji Ongkir Asli RajaOngkir (Revisi 5, mode simulasi)"
echo " Target API: $BASE_URL"
echo "=============================================================================="

# ------------------------------------------------------------------------------
# [0] Parser offline (tanpa jaringan / API key)
# ------------------------------------------------------------------------------
echo ""
echo "--- [0] Parser offline RajaOngkir ---"
PARSE_OUT=$(php "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/rajaongkir_parse_test.php" 2>&1)
PARSE_RC=$?
printf '%s\n' "$PARSE_OUT"
PARSE_PASS=$(printf '%s\n' "$PARSE_OUT" | grep -c '^\[LULUS\]' || true)
PARSE_FAIL=$(printf '%s\n' "$PARSE_OUT" | grep -c '^\[GAGAL\]' || true)
PASS_COUNT=$((PASS_COUNT + PARSE_PASS))
FAIL_COUNT=$((FAIL_COUNT + PARSE_FAIL))
if [ "$PARSE_RC" -eq 0 ] && [ "$PARSE_FAIL" -eq 0 ]; then
    pass_test "parser offline semua skenario (sukses, meta bukan 200, JSON rusak, data kosong)"
else
    fail_test "parser offline" "exit=$PARSE_RC gagal=$PARSE_FAIL"
fi

# Pastikan mode simulasi (config/rajaongkir.php tidak ada)
RO_STATE=$(php -r '
    require "/var/www/html/mygadget-api/config/rajaongkir_helper.php";
    echo mg_ro_is_active() ? "ACTIVE" : "INACTIVE";
')
if [ "$RO_STATE" = "INACTIVE" ]; then
    pass_test "mode simulasi aktif (config/rajaongkir.php tidak ada / tidak aktif)"
else
    fail_test "mode simulasi" "RajaOngkir terdeteksi AKTIF; uji ini mengharapkan mode simulasi"
fi

# Siapkan produk uji ZZ-UJI-RO (berat 1000g, harga 100000, stok 10)
PROD_ID=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $conn->query("DELETE FROM products WHERE name LIKE '\''ZZ-UJI-RO%'\''");
    $su = $conn->prepare("DELETE FROM users WHERE email IN (?, ?)");
    $su->bind_param("ss", $argv[1], $argv[2]);
    $su->execute();
    $su->close();

    $sp = $conn->prepare(
        "INSERT INTO products (name, brand, category, price, stock, weight_gram, description, image_url, specifications)
         VALUES ('\''ZZ-UJI-RO'\'', '\''UjiBrand'\'', '\''Laptop'\'', 100000, 10, 1000, '\''Produk uji RajaOngkir 1000g'\'', '\'''\'', '\''{}'\'')"
    );
    $sp->execute();
    $id = $conn->insert_id;
    $sp->close();
    echo $id;
' "$EMAIL_U1" "$EMAIL_ADM")

register_and_login() {
    local name="$1"
    local email="$2"
    local make_admin="${3:-0}"
    http_call POST "api/register" "" "{\"name\":\"$name\",\"email\":\"$email\",\"password\":\"$TEST_PASS\",\"password_confirmation\":\"$TEST_PASS\"}"
    if [ "$make_admin" = "1" ]; then
        php -r '
            require "/var/www/html/mygadget-api/config/database.php";
            $stmt = $conn->prepare("UPDATE users SET role = '\''admin'\'' WHERE email = ?");
            $stmt->bind_param("s", $argv[1]);
            $stmt->execute();
            $stmt->close();
        ' "$email"
    fi
    http_call POST "api/login" "" "{\"email\":\"$email\",\"password\":\"$TEST_PASS\"}"
    json_get "$HTTP_BODY" "data.token"
}

TOK_U1=$(register_and_login "Pembeli RajaOngkir" "$EMAIL_U1" 0)
TOK_ADM=$(register_and_login "Admin RajaOngkir" "$EMAIL_ADM" 1)

if [ -z "$TOK_U1" ] || [ -z "$TOK_ADM" ] || [ "$PROD_ID" -le 0 ]; then
    fail_test "Setup akun dan produk uji ZZ-UJI-RO" "gagal inisialisasi"
    exit 1
fi

# ------------------------------------------------------------------------------
# [1] GET /api/shipping/destinations
# ------------------------------------------------------------------------------
echo ""
echo "--- [1] GET /api/shipping/destinations ---"
http_call GET "api/shipping/destinations?search=kotabumi" ""
check_code "43 pencarian tujuan tanpa token -> 401" "401" "$HTTP_CODE"

http_call GET "api/shipping/destinations?search=ko" "$TOK_U1"
check_code "43 pencarian < 3 karakter -> 400" "400" "$HTTP_CODE"

http_call GET "api/shipping/destinations?search=kotabumi" "$TOK_U1"
check_code "43 pencarian valid saat API tidak aktif -> 503" "503" "$HTTP_CODE"
DEST_DATA=$(json_get "$HTTP_BODY" "errors.data")
if [ "$DEST_DATA" = "[]" ]; then
    pass_test "43 respons 503 menyertakan data kosong []"
else
    fail_test "43 data kosong pada 503" "diterima: $DEST_DATA"
fi

# ------------------------------------------------------------------------------
# [2] GET /api/shipping/options dengan destination_id (mode simulasi/cadangan)
# ------------------------------------------------------------------------------
echo ""
echo "--- [2] GET /api/shipping/options?destination_id=... ---"
http_call POST "api/cart" "$TOK_U1" "{\"product_id\":$PROD_ID,\"quantity\":2}"
check_code "Tambah ZZ-UJI-RO (1000g x 2) ke keranjang -> 201" "201" "$HTTP_CODE"

http_call GET "api/shipping/options?destination_id=1391" "$TOK_U1"
check_code "36 options + destination_id saat API tidak aktif -> 200" "200" "$HTTP_CODE"
OPT_OK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    $ok = (($d["source"] ?? "") === "simulasi")
       && (($d["fallback_reason"] ?? "") === "api_tidak_tersedia")
       && ((int)($d["total_weight_gram"] ?? -1) === 2000)
       && is_array($d["options"] ?? null) && count($d["options"]) === 3;
    foreach (($d["options"] ?? []) as $o) {
        if (($o["source"] ?? "") !== "simulasi") { $ok = false; }
        if (!array_key_exists("service", $o) || !array_key_exists("description", $o)) { $ok = false; }
    }
    // Urut termurah: sicepat < jnt < jne (2000g = 2kg)
    $codes = array_map(fn($o) => $o["code"], $d["options"] ?? []);
    if ($codes !== ["sicepat", "jnt", "jne"]) { $ok = false; }
    echo $ok ? "OK" : json_encode($d);
' "$HTTP_BODY")
if [ "$OPT_OK" = "OK" ]; then
    pass_test "36 fallback: source=simulasi, fallback_reason=api_tidak_tersedia, 3 opsi simulasi urut termurah"
else
    fail_test "36 fallback options" "$OPT_OK"
fi

# ------------------------------------------------------------------------------
# [3] POST /api/orders — opsi RajaOngkir & simulasi
# ------------------------------------------------------------------------------
echo ""
echo "--- [3] POST /api/orders (Opsi RajaOngkir vs Simulasi) ---"
# "jne:REG" tanpa destination_id -> 400
http_call POST "api/orders" "$TOK_U1" '{"recipient_name":"Budi RajaOngkir","recipient_phone":"081234567890","shipping_address":"Jl. Uji RajaOngkir No. 1, Lampung","payment_method":"transfer_bank","courier_code":"jne:REG"}'
check_code "21 courier_code jne:REG tanpa destination_id -> 400" "400" "$HTTP_CODE"

# "jne:REG" dengan destination_id saat API tidak aktif -> 409
http_call POST "api/orders" "$TOK_U1" '{"recipient_name":"Budi RajaOngkir","recipient_phone":"081234567890","shipping_address":"Jl. Uji RajaOngkir No. 1, Lampung","payment_method":"transfer_bank","courier_code":"jne:REG","destination_id":1391,"destination_label":"KOTABUMI, LAMPUNG UTARA"}'
check_code "21 courier_code jne:REG saat API tidak aktif -> 409" "409" "$HTTP_CODE"

# Checkout simulasi lama ("jne") tetap berhasil + snapshot shipping_source=simulasi
http_call POST "api/orders" "$TOK_U1" '{"recipient_name":"Budi RajaOngkir","recipient_phone":"081234567890","shipping_address":"Jl. Uji RajaOngkir No. 1, Lampung","payment_method":"transfer_bank","courier_code":"jne","shipping_cost":0,"total_price":1}'
check_code "21 checkout simulasi lama (jne) -> 201" "201" "$HTTP_CODE"
ORD_ID=$(json_get "$HTTP_BODY" "data.id")

SIM_CHECK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    // 2000g -> 2kg: jne = 10000 + 1*4000 = 14000; subtotal 200000; total 214000
    $ok = ((int)($d["subtotal"] ?? -1) === 200000)
       && ((int)($d["shipping_cost"] ?? -1) === 14000)
       && ((int)($d["total_price"] ?? -1) === 214000)
       && (($d["shipping_courier_code"] ?? "") === "jne")
       && (($d["shipping_source"] ?? "") === "simulasi")
       && array_key_exists("shipping_service", $d) && $d["shipping_service"] === null
       && array_key_exists("shipping_etd", $d) && $d["shipping_etd"] === null
       && array_key_exists("shipping_destination_id", $d) && $d["shipping_destination_id"] === null
       && array_key_exists("shipping_destination_label", $d) && $d["shipping_destination_label"] === null;
    echo $ok ? "OK" : json_encode($d);
' "$HTTP_BODY")
if [ "$SIM_CHECK" = "OK" ]; then
    pass_test "21 snapshot simulasi: ongkir=14000, total=214000, shipping_source=simulasi, field RajaOngkir null"
else
    fail_test "21 snapshot simulasi" "$SIM_CHECK"
fi

# ------------------------------------------------------------------------------
# [4] Detail pesanan memuat field snapshot baru
# ------------------------------------------------------------------------------
echo ""
echo "--- [4] GET /api/orders/{id} (field snapshot baru) ---"
http_call GET "api/orders/$ORD_ID" "$TOK_U1"
check_code "23 detail pesanan -> 200" "200" "$HTTP_CODE"
DETAIL_OK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    $need = ["shipping_service", "shipping_etd", "shipping_source", "shipping_destination_id", "shipping_destination_label"];
    $ok = true;
    foreach ($need as $k) { if (!array_key_exists($k, $d)) { $ok = false; } }
    if (($d["shipping_source"] ?? "") !== "simulasi") { $ok = false; }
    echo $ok ? "OK" : json_encode($d);
' "$HTTP_BODY")
if [ "$DETAIL_OK" = "OK" ]; then
    pass_test "23 detail memuat shipping_service/etd/source/destination_id/label"
else
    fail_test "23 field snapshot detail" "$DETAIL_OK"
fi

# ------------------------------------------------------------------------------
# [5] Pesanan lama tetap terbuka
# ------------------------------------------------------------------------------
echo ""
echo "--- [5] Kompatibilitas Pesanan Lama ---"
OLD_ORDER_ID=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $r = $conn->query("SELECT id FROM orders WHERE shipping_courier_code IS NULL ORDER BY id ASC LIMIT 1")->fetch_assoc();
    echo $r ? (int)$r["id"] : 0;
')
if [ "$OLD_ORDER_ID" -gt 0 ]; then
    http_call GET "api/orders/$OLD_ORDER_ID" "$TOK_ADM"
    check_code "23 pesanan lama (id=$OLD_ORDER_ID) tetap bisa dibuka -> 200" "200" "$HTTP_CODE"
    OLD_OK=$(php -r '
        $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
        $ok = ((int)($d["shipping_cost"] ?? -1) === 0)
           && ($d["shipping_courier_code"] === null)
           && array_key_exists("shipping_source", $d)
           && ($d["shipping_source"] ?? "") === "simulasi";
        echo $ok ? "OK" : json_encode($d);
    ' "$HTTP_BODY")
    if [ "$OLD_OK" = "OK" ]; then
        pass_test "23 pesanan lama valid: shipping_cost=0, tanpa kurir, shipping_source=simulasi"
    else
        fail_test "23 data pesanan lama" "$OLD_OK"
    fi
else
    fail_test "23 pesanan lama" "tidak ditemukan pesanan lama untuk diuji"
fi

# ------------------------------------------------------------------------------
# [6] Proteksi file konfigurasi/helper via HTTP -> 403
# ------------------------------------------------------------------------------
echo ""
echo "--- [6] Proteksi config/rajaongkir.php & rajaongkir_helper.php via HTTP ---"
for f in "config/rajaongkir.php" "config/rajaongkir_helper.php" "config/rajaongkir.example.php"; do
    code=$(curl -sS -o /dev/null -w '%{http_code}' "${BASE_URL}/${f}")
    check_code "akses HTTP /${f} -> 403" "403" "$code"
done

echo ""
echo "=============================================================================="
echo " Ringkasan Uji RajaOngkir: LULUS=$PASS_COUNT | GAGAL=$FAIL_COUNT"
echo "=============================================================================="

if [ "$FAIL_COUNT" -gt 0 ]; then
    exit 1
fi
exit 0
