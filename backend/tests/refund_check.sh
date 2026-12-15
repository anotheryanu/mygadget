#!/usr/bin/env bash
# ==============================================================================
# MyGadget — Skrip Uji Fitur Refund per Produk (Endpoint 37-42, Revisi 3)
#
# Cara pakai:
#   ./tests/refund_check.sh [BASE_URL]
#   Default BASE_URL: http://127.0.0.1/mygadget-api
#
# Keamanan data:
# - Hanya memakai akun uji-refund-*@example.com dan 3 produk ZZ-UJI-REFUND-A/B/C.
# - Menghapus produk uji sebelum akun uji, serta menghapus semua foto bukti uji
#   di uploads/refunds/ pada trap EXIT. Stok produk asli tidak disentuh.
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

EMAIL_U1="uji-refund-u1@example.com"
EMAIL_U2="uji-refund-u2@example.com"
EMAIL_ADM="uji-refund-adm@example.com"
TEST_PASS="UjiRef_$(head -c 10 /dev/urandom | od -An -tx1 | tr -d ' \n')"
TOK_U1=""
TOK_U2=""
TOK_ADM=""
PROD_A_ID=0
PROD_B_ID=0
PROD_C_ID=0

TMP_DIR=$(mktemp -d)
declare -a UPLOADED_EVIDENCE_PATHS=()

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
    # 1. Hapus foto bukti uji yang diunggah ke uploads/refunds/
    for rel in "${UPLOADED_EVIDENCE_PATHS[@]:-}"; do
        if [ -n "$rel" ] && [[ "$rel" == uploads/refunds/* ]]; then
            rm -f "${LIVE_DIR}/${rel}" 2>/dev/null || true
        fi
    done

    # 2. Hapus produk uji LEBIH DULU sebelum akun uji
    php -r '
        require "/var/www/html/mygadget-api/config/database.php";
        $conn->query("DELETE FROM products WHERE name IN ('\''ZZ-UJI-REFUND-A'\'', '\''ZZ-UJI-REFUND-B'\'', '\''ZZ-UJI-REFUND-C'\'')");
        $su = $conn->prepare("DELETE FROM users WHERE email IN (?, ?, ?)");
        $su->bind_param("sss", $argv[1], $argv[2], $argv[3]);
        $su->execute();
        $su->close();
    ' "$EMAIL_U1" "$EMAIL_U2" "$EMAIL_ADM" >/dev/null 2>&1 || true

    rm -rf "$TMP_DIR" 2>/dev/null || true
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

http_upload() {
    local path="$1"
    local token="${2:-}"
    local file_path="$3"
    local url="${BASE_URL}/${path#/}"
    local tmp
    tmp=$(mktemp)

    local code
    if [ -n "$token" ]; then
        code=$(curl -sS -o "$tmp" -w '%{http_code}' -X POST \
            -H "Accept: application/json" \
            -K <(printf 'header = "Authorization: Bearer %s"\n' "$token") \
            -F "image=@${file_path}" "$url")
    else
        code=$(curl -sS -o "$tmp" -w '%{http_code}' -X POST \
            -H "Accept: application/json" \
            -F "image=@${file_path}" "$url")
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
echo " MyGadget — Uji Fitur Refund per Produk (Endpoint 37-42, Revisi 3)"
echo " Target API: $BASE_URL"
echo "=============================================================================="

# Siapkan 3 file uji sementara (PNG 1x1 valid, file teks, dan file > 2 MB)
VALID_PNG="${TMP_DIR}/bukti_valid.png"
NOT_IMG="${TMP_DIR}/bukan_gambar.txt"
BIG_FILE="${TMP_DIR}/terlalu_besar.png"
php -r '
    // PNG 1x1 valid
    $png = base64_decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");
    file_put_contents($argv[1], $png);
    file_put_contents($argv[2], "ini bukan file gambar");
    file_put_contents($argv[3], $png . str_repeat("\0", 2200000));
' "$VALID_PNG" "$NOT_IMG" "$BIG_FILE"

# Setup 3 produk uji (A=100k, B=200k, C=300k; masing-masing stok=10, berat=500g) & 3 akun uji
PROD_IDS=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $conn->query("DELETE FROM products WHERE name IN ('\''ZZ-UJI-REFUND-A'\'', '\''ZZ-UJI-REFUND-B'\'', '\''ZZ-UJI-REFUND-C'\'')");
    $su = $conn->prepare("DELETE FROM users WHERE email IN (?, ?, ?)");
    $su->bind_param("sss", $argv[1], $argv[2], $argv[3]);
    $su->execute();
    $su->close();

    $ids = [];
    $defs = [
        ["ZZ-UJI-REFUND-A", 100000, 10, 500],
        ["ZZ-UJI-REFUND-B", 200000, 10, 500],
        ["ZZ-UJI-REFUND-C", 300000, 10, 500],
    ];
    foreach ($defs as [$name, $price, $stock, $weight]) {
        $s = $conn->prepare("INSERT INTO products (name, brand, category, price, stock, weight_gram, description, image_url, specifications) VALUES (?, '\''UjiBrand'\'', '\''Smartphone'\'', ?, ?, ?, '\''Produk uji refund'\'', '\'''\'', '\''{}'\'')");
        $s->bind_param("siii", $name, $price, $stock, $weight);
        $s->execute();
        $ids[] = $conn->insert_id;
        $s->close();
    }
    echo implode(" ", $ids);
' "$EMAIL_U1" "$EMAIL_U2" "$EMAIL_ADM")
read -r PROD_A_ID PROD_B_ID PROD_C_ID <<< "$PROD_IDS"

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

TOK_U1=$(register_and_login "Pelanggan Refund 1" "$EMAIL_U1" 0)
TOK_U2=$(register_and_login "Pelanggan Refund 2" "$EMAIL_U2" 0)
TOK_ADM=$(register_and_login "Admin Refund" "$EMAIL_ADM" 1)

U1_ID=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $s = $conn->prepare("SELECT id FROM users WHERE email = ? LIMIT 1");
    $s->bind_param("s", $argv[1]); $s->execute();
    echo (int)($s->get_result()->fetch_assoc()["id"] ?? 0);
' "$EMAIL_U1")

if [ -z "$TOK_U1" ] || [ -z "$TOK_U2" ] || [ -z "$TOK_ADM" ] || [ "${PROD_A_ID:-0}" -le 0 ]; then
    fail_test "Setup akun & 3 produk uji refund" "gagal inisialisasi"
    exit 1
fi

# Buat Pesanan Utama (A x2, B x1, C x1) -> berat 2000g (2 kg), JNE = 14000, subtotal = 700000, total = 714000
http_call POST "api/cart" "$TOK_U1" "{\"product_id\":$PROD_A_ID,\"quantity\":2}"
http_call POST "api/cart" "$TOK_U1" "{\"product_id\":$PROD_B_ID,\"quantity\":1}"
http_call POST "api/cart" "$TOK_U1" "{\"product_id\":$PROD_C_ID,\"quantity\":1}"
http_call POST "api/orders" "$TOK_U1" '{"recipient_name":"Budi Refund","recipient_phone":"081234567890","shipping_address":"Jl. Refund No. 1, Lampung","payment_method":"transfer_bank","courier_code":"jne"}'
ORD_MAIN=$(json_get "$HTTP_BODY" "data.id")

# Bawa ORD_MAIN sampai status 'selesai' lewat alur nyata
http_call POST "api/orders/$ORD_MAIN/pay" "$TOK_U1"
http_call PUT "api/admin/orders/$ORD_MAIN/status" "$TOK_ADM" '{"status":"dikirim","tracking_number":"JNE-REFUND-001"}'
http_call POST "api/orders/$ORD_MAIN/complete" "$TOK_U1"

# Ambil order_item_id untuk A, B, C dari detail ORD_MAIN
http_call GET "api/orders/$ORD_MAIN" "$TOK_U1"
ITEM_IDS=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    $map = [];
    foreach (($d["items"] ?? []) as $it) {
        $map[$it["product_name"]] = (int)$it["id"];
    }
    echo ($map["ZZ-UJI-REFUND-A"] ?? 0) . " " . ($map["ZZ-UJI-REFUND-B"] ?? 0) . " " . ($map["ZZ-UJI-REFUND-C"] ?? 0);
' "$HTTP_BODY")
read -r OI_A OI_B OI_C <<< "$ITEM_IDS"

# Buat Pesanan #2 (ORD_WAIT: masih menunggu_pembayaran) & ambil 1 item_id-nya
http_call POST "api/cart" "$TOK_U1" "{\"product_id\":$PROD_A_ID,\"quantity\":1}"
http_call POST "api/orders" "$TOK_U1" '{"recipient_name":"Budi Wait","recipient_phone":"081234567890","shipping_address":"Jl. Refund No. 2, Lampung","payment_method":"transfer_bank","courier_code":"jne"}'
ORD_WAIT=$(json_get "$HTTP_BODY" "data.id")
OI_OTHER=$(json_get "$HTTP_BODY" "data.items.0.id")

# Buat Pesanan #3 (ORD_EXPIRED: selesai lalu waktu selesai dimundurkan 8 hari via SQL)
http_call POST "api/cart" "$TOK_U1" "{\"product_id\":$PROD_A_ID,\"quantity\":1}"
http_call POST "api/orders" "$TOK_U1" '{"recipient_name":"Budi Lama","recipient_phone":"081234567890","shipping_address":"Jl. Refund No. 3, Lampung","payment_method":"transfer_bank","courier_code":"jne"}'
ORD_EXPIRED=$(json_get "$HTTP_BODY" "data.id")
OI_EXP=$(json_get "$HTTP_BODY" "data.items.0.id")
http_call POST "api/orders/$ORD_EXPIRED/pay" "$TOK_U1"
http_call PUT "api/admin/orders/$ORD_EXPIRED/status" "$TOK_ADM" '{"status":"dikirim","tracking_number":"JNE-REFUND-003"}'
http_call POST "api/orders/$ORD_EXPIRED/complete" "$TOK_U1"

# Catat stok produk uji SEBELUM refund disetujui (harus tidak berubah setelah refund disetujui!)
STOCK_BEFORE_REFUND=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $r = $conn->query("SELECT id, stock FROM products WHERE id IN (" . (int)$argv[1] . "," . (int)$argv[2] . "," . (int)$argv[3] . ") ORDER BY id ASC");
    $out = [];
    while ($row = $r->fetch_assoc()) $out[] = $row["id"] . ":" . $row["stock"];
    echo implode(",", $out);
' "$PROD_A_ID" "$PROD_B_ID" "$PROD_C_ID")

# ------------------------------------------------------------------------------
# [1] POST /api/refunds/evidence (Unggah Bukti Foto)
# ------------------------------------------------------------------------------
echo ""
echo "--- [1] POST /api/refunds/evidence ---"
http_upload "api/refunds/evidence" "" "$VALID_PNG"
check_code "37 unggah bukti tanpa token -> 401" "401" "$HTTP_CODE"

http_upload "api/refunds/evidence" "$TOK_U1" "$NOT_IMG"
check_code "37 unggah bukan gambar (.txt) -> 400" "400" "$HTTP_CODE"

http_upload "api/refunds/evidence" "$TOK_U1" "$BIG_FILE"
check_code "37 unggah file > 2 MB -> 400" "400" "$HTTP_CODE"

http_upload "api/refunds/evidence" "$TOK_U1" "$VALID_PNG"
check_code "37 unggah gambar PNG valid (U1) -> 200" "200" "$HTTP_CODE"
EV_U1=$(json_get "$HTTP_BODY" "data.evidence_url")
EV_U1_URL=$(json_get "$HTTP_BODY" "data.url")
[ -n "$EV_U1" ] && UPLOADED_EVIDENCE_PATHS+=("$EV_U1")

if [[ "$EV_U1" =~ ^uploads/refunds/u${U1_ID}-[a-f0-9]{16,}\.png$ ]] && [[ "$EV_U1_URL" == http*/* ]]; then
    pass_test "37 evidence_url berpola u${U1_ID}-<hex>.png & url absolut terisi"
else
    fail_test "37 format evidence_url" "evidence_url=$EV_U1 url=$EV_U1_URL"
fi

# Unggah bukti oleh U2 untuk uji penolakan evidence_url milik user lain
http_upload "api/refunds/evidence" "$TOK_U2" "$VALID_PNG"
EV_U2=$(json_get "$HTTP_BODY" "data.evidence_url")
[ -n "$EV_U2" ] && UPLOADED_EVIDENCE_PATHS+=("$EV_U2")

# ------------------------------------------------------------------------------
# [2] Validasi & Guard POST /api/orders/{id}/refunds
# ------------------------------------------------------------------------------
echo ""
echo "--- [2] Validasi & Guard POST /api/orders/{id}/refunds ---"
http_call POST "api/orders/$ORD_MAIN/refunds" "" "{}"
check_code "38 tanpa token -> 401" "401" "$HTTP_CODE"

http_call POST "api/orders/$ORD_WAIT/refunds" "$TOK_U1" "{\"reason\":\"cacat_produk\",\"description\":\"Layar produk cacat saat diterima pelanggan\",\"evidence_url\":\"$EV_U1\",\"items\":[{\"order_item_id\":$OI_OTHER,\"quantity\":1}]}"
check_code "38 pesanan belum selesai -> 409" "409" "$HTTP_CODE"

http_call POST "api/orders/$ORD_MAIN/refunds" "$TOK_U2" "{\"reason\":\"cacat_produk\",\"description\":\"Mencoba mengajukan refund pesanan orang lain\",\"evidence_url\":\"$EV_U2\",\"items\":[{\"order_item_id\":$OI_A,\"quantity\":1}]}"
check_code "38 pesanan milik user lain -> 404" "404" "$HTTP_CODE"

http_call POST "api/orders/$ORD_MAIN/refunds" "$TOK_U1" "{\"reason\":\"cacat_produk\",\"description\":\"Deskripsi kendala cukup panjang untuk tes\",\"evidence_url\":\"$EV_U1\",\"items\":[]}"
check_code "38 items kosong -> 400" "400" "$HTTP_CODE"

http_call POST "api/orders/$ORD_MAIN/refunds" "$TOK_U1" "{\"reason\":\"cacat_produk\",\"description\":\"Deskripsi kendala cukup panjang untuk tes\",\"evidence_url\":\"$EV_U1\",\"items\":[{\"order_item_id\":$OI_OTHER,\"quantity\":1}]}"
check_code "38 item bukan bagian pesanan ini -> 400" "400" "$HTTP_CODE"

http_call POST "api/orders/$ORD_MAIN/refunds" "$TOK_U1" "{\"reason\":\"cacat_produk\",\"description\":\"Deskripsi kendala cukup panjang untuk tes\",\"evidence_url\":\"$EV_U1\",\"items\":[{\"order_item_id\":$OI_A,\"quantity\":1},{\"order_item_id\":$OI_A,\"quantity\":1}]}"
check_code "38 order_item_id ganda -> 400" "400" "$HTTP_CODE"

http_call POST "api/orders/$ORD_MAIN/refunds" "$TOK_U1" "{\"reason\":\"cacat_produk\",\"description\":\"Deskripsi kendala cukup panjang untuk tes\",\"evidence_url\":\"$EV_U1\",\"items\":[{\"order_item_id\":$OI_A,\"quantity\":0}]}"
check_code "38 quantity=0 -> 400" "400" "$HTTP_CODE"

http_call POST "api/orders/$ORD_MAIN/refunds" "$TOK_U1" "{\"reason\":\"cacat_produk\",\"description\":\"Deskripsi kendala cukup panjang untuk tes\",\"evidence_url\":\"$EV_U1\",\"items\":[{\"order_item_id\":$OI_A,\"quantity\":3}]}"
check_code "38 quantity melebihi sisa dipesan -> 409" "409" "$HTTP_CODE"

http_call POST "api/orders/$ORD_MAIN/refunds" "$TOK_U1" "{\"reason\":\"alasan_ngawur\",\"description\":\"Deskripsi kendala cukup panjang untuk tes\",\"evidence_url\":\"$EV_U1\",\"items\":[{\"order_item_id\":$OI_A,\"quantity\":1}]}"
check_code "38 reason salah -> 400" "400" "$HTTP_CODE"

http_call POST "api/orders/$ORD_MAIN/refunds" "$TOK_U1" "{\"reason\":\"cacat_produk\",\"description\":\"pendek\",\"evidence_url\":\"$EV_U1\",\"items\":[{\"order_item_id\":$OI_A,\"quantity\":1}]}"
check_code "38 deskripsi terlalu pendek (< 10 karakter) -> 400" "400" "$HTTP_CODE"

http_call POST "api/orders/$ORD_MAIN/refunds" "$TOK_U1" "{\"reason\":\"cacat_produk\",\"description\":\"Deskripsi kendala cukup panjang untuk tes\",\"evidence_url\":\"uploads/refunds/u${U1_ID}-0000000000000000.png\",\"items\":[{\"order_item_id\":$OI_A,\"quantity\":1}]}"
check_code "38 evidence_url palsu (file tidak ada) -> 400" "400" "$HTTP_CODE"

http_call POST "api/orders/$ORD_MAIN/refunds" "$TOK_U1" "{\"reason\":\"cacat_produk\",\"description\":\"Deskripsi kendala cukup panjang untuk tes\",\"evidence_url\":\"$EV_U2\",\"items\":[{\"order_item_id\":$OI_A,\"quantity\":1}]}"
check_code "38 evidence_url milik user lain -> 400" "400" "$HTTP_CODE"

# ------------------------------------------------------------------------------
# [3] Refund Sebagian (A x1), Daftar/Detail, & Proteksi Pending Ganda
# ------------------------------------------------------------------------------
echo ""
echo "--- [3] Refund Sebagian (A x1), Daftar, Detail, & Pending Guard ---"
http_call POST "api/orders/$ORD_MAIN/refunds" "$TOK_U1" "{\"reason\":\"cacat_produk\",\"description\":\"Unit pertama produk A layarnya bergaris sejak dibuka\",\"evidence_url\":\"$EV_U1\",\"items\":[{\"order_item_id\":$OI_A,\"quantity\":1}]}"
check_code "38 ajukan refund sebagian (A x1) -> 201" "201" "$HTTP_CODE"
REF_1_ID=$(json_get "$HTTP_BODY" "data.id")
REF_1_CODE=$(json_get "$HTTP_BODY" "data.refund_code")

PARTIAL_OK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    $ok = (($d["status"] ?? "") === "diajukan")
       && ((int)($d["items_amount"] ?? -1) === 100000)
       && ((int)($d["shipping_refund"] ?? -1) === 0)
       && ((int)($d["total_refund"] ?? -1) === 100000)
       && preg_match("/^RF-[0-9]{8}-[A-Z0-9]{6}$/", (string)($d["refund_code"] ?? ""));
    echo $ok ? "OK" : json_encode($d);
' "$HTTP_BODY")
if [ "$PARTIAL_OK" = "OK" ]; then
    pass_test "38 refund sebagian benar (items_amount=100000, shipping_refund=0, total_refund=100000, status=diajukan)"
else
    fail_test "38 nilai refund sebagian" "$PARTIAL_OK"
fi

http_call POST "api/orders/$ORD_MAIN/refunds" "$TOK_U1" "{\"reason\":\"cacat_produk\",\"description\":\"Mencoba ajukan refund kedua saat masih diajukan\",\"evidence_url\":\"$EV_U1\",\"items\":[{\"order_item_id\":$OI_B,\"quantity\":1}]}"
check_code "38 pengajuan kedua saat masih berstatus diajukan -> 409" "409" "$HTTP_CODE"

http_call GET "api/refunds" "$TOK_U1"
U1_LIST_OK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true);
    $list = $d["data"] ?? [];
    $ok = count($list) === 1
       && ($list[0]["refund_code"] ?? "") === $argv[2]
       && ($list[0]["preview"]["product_name"] ?? "") === "ZZ-UJI-REFUND-A"
       && (int)($list[0]["preview"]["items_count"] ?? 0) === 1;
    echo $ok ? "OK" : json_encode($d);
' "$HTTP_BODY" "$REF_1_CODE")
if [ "$HTTP_CODE" = "200" ] && [ "$U1_LIST_OK" = "OK" ]; then
    pass_test "39 GET /api/refunds U1 menampilkan miliknya beserta preview"
else
    fail_test "39 GET /api/refunds U1" "HTTP=$HTTP_CODE detail=$U1_LIST_OK"
fi

http_call GET "api/refunds" "$TOK_U2"
U2_TOTAL=$(json_get "$HTTP_BODY" "meta.total")
if [ "$HTTP_CODE" = "200" ] && [ "$U2_TOTAL" = "0" ]; then
    pass_test "39 isolasi daftar: U2 hanya melihat miliknya (total=0)"
else
    fail_test "39 isolasi daftar U2" "HTTP=$HTTP_CODE total=$U2_TOTAL"
fi

http_call GET "api/refunds/$REF_1_ID" "$TOK_U2"
check_code "40 isolasi detail: user lain akses refund U1 -> 404" "404" "$HTTP_CODE"

http_call GET "api/refunds/$REF_1_ID" "$TOK_ADM"
check_code "40 admin boleh melihat detail refund -> 200" "200" "$HTTP_CODE"

http_call GET "api/admin/refunds" "$TOK_U1"
check_code "41 GET /api/admin/refunds non-admin -> 403" "403" "$HTTP_CODE"

http_call GET "api/admin/refunds?status=diajukan&search=$REF_1_CODE" "$TOK_ADM"
ADM_SEARCH_OK=$(php -r '
    $list = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    echo (count($list) === 1 && ($list[0]["refund_code"] ?? "") === $argv[2]) ? "OK" : json_encode($list);
' "$HTTP_BODY" "$REF_1_CODE")
if [ "$HTTP_CODE" = "200" ] && [ "$ADM_SEARCH_OK" = "OK" ]; then
    pass_test "41 GET /api/admin/refunds filter status & pencarian kode refund cocok"
else
    fail_test "41 GET /api/admin/refunds filter/search" "HTTP=$HTTP_CODE detail=$ADM_SEARCH_OK"
fi

# ------------------------------------------------------------------------------
# [4] Admin Tolak, Pengajuan Ulang (Sisa Pulih), & Admin Setuju
# ------------------------------------------------------------------------------
echo ""
echo "--- [4] Admin Tolak -> Ajukan Ulang -> Admin Setuju ---"
http_call PUT "api/admin/refunds/$REF_1_ID" "$TOK_U1" '{"action":"setuju"}'
check_code "42 PUT /api/admin/refunds/{id} non-admin -> 403" "403" "$HTTP_CODE"

http_call PUT "api/admin/refunds/$REF_1_ID" "$TOK_ADM" '{"action":"tolak","admin_note":""}'
check_code "42 tolak tanpa catatan -> 400" "400" "$HTTP_CODE"

http_call PUT "api/admin/refunds/$REF_1_ID" "$TOK_ADM" '{"action":"tolak","admin_note":"Foto bukti kurang jelas, mohon unggah ulang"}'
check_code "42 tolak dengan catatan valid -> 200" "200" "$HTTP_CODE"
REJ_ST=$(json_get "$HTTP_BODY" "data.status")
if [ "$REJ_ST" = "ditolak" ]; then
    pass_test "42 status berubah menjadi ditolak"
else
    fail_test "42 status ditolak" "diterima=$REJ_ST"
fi

# Setelah ditolak, sisa pulih -> pelanggan bisa mengajukan lagi untuk A x1
http_call POST "api/orders/$ORD_MAIN/refunds" "$TOK_U1" "{\"reason\":\"cacat_produk\",\"description\":\"Pengajuan ulang setelah foto bukti diperjelas\",\"evidence_url\":\"$EV_U1\",\"items\":[{\"order_item_id\":$OI_A,\"quantity\":1}]}"
check_code "38 ajukan ulang item sama setelah ditolak (sisa pulih) -> 201" "201" "$HTTP_CODE"
REF_2_ID=$(json_get "$HTTP_BODY" "data.id")

http_call PUT "api/admin/refunds/$REF_2_ID" "$TOK_ADM" '{"action":"setuju","admin_note":"Disetujui, dana dikembalikan"}'
check_code "42 admin setuju refund A x1 -> 200" "200" "$HTTP_CODE"
APP_OK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    echo (($d["status"] ?? "") === "disetujui" && !empty($d["processed_by"]) && !empty($d["processed_at"])) ? "OK" : json_encode($d);
' "$HTTP_BODY")
if [ "$APP_OK" = "OK" ]; then
    pass_test "42 status=disetujui, processed_by & processed_at terisi"
else
    fail_test "42 verifikasi disetujui" "$APP_OK"
fi

http_call PUT "api/admin/refunds/$REF_2_ID" "$TOK_ADM" '{"action":"setuju"}'
check_code "42 setuju ulang pada refund sudah diproses -> 409" "409" "$HTTP_CODE"

# ------------------------------------------------------------------------------
# [5] Akuntansi Jumlah, Pengembalian Ongkir Kumulatif, & Detail Pesanan
# ------------------------------------------------------------------------------
echo ""
echo "--- [5] Akuntansi Jumlah & Ongkir Kumulatif ---"
http_call POST "api/orders/$ORD_MAIN/refunds" "$TOK_U1" "{\"reason\":\"cacat_produk\",\"description\":\"Mencoba ajukan A x2 padahal sisa tinggal 1\",\"evidence_url\":\"$EV_U1\",\"items\":[{\"order_item_id\":$OI_A,\"quantity\":2}]}"
check_code "38 ajukan A x2 setelah A x1 disetujui -> 409" "409" "$HTTP_CODE"

# Ajukan seluruh sisa: A x1 (100k) + B x1 (200k) + C x1 (300k) = 600000 + ongkir 14000 = 614000
http_call POST "api/orders/$ORD_MAIN/refunds" "$TOK_U1" "{\"reason\":\"rusak_pengiriman\",\"description\":\"Seluruh sisa produk pada paket juga mengalami kerusakan\",\"evidence_url\":\"$EV_U1\",\"items\":[{\"order_item_id\":$OI_A,\"quantity\":1},{\"order_item_id\":$OI_B,\"quantity\":1},{\"order_item_id\":$OI_C,\"quantity\":1}]}"
check_code "38 ajukan seluruh sisa (A x1, B x1, C x1) -> 201" "201" "$HTTP_CODE"
REF_3_ID=$(json_get "$HTTP_BODY" "data.id")

FULL_REF_OK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    $ok = ((int)($d["items_amount"] ?? -1) === 600000)
       && ((int)($d["shipping_refund"] ?? -1) === 14000)
       && ((int)($d["total_refund"] ?? -1) === 614000);
    echo $ok ? "OK" : json_encode($d);
' "$HTTP_BODY")
if [ "$FULL_REF_OK" = "OK" ]; then
    pass_test "38 refund penuh kumulatif mengembalikan ongkir (items=600000, shipping_refund=14000, total=614000)"
else
    fail_test "38 kalkulasi refund penuh kumulatif" "$FULL_REF_OK"
fi

http_call PUT "api/admin/refunds/$REF_3_ID" "$TOK_ADM" '{"action":"setuju"}'
check_code "42 admin setuju refund sisa penuh -> 200" "200" "$HTTP_CODE"

http_call GET "api/orders/$ORD_MAIN" "$TOK_U1"
ORD_AFTER_OK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
    $ri = $d["refund_info"] ?? [];
    $itemsOk = true;
    foreach (($d["items"] ?? []) as $it) {
        if ((int)$it["refunded_qty"] !== (int)$it["quantity"] || (int)$it["pending_qty"] !== 0 || (int)$it["refundable_qty"] !== 0) {
            $itemsOk = false;
        }
    }
    $ok = ($d["status"] === "selesai")
       && $itemsOk
       && ($ri["refundable"] === false)
       && ($ri["has_pending"] === false)
       && ((int)($ri["total_refunded"] ?? -1) === 714000);
    echo $ok ? "OK" : json_encode($d);
' "$HTTP_BODY")
if [ "$HTTP_CODE" = "200" ] && [ "$ORD_AFTER_OK" = "OK" ]; then
    pass_test "23 detail pesanan: status tetap selesai, refunded_qty penuh, refundable=false, total_refunded=714000"
else
    fail_test "23 detail pesanan setelah refund penuh" "$ORD_AFTER_OK"
fi

# ------------------------------------------------------------------------------
# [6] Batas 7 Hari, Stok Tidak Berubah, & Pesanan Lama
# ------------------------------------------------------------------------------
echo ""
echo "--- [6] Batas 7 Hari, Stok Tetap, & Pesanan Lama ---"
php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $oid = (int)$argv[1];
    $conn->query("UPDATE order_status_history SET created_at = DATE_SUB(NOW(), INTERVAL 8 DAY) WHERE order_id = $oid AND status = '\''selesai'\''");
' "$ORD_EXPIRED"

http_call POST "api/orders/$ORD_EXPIRED/refunds" "$TOK_U1" "{\"reason\":\"cacat_produk\",\"description\":\"Mencoba mengajukan refund setelah lewat 7 hari\",\"evidence_url\":\"$EV_U1\",\"items\":[{\"order_item_id\":$OI_EXP,\"quantity\":1}]}"
check_code "38 pesanan selesai 8 hari lalu (> 7 hari) -> 409" "409" "$HTTP_CODE"

STOCK_AFTER_REFUND=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $r = $conn->query("SELECT id, stock FROM products WHERE id IN (" . (int)$argv[1] . "," . (int)$argv[2] . "," . (int)$argv[3] . ") ORDER BY id ASC");
    $out = [];
    while ($row = $r->fetch_assoc()) $out[] = $row["id"] . ":" . $row["stock"];
    echo implode(",", $out);
' "$PROD_A_ID" "$PROD_B_ID" "$PROD_C_ID")
if [ "$STOCK_BEFORE_REFUND" = "$STOCK_AFTER_REFUND" ]; then
    pass_test "Stok produk uji tidak berubah setelah refund disetujui ($STOCK_AFTER_REFUND)"
else
    fail_test "Stok produk uji setelah refund" "sebelum=$STOCK_BEFORE_REFUND sesudah=$STOCK_AFTER_REFUND"
fi

OLD_ORDER_ID=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $r = $conn->query("SELECT id FROM orders WHERE shipping_courier_code IS NULL ORDER BY id ASC LIMIT 1")->fetch_assoc();
    echo $r ? (int)$r["id"] : 0;
')
if [ "$OLD_ORDER_ID" -gt 0 ]; then
    http_call GET "api/orders/$OLD_ORDER_ID" "$TOK_ADM"
    OLD_OK=$(php -r '
        $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true)["data"] ?? [];
        $ok = isset($d["refund_info"]) && array_key_exists("refundable", $d["refund_info"]) && array_key_exists("total_refunded", $d["refund_info"]);
        echo $ok ? "OK" : json_encode($d);
    ' "$HTTP_BODY")
    if [ "$HTTP_CODE" = "200" ] && [ "$OLD_OK" = "OK" ]; then
        pass_test "23 pesanan lama (id=$OLD_ORDER_ID) tetap terbuka valid beserta refund_info"
    else
        fail_test "23 pesanan lama" "HTTP=$HTTP_CODE detail=$OLD_OK"
    fi
else
    fail_test "23 pesanan lama" "tidak ada pesanan lama untuk diuji"
fi

echo ""
echo "=============================================================================="
echo " Ringkasan Uji Refund: LULUS=$PASS_COUNT | GAGAL=$FAIL_COUNT"
echo "=============================================================================="

if [ "$FAIL_COUNT" -gt 0 ]; then
    exit 1
fi
exit 0
