#!/usr/bin/env bash
# ==============================================================================
# MyGadget — Uji MANUAL ongkir asli RajaOngkir (memakai kuota API & key asli)
#
# TIDAK dijalankan oleh tests/run_all.sh. Jalankan hanya bila config/rajaongkir.php
# sudah berisi API key asli dan origin_destination_id sudah diisi.
#
# Cara pakai:
#   ./tests/rajaongkir_live_check.sh [BASE_URL] ["<kata kunci tujuan>"]
#   Default BASE_URL: http://127.0.0.1/mygadget-api
#   Default kata kunci tujuan: "Jakarta Selatan"
#
# Alur:
#   1. Cari tujuan (GET /api/shipping/destinations)
#   2. Minta opsi ongkir asli (GET /api/shipping/options?destination_id=...)
#   3. Buat satu pesanan uji dengan opsi RajaOngkir (POST /api/orders)
#   4. Bersihkan akun, produk uji, pesanan, dan cache uji
#
# Keamanan data: hanya memakai akun uji-ro-live-*@example.com dan produk ZZ-UJI-RO-LIVE,
# dibersihkan otomatis pada trap EXIT. API key tidak pernah dicetak.
# ==============================================================================

set -u

BASE_URL="${1:-http://127.0.0.1/mygadget-api}"
BASE_URL="${BASE_URL%/}"
DEST_KEYWORD="${2:-Jakarta Selatan}"

if ! command -v curl >/dev/null 2>&1 || ! command -v php >/dev/null 2>&1; then
    echo "Error: skrip ini memerlukan 'curl' dan 'php'."
    exit 1
fi

# --- Cek konfigurasi RajaOngkir aktif (tanpa mencetak key) ---
RO_STATE=$(php -r '
    require "/var/www/html/mygadget-api/config/rajaongkir_helper.php";
    $cfg = mg_ro_load_config();
    if ($cfg === null) { echo "INACTIVE"; exit; }
    echo "ACTIVE:" . $cfg["origin_destination_id"];
' 2>/dev/null)

if [ "${RO_STATE%%:*}" != "ACTIVE" ]; then
    echo "RajaOngkir belum aktif."
    echo ""
    echo "Langkah singkat:"
    echo "  1. cp /var/www/html/mygadget-api/config/rajaongkir.example.php \\"
    echo "        /var/www/html/mygadget-api/config/rajaongkir.php"
    echo "  2. Isi 'api_key' (Shipping Cost dari collaborator.komerce.id),"
    echo "     set 'enabled' => true, dan isi 'origin_destination_id' (cari dengan tools/rajaongkir_find_id.sh)."
    echo "  3. chmod 640 config/rajaongkir.php   (pemilik: user Anda, grup: www-data)"
    echo "  4. Jalankan lagi: $0 \"$BASE_URL\" \"$DEST_KEYWORD\""
    exit 1
fi
ORIGIN_ID="${RO_STATE##*:}"
if [ "$ORIGIN_ID" -le 0 ]; then
    echo "origin_destination_id belum diisi di config/rajaongkir.php."
    echo "Cari ID lokasi asal dengan: ./tools/rajaongkir_find_id.sh \"<nama lokasi>\""
    exit 1
fi
echo "RajaOngkir aktif (origin_destination_id=$ORIGIN_ID)."

PASS_COUNT=0
FAIL_COUNT=0
EMAIL_U1="uji-ro-live-u1@example.com"
TEST_PASS="UjiRoLive_$(head -c 10 /dev/urandom | od -An -tx1 | tr -d ' \n')"
TOK_U1=""
PROD_ID=0
ORD_ID=0

pass_test() { printf "[LULUS] %s\n" "$1"; PASS_COUNT=$((PASS_COUNT + 1)); }
fail_test() { printf "[GAGAL] %s (%s)\n" "$1" "$2"; FAIL_COUNT=$((FAIL_COUNT + 1)); }

cleanup() {
    php -r '
        require "/var/www/html/mygadget-api/config/database.php";
        $oid = (int)$argv[3];
        if ($oid > 0) {
            $so = $conn->prepare("DELETE FROM orders WHERE id = ?");
            $so->bind_param("i", $oid);
            $so->execute();
            $so->close();
        }
        $pid = (int)$argv[4];
        if ($pid > 0) {
            $sp = $conn->prepare("DELETE FROM products WHERE id = ? AND name LIKE '\''ZZ-UJI-RO-LIVE%'\''");
            $sp->bind_param("i", $pid);
            $sp->execute();
            $sp->close();
        }
        $conn->query("DELETE FROM products WHERE name LIKE '\''ZZ-UJI-RO-LIVE%'\''");
        $su = $conn->prepare("DELETE FROM users WHERE email = ?");
        $su->bind_param("s", $argv[1]);
        $su->execute();
        $su->close();
        $conn->query("DELETE FROM rajaongkir_cache WHERE cache_key LIKE '\''dest:%'\''");
    ' "$EMAIL_U1" "$PROD_ID" "$ORD_ID" "$PROD_ID" >/dev/null 2>&1 || true
    unset TEST_PASS TOK_U1
}
trap cleanup EXIT INT TERM

http_call() {
    local method="$1"; local path="$2"; local token="${3:-}"; local json_body="${4:-}"
    local url="${BASE_URL}/${path#/}"; local tmp; tmp=$(mktemp)
    local code
    if [ -n "$token" ] && [ -n "$json_body" ]; then
        code=$(curl -sS -o "$tmp" -w '%{http_code}' -X "$method" -H "Content-Type: application/json" -H "Accept: application/json" \
            -K <(printf 'header = "Authorization: Bearer %s"\n' "$token") --data-binary "$json_body" "$url")
    elif [ -n "$token" ]; then
        code=$(curl -sS -o "$tmp" -w '%{http_code}' -X "$method" -H "Accept: application/json" \
            -K <(printf 'header = "Authorization: Bearer %s"\n' "$token") "$url")
    elif [ -n "$json_body" ]; then
        code=$(curl -sS -o "$tmp" -w '%{http_code}' -X "$method" -H "Content-Type: application/json" -H "Accept: application/json" --data-binary "$json_body" "$url")
    else
        code=$(curl -sS -o "$tmp" -w '%{http_code}' -X "$method" -H "Accept: application/json" "$url")
    fi
    HTTP_CODE="$code"; HTTP_BODY=$(cat "$tmp"); rm -f "$tmp"
}

json_get() {
    php -r '
        $data = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true);
        if (!is_array($data)) { echo ""; exit; }
        $cur = $data;
        foreach (explode(".", $argv[2]) as $k) {
            if (is_array($cur) && array_key_exists($k, $cur)) { $cur = $cur[$k]; } else { echo ""; exit; }
        }
        if (is_bool($cur)) echo $cur ? "true" : "false";
        elseif ($cur === null) echo "null";
        elseif (is_scalar($cur)) echo (string)$cur;
        else echo json_encode($cur);
    ' "$1" "$2"
}

echo "=============================================================================="
echo " MyGadget — Uji LIVE Ongkir RajaOngkir (memakai kuota API)"
echo " Target API: $BASE_URL | Tujuan: \"$DEST_KEYWORD\""
echo "=============================================================================="

# Siapkan produk uji
PROD_ID=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $conn->query("DELETE FROM products WHERE name LIKE '\''ZZ-UJI-RO-LIVE%'\''");
    $sp = $conn->prepare(
        "INSERT INTO products (name, brand, category, price, stock, weight_gram, description, image_url, specifications)
         VALUES ('\''ZZ-UJI-RO-LIVE'\'', '\''UjiBrand'\'', '\''Laptop'\'', 100000, 5, 1000, '\''Produk uji live RajaOngkir 1000g'\'', '\'''\'', '\''{}'\'')"
    );
    $sp->execute(); $id = $conn->insert_id; $sp->close(); echo $id;
')

http_call POST "api/register" "" "{\"name\":\"Uji Ro Live\",\"email\":\"$EMAIL_U1\",\"password\":\"$TEST_PASS\",\"password_confirmation\":\"$TEST_PASS\"}"
http_call POST "api/login" "" "{\"email\":\"$EMAIL_U1\",\"password\":\"$TEST_PASS\"}"
TOK_U1=$(json_get "$HTTP_BODY" "data.token")
if [ -z "$TOK_U1" ] || [ "$PROD_ID" -le 0 ]; then
    fail_test "Setup akun & produk uji live" "gagal inisialisasi"
    exit 1
fi

# [1] Cari tujuan
echo ""
echo "--- [1] Cari tujuan: \"$DEST_KEYWORD\" ---"
http_call GET "api/shipping/destinations?search=$(php -r 'echo rawurlencode($argv[1]);' "$DEST_KEYWORD")" "$TOK_U1"
if [ "$HTTP_CODE" = "200" ]; then
    pass_test "pencarian tujuan -> 200"
else
    fail_test "pencarian tujuan" "HTTP $HTTP_CODE: $HTTP_BODY"
    exit 1
fi
DEST_ID=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    echo isset($d[0]["id"]) ? (int)$d[0]["id"] : 0;
' "$HTTP_BODY")
DEST_LABEL=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    echo isset($d[0]["label"]) ? $d[0]["label"] : "";
' "$HTTP_BODY")
if [ "$DEST_ID" -gt 0 ]; then
    pass_test "tujuan ditemukan: id=$DEST_ID label=\"$DEST_LABEL\""
else
    fail_test "tujuan ditemukan" "tidak ada hasil"
    exit 1
fi

# [2] Opsi ongkir asli
echo ""
echo "--- [2] Opsi ongkir asli (destination_id=$DEST_ID) ---"
http_call POST "api/cart" "$TOK_U1" "{\"product_id\":$PROD_ID,\"quantity\":1}"
http_call GET "api/shipping/options?destination_id=$DEST_ID" "$TOK_U1"
if [ "$HTTP_CODE" = "200" ]; then
    SRC=$(json_get "$HTTP_BODY" "data.source")
    if [ "$SRC" = "rajaongkir" ]; then
        pass_test "options -> 200 source=rajaongkir"
    else
        fail_test "options source" "source=$SRC (diharapkan rajaongkir)"
    fi
else
    fail_test "options" "HTTP $HTTP_CODE: $HTTP_BODY"
    exit 1
fi
FIRST_CODE=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    echo $d["options"][0]["code"] ?? "";
' "$HTTP_BODY")
FIRST_COST=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    echo $d["options"][0]["cost"] ?? "";
' "$HTTP_BODY")
if [ -n "$FIRST_CODE" ]; then
    pass_test "opsi termurah: $FIRST_CODE = Rp$FIRST_COST"
else
    fail_test "opsi termurah" "tidak ada opsi"
    exit 1
fi

# [3] Buat pesanan uji dengan opsi asli
echo ""
echo "--- [3] Buat pesanan uji dengan opsi RajaOngkir ($FIRST_CODE) ---"
BODY=$(printf '{"recipient_name":"Uji Ro Live","recipient_phone":"081234567890","shipping_address":"Jl. Uji Live RajaOngkir No. 1, Lampung","payment_method":"transfer_bank","courier_code":"%s","destination_id":%s,"destination_label":"%s"}' \
    "$FIRST_CODE" "$DEST_ID" "$(printf '%s' "$DEST_LABEL" | sed 's/"/\\"/g')")
http_call POST "api/orders" "$TOK_U1" "$BODY"
if [ "$HTTP_CODE" = "201" ]; then
    ORD_ID=$(json_get "$HTTP_BODY" "data.id")
    SRC2=$(json_get "$HTTP_BODY" "data.shipping_source")
    COST2=$(json_get "$HTTP_BODY" "data.shipping_cost")
    pass_test "pesanan uji dibuat id=$ORD_ID, shipping_source=$SRC2, ongkir=$COST2"
else
    fail_test "buat pesanan uji" "HTTP $HTTP_CODE: $HTTP_BODY"
fi

echo ""
echo "=============================================================================="
echo " Ringkasan Uji LIVE RajaOngkir: LULUS=$PASS_COUNT | GAGAL=$FAIL_COUNT"
echo " Data uji akan dibersihkan otomatis."
echo "=============================================================================="

[ "$FAIL_COUNT" -gt 0 ] && exit 1
exit 0
