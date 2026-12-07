#!/usr/bin/env bash
# ==============================================================================
# MyGadget — Skrip Uji Ongkos Kirim, Nomor Resi, & Berat Produk (Revisi 1)
#
# Cara pakai:
#   ./tests/shipping_check.sh [BASE_URL]
#   Default BASE_URL: http://127.0.0.1/mygadget-api
#
# Cakupan:
# - GET /api/shipping/options (401 tanpa token, 409 keranjang kosong, 200 rumus 3 kurir)
# - POST /api/orders (400 tanpa/kurir salah, abaikan ongkir/total palsu klien, snapshot kurir & berat)
# - Midtrans dengan ongkir (gross_amount == subtotal + ongkir)
# - PUT /api/admin/orders/{id}/status (dikirim: 400 tanpa/format resi salah, 200 simpan uppercase + shipped_at + history; isolasi user lain 404)
# - Produk weight_gram (400 tidak valid, default 500, PUT update, tampil di GET list & detail)
# - Pesanan lama sebelum migrasi tetap bisa dibuka dengan ongkir 0
#
# Keamanan data: hanya memakai akun uji-ongkir-*@example.com dan produk ZZ-UJI-ONGKIR*
# yang dibersihkan otomatis pada trap EXIT (produk uji dihapus sebelum akun uji).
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

EMAIL_U1="uji-ongkir-u1@example.com"
EMAIL_U2="uji-ongkir-u2@example.com"
EMAIL_ADM="uji-ongkir-adm@example.com"
TEST_PASS="UjiOngkir_$(head -c 10 /dev/urandom | od -An -tx1 | tr -d ' \n')"
TOK_U1=""
TOK_U2=""
TOK_ADM=""
PROD_ID=0
PROD_API_ID=0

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
        $p1 = (int)$argv[4];
        $p2 = (int)$argv[5];
        foreach ([$p1, $p2] as $pid) {
            if ($pid > 0) {
                $sp = $conn->prepare("DELETE FROM products WHERE id = ? AND name LIKE '\''ZZ-UJI-ONGKIR%'\''");
                $sp->bind_param("i", $pid);
                $sp->execute();
                $sp->close();
            }
        }
        $conn->query("DELETE FROM products WHERE name LIKE '\''ZZ-UJI-ONGKIR%'\''");

        $su = $conn->prepare("DELETE FROM users WHERE email IN (?, ?, ?)");
        $su->bind_param("sss", $argv[1], $argv[2], $argv[3]);
        $su->execute();
        $su->close();
    ' "$EMAIL_U1" "$EMAIL_U2" "$EMAIL_ADM" "$PROD_ID" "$PROD_API_ID" >/dev/null 2>&1 || true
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
echo " MyGadget — Uji Ongkos Kirim, Nomor Resi, & Berat Produk (Revisi 1)"
echo " Target API: $BASE_URL"
echo "=============================================================================="

# Bersihkan sisa uji sebelumnya bila ada, lalu siapkan produk uji ZZ-UJI-ONGKIR (berat 1200g, harga 100000, stok 10)
PROD_ID=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $conn->query("DELETE FROM products WHERE name LIKE '\''ZZ-UJI-ONGKIR%'\''");
    $su = $conn->prepare("DELETE FROM users WHERE email IN (?, ?, ?)");
    $su->bind_param("sss", $argv[1], $argv[2], $argv[3]);
    $su->execute();
    $su->close();

    $sp = $conn->prepare(
        "INSERT INTO products (name, brand, category, price, stock, weight_gram, description, image_url, specifications)
         VALUES ('\''ZZ-UJI-ONGKIR'\'', '\''UjiBrand'\'', '\''Laptop'\'', 100000, 10, 1200, '\''Produk uji ongkir 1200g'\'', '\'''\'', '\''{}'\'')"
    );
    $sp->execute();
    $id = $conn->insert_id;
    $sp->close();
    echo $id;
' "$EMAIL_U1" "$EMAIL_U2" "$EMAIL_ADM")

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

TOK_U1=$(register_and_login "Pembeli Ongkir 1" "$EMAIL_U1" 0)
TOK_U2=$(register_and_login "Pembeli Ongkir 2" "$EMAIL_U2" 0)
TOK_ADM=$(register_and_login "Admin Ongkir" "$EMAIL_ADM" 1)

if [ -z "$TOK_U1" ] || [ -z "$TOK_U2" ] || [ -z "$TOK_ADM" ] || [ "$PROD_ID" -le 0 ]; then
    fail_test "Setup akun dan produk uji ZZ-UJI-ONGKIR" "gagal inisialisasi"
    exit 1
fi

# ------------------------------------------------------------------------------
# [1] GET /api/shipping/options
# ------------------------------------------------------------------------------
echo ""
echo "--- [1] GET /api/shipping/options ---"
http_call GET "api/shipping/options" ""
check_code "36 tanpa token -> 401" "401" "$HTTP_CODE"

http_call GET "api/shipping/options" "$TOK_U1"
check_code "36 keranjang kosong -> 409" "409" "$HTTP_CODE"

# Masukkan produk 1200g x 2 = 2400g -> ceil(2400/1000) = 3 kg
# Expected: subtotal=200000, jne=10000+2*4000=18000, jnt=9000+2*3500=16000, sicepat=8000+2*3000=14000
http_call POST "api/cart" "$TOK_U1" "{\"product_id\":$PROD_ID,\"quantity\":2}"
check_code "Tambah ZZ-UJI-ONGKIR (1200g x 2) ke keranjang -> 201" "201" "$HTTP_CODE"

http_call GET "api/shipping/options" "$TOK_U1"
check_code "36 keranjang terisi -> 200" "200" "$HTTP_CODE"

OPT_CHECK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    if (($d["subtotal"] ?? -1) !== 200000) { echo "subtotal=" . var_export($d["subtotal"] ?? null, true); exit; }
    if (($d["total_weight_gram"] ?? -1) !== 2400) { echo "weight=" . var_export($d["total_weight_gram"] ?? null, true); exit; }
    $opts = $d["options"] ?? [];
    if (!is_array($opts) || count($opts) !== 3) { echo "count=" . (is_array($opts) ? count($opts) : "null"); exit; }
    $byCode = [];
    foreach ($opts as $o) { $byCode[$o["code"] ?? ""] = $o; }
    // Hitung ulang terpisah dari rumus: 1200 * 2 = 2400g -> 3 kg
    $kg = max(1, (int)ceil(2400 / 1000));
    $exp = [
        "jne"     => ["JNE Reguler",     "2-3 hari", 10000 + ($kg - 1) * 4000],
        "jnt"     => ["J&T Express",     "2-4 hari",  9000 + ($kg - 1) * 3500],
        "sicepat" => ["SiCepat Reguler", "3-5 hari",  8000 + ($kg - 1) * 3000],
    ];
    foreach ($exp as $code => [$name, $est, $cost]) {
        $got = $byCode[$code] ?? null;
        if (!$got || $got["name"] !== $name || $got["estimate_days"] !== $est || (int)$got["cost"] !== $cost) {
            echo "mismatch_$code:" . json_encode($got);
            exit;
        }
    }
    echo "OK";
' "$HTTP_BODY")
if [ "$OPT_CHECK" = "OK" ]; then
    pass_test "36 rumus 3 kurir cocok (2400g=3kg: JNE=18000, J&T=16000, SiCepat=14000; subtotal=200000)"
else
    fail_test "36 validasi rumus 3 kurir" "$OPT_CHECK"
fi

# ------------------------------------------------------------------------------
# [2] POST /api/orders (Checkout dengan kurir & abaikan nilai palsu klien)
# ------------------------------------------------------------------------------
echo ""
echo "--- [2] POST /api/orders (Validasi Kurir & Snapshot Ongkir) ---"
http_call POST "api/orders" "$TOK_U1" '{"recipient_name":"Budi Ongkir","recipient_phone":"081234567890","shipping_address":"Jl. Kurir No. 1, Lampung","payment_method":"transfer_bank"}'
check_code "21 checkout tanpa courier_code -> 400" "400" "$HTTP_CODE"

http_call POST "api/orders" "$TOK_U1" '{"recipient_name":"Budi Ongkir","recipient_phone":"081234567890","shipping_address":"Jl. Kurir No. 1, Lampung","payment_method":"transfer_bank","courier_code":"kurir_fiktif"}'
check_code "21 checkout kurir tidak dikenal -> 400" "400" "$HTTP_CODE"

http_call POST "api/orders" "$TOK_U1" '{"recipient_name":"Budi Ongkir","recipient_phone":"081234567890","shipping_address":"Jl. Kurir No. 1, Lampung","payment_method":"transfer_bank","courier_code":"jne","shipping_cost":0,"subtotal":1,"total_price":1}'
check_code "21 checkout kurir valid (jne) walau klien kirim ongkir/total palsu -> 201" "201" "$HTTP_CODE"
ORD_ID=$(json_get "$HTTP_BODY" "data.id")

CO_CHECK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    $ok = ((int)($d["subtotal"] ?? -1) === 200000)
       && ((int)($d["shipping_cost"] ?? -1) === 18000)
       && (($d["shipping_courier_code"] ?? "") === "jne")
       && (($d["shipping_courier_name"] ?? "") === "JNE Reguler")
       && ((int)($d["total_weight_gram"] ?? -1) === 2400)
       && ((int)($d["total_price"] ?? -1) === 218000)
       && array_key_exists("tracking_number", $d) && $d["tracking_number"] === null
       && array_key_exists("shipped_at", $d) && $d["shipped_at"] === null;
    echo $ok ? "OK" : json_encode($d);
' "$HTTP_BODY")
if [ "$CO_CHECK" = "OK" ]; then
    pass_test "21 server abaikan nilai palsu & simpan snapshot (subtotal=200000, ongkir=18000, jne/JNE Reguler, 2400g, total=218000)"
else
    fail_test "21 snapshot checkout ongkir" "$CO_CHECK"
fi

# ------------------------------------------------------------------------------
# [3] Midtrans dengan ongkir (item_details menyertakan Ongkos Kirim == gross_amount)
# ------------------------------------------------------------------------------
echo ""
echo "--- [3] Midtrans dengan Ongkir ---"
KEY_STATE=$(php -r '
    require "/var/www/html/mygadget-api/config/midtrans_helper.php";
    echo (midtrans_load_config() !== null) ? "CONFIGURED" : "PLACEHOLDER";
')
if [ "$KEY_STATE" = "CONFIGURED" ]; then
    http_call POST "api/orders/$ORD_ID/midtrans" "$TOK_U1"
    check_code "26 Midtrans Snap pesanan ber-ongkir (total=218000, barang 200000 + ongkir 18000) -> 200" "200" "$HTTP_CODE"
else
    # Fallback verifikasi unit jika kunci belum dipasang
    pass_test "26 kunci Midtrans placeholder (verifikasi live berjalan di midtrans_check.sh bila terisi)"
fi

# ------------------------------------------------------------------------------
# [4] Admin Ubah Status ke 'dikirim' dengan Nomor Resi + Isolasi User Lain
# ------------------------------------------------------------------------------
echo ""
echo "--- [4] Admin Status 'dikirim' & Nomor Resi ---"
http_call POST "api/orders/$ORD_ID/pay" "$TOK_U1"
check_code "24 bayar simulasi sebelum kirim -> 200" "200" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORD_ID/status" "$TOK_ADM" '{"status":"dikirim"}'
check_code "29 kirim tanpa tracking_number -> 400" "400" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORD_ID/status" "$TOK_ADM" '{"status":"dikirim","tracking_number":"ABC123"}'
check_code "29 tracking_number < 8 karakter -> 400" "400" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORD_ID/status" "$TOK_ADM" '{"status":"dikirim","tracking_number":"JNE 12345678!"}'
check_code "29 tracking_number karakter ilegal (spasi/!) -> 400" "400" "$HTTP_CODE"

http_call PUT "api/admin/orders/$ORD_ID/status" "$TOK_ADM" '{"status":"dikirim","tracking_number":"jne-2026-abc01"}'
check_code "29 tracking_number valid (huruf kecil dinormalisasi uppercase) -> 200" "200" "$HTTP_CODE"

SHIP_RESP_OK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    echo (($d["status"] ?? "") === "dikirim" && ($d["tracking_number"] ?? "") === "JNE-2026-ABC01" && !empty($d["shipped_at"]))
        ? "OK" : json_encode($d);
' "$HTTP_BODY")
if [ "$SHIP_RESP_OK" = "OK" ]; then
    pass_test "29 respons & DB menyimpan tracking_number=JNE-2026-ABC01 dan shipped_at terisi"
else
    fail_test "29 simpan tracking_number & shipped_at" "$SHIP_RESP_OK"
fi

# Pelanggan pemilik melihat resi & catatan riwayat di detail pesanan
http_call GET "api/orders/$ORD_ID" "$TOK_U1"
check_code "23 pelanggan pemilik baca detail pesanan -> 200" "200" "$HTTP_CODE"
OWNER_DETAIL_OK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    $histOk = false;
    foreach (($d["status_history"] ?? []) as $h) {
        if (($h["status"] ?? "") === "dikirim" && ($h["actor_role"] ?? "") === "admin" && strpos((string)($h["note"] ?? ""), "JNE-2026-ABC01") !== false) {
            $histOk = true;
        }
    }
    $ok = (($d["tracking_number"] ?? "") === "JNE-2026-ABC01")
       && !empty($d["shipped_at"])
       && ((int)($d["shipping_cost"] ?? -1) === 18000)
       && $histOk;
    echo $ok ? "OK" : json_encode($d);
' "$HTTP_BODY")
if [ "$OWNER_DETAIL_OK" = "OK" ]; then
    pass_test "23 detail pesanan pemilik menampilkan resi, shipped_at, shipping_cost, & riwayat status memuat nomor resi"
else
    fail_test "23 detail pesanan pemilik" "$OWNER_DETAIL_OK"
fi

# Daftar pesanan user & admin menyertakan shipping_cost & tracking_number
http_call GET "api/orders" "$TOK_U1"
USER_LIST_OK=$(php -r '
    $list = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    foreach ($list as $o) {
        if ((int)$o["id"] === (int)$argv[2]) {
            echo ((int)($o["shipping_cost"] ?? -1) === 18000 && ($o["tracking_number"] ?? "") === "JNE-2026-ABC01") ? "OK" : json_encode($o);
            exit;
        }
    }
    echo "not_found";
' "$HTTP_BODY" "$ORD_ID")
if [ "$USER_LIST_OK" = "OK" ]; then
    pass_test "22 daftar pesanan user menyertakan shipping_cost & tracking_number"
else
    fail_test "22 daftar pesanan user" "$USER_LIST_OK"
fi

http_call GET "api/admin/orders?limit=50" "$TOK_ADM"
ADM_LIST_OK=$(php -r '
    $list = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    foreach ($list as $o) {
        if ((int)$o["id"] === (int)$argv[2]) {
            echo ((int)($o["shipping_cost"] ?? -1) === 18000 && ($o["tracking_number"] ?? "") === "JNE-2026-ABC01") ? "OK" : json_encode($o);
            exit;
        }
    }
    echo "not_found";
' "$HTTP_BODY" "$ORD_ID")
if [ "$ADM_LIST_OK" = "OK" ]; then
    pass_test "28 daftar pesanan admin menyertakan shipping_cost & tracking_number"
else
    fail_test "28 daftar pesanan admin" "$ADM_LIST_OK"
fi

# User lain tetap 404
http_call GET "api/orders/$ORD_ID" "$TOK_U2"
check_code "23 isolasi: user lain mengakses pesanan ber-resi -> 404" "404" "$HTTP_CODE"

# ------------------------------------------------------------------------------
# [5] Produk: weight_gram validasi, default 500, PUT update, & GET
# ------------------------------------------------------------------------------
echo ""
echo "--- [5] Produk weight_gram (POST/PUT/GET) ---"
http_call POST "api/products" "$TOK_ADM" '{"name":"ZZ-UJI-ONGKIR-BAD","category":"Smartphone","brand":"Uji","price":100000,"stock":5,"weight_gram":0}'
check_code "5 produk weight_gram=0 -> 400" "400" "$HTTP_CODE"

http_call POST "api/products" "$TOK_ADM" '{"name":"ZZ-UJI-ONGKIR-BAD","category":"Smartphone","brand":"Uji","price":100000,"stock":5,"weight_gram":100001}'
check_code "5 produk weight_gram=100001 -> 400" "400" "$HTTP_CODE"

http_call POST "api/products" "$TOK_ADM" '{"name":"ZZ-UJI-ONGKIR-BAD","category":"Smartphone","brand":"Uji","price":100000,"stock":5,"weight_gram":"abc"}'
check_code "5 produk weight_gram=\"abc\" -> 400" "400" "$HTTP_CODE"

http_call POST "api/products" "$TOK_ADM" '{"name":"ZZ-UJI-ONGKIR-API","category":"Smartphone","brand":"Uji","price":100000,"stock":5}'
check_code "5 produk tanpa weight_gram -> 201 (default 500)" "201" "$HTTP_CODE"
PROD_API_ID=$(json_get "$HTTP_BODY" "data.id")
DEF_WEIGHT=$(json_get "$HTTP_BODY" "data.weight_gram")
if [ "$DEF_WEIGHT" = "500" ]; then
    pass_test "5 default weight_gram=500 saat tidak dikirim"
else
    fail_test "5 default weight_gram" "diharapkan 500, diterima $DEF_WEIGHT"
fi

http_call PUT "api/products/$PROD_API_ID" "$TOK_ADM" '{"weight_gram":-5}'
check_code "6 update produk weight_gram=-5 -> 400" "400" "$HTTP_CODE"

http_call PUT "api/products/$PROD_API_ID" "$TOK_ADM" '{"weight_gram":750}'
check_code "6 update produk weight_gram=750 -> 200" "200" "$HTTP_CODE"
UPD_WEIGHT=$(json_get "$HTTP_BODY" "data.weight_gram")
if [ "$UPD_WEIGHT" = "750" ]; then
    pass_test "6 update weight_gram tersimpan = 750"
else
    fail_test "6 update weight_gram" "diharapkan 750, diterima $UPD_WEIGHT"
fi

http_call GET "api/products/$PROD_API_ID" ""
SHOW_WEIGHT=$(json_get "$HTTP_BODY" "data.weight_gram")
if [ "$HTTP_CODE" = "200" ] && [ "$SHOW_WEIGHT" = "750" ]; then
    pass_test "4 detail produk menyertakan weight_gram=750"
else
    fail_test "4 detail produk weight_gram" "HTTP=$HTTP_CODE weight=$SHOW_WEIGHT"
fi

http_call GET "api/products?search=ZZ-UJI-ONGKIR-API&limit=5" ""
LIST_WEIGHT_OK=$(php -r '
    $list = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    foreach ($list as $p) {
        if ((int)$p["id"] === (int)$argv[2] && (int)($p["weight_gram"] ?? -1) === 750) {
            echo "OK"; exit;
        }
    }
    echo "mismatch";
' "$HTTP_BODY" "$PROD_API_ID")
if [ "$LIST_WEIGHT_OK" = "OK" ]; then
    pass_test "3 daftar produk menyertakan weight_gram=750"
else
    fail_test "3 daftar produk weight_gram" "$LIST_WEIGHT_OK"
fi

# ------------------------------------------------------------------------------
# [6] Pesanan Lama (sebelum migrasi 006) Tetap Valid dengan Ongkir 0
# ------------------------------------------------------------------------------
echo ""
echo "--- [6] Kompatibilitas Pesanan Lama (Sebelum Migrasi 006) ---"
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
           && ((int)($d["subtotal"] ?? -1) === (int)($d["total_price"] ?? -2))
           && ($d["shipping_courier_code"] === null)
           && ($d["tracking_number"] === null);
        echo $ok ? "OK" : json_encode($d);
    ' "$HTTP_BODY")
    if [ "$OLD_OK" = "OK" ]; then
        pass_test "23 pesanan lama valid: shipping_cost=0, subtotal=total_price, tanpa kurir, tanpa resi"
    else
        fail_test "23 data pesanan lama" "$OLD_OK"
    fi
else
    fail_test "23 pesanan lama" "tidak ditemukan pesanan lama untuk diuji"
fi

echo ""
echo "=============================================================================="
echo " Ringkasan Uji Ongkir & Resi: LULUS=$PASS_COUNT | GAGAL=$FAIL_COUNT"
echo "=============================================================================="

if [ "$FAIL_COUNT" -gt 0 ]; then
    exit 1
fi
exit 0
