#!/usr/bin/env bash
# ==============================================================================
# MyGadget — Skrip Uji Ulasan & Rating Produk (Endpoint 31-34, Tahap 10)
#
# Cara pakai:
#   ./tests/reviews_check.sh [BASE_URL]
#   Default BASE_URL: http://127.0.0.1/mygadget-api
#
# Keamanan data: hanya memakai data uji sementara (uji-rev-* & ZZ-UJI-ORDER*)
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

EMAIL_U1="uji-rev-u1@example.com"
EMAIL_U2="uji-rev-u2@example.com"
EMAIL_U3="uji-rev-u3@example.com"
EMAIL_ADM="uji-rev-adm@example.com"
TEST_PASS="UjiRev_$(head -c 10 /dev/urandom | od -An -tx1 | tr -d ' \n')"
TOK_U1=""
TOK_U2=""
TOK_U3=""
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
        $stmt = $conn->prepare("DELETE FROM users WHERE email IN (?, ?, ?, ?)");
        $stmt->bind_param("ssss", $argv[1], $argv[2], $argv[3], $argv[4]);
        $stmt->execute();
        $stmt->close();
        $pid = (int)$argv[5];
        if ($pid > 0) {
            $s2 = $conn->prepare("DELETE FROM products WHERE id = ? AND name = '\''ZZ-UJI-ORDER'\''");
            $s2->bind_param("i", $pid);
            $s2->execute();
            $s2->close();
        }
    ' "$EMAIL_U1" "$EMAIL_U2" "$EMAIL_U3" "$EMAIL_ADM" "$PROD_ID" >/dev/null 2>&1 || true
    unset TEST_PASS TOK_U1 TOK_U2 TOK_U3 TOK_ADM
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
echo " MyGadget — Uji Ulasan & Rating Produk (Endpoint 31-34 + Produk Rating)"
echo " Target API: $BASE_URL"
echo "=============================================================================="

# Setup produk uji & 4 akun uji (U1 pembeli selesai, U2 pembeli selesai, U3 bukan pembeli selesai, ADM admin)
PROD_ID=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $stmt = $conn->prepare("DELETE FROM users WHERE email IN (?, ?, ?, ?)");
    $stmt->bind_param("ssss", $argv[1], $argv[2], $argv[3], $argv[4]);
    $stmt->execute();
    $stmt->close();
    $conn->query("DELETE FROM products WHERE name = '\''ZZ-UJI-ORDER'\''");

    $s = $conn->prepare("INSERT INTO products (name, brand, category, price, stock, description, image_url, specifications) VALUES ('\''ZZ-UJI-ORDER'\'', '\''UjiBrand'\'', '\''Smartphone'\'', 150000, 10, '\''Uji ulasan'\'', '\'''\'', '\''{}'\'')");
    $s->execute();
    $id = $conn->insert_id;
    $s->close();
    echo $id;
' "$EMAIL_U1" "$EMAIL_U2" "$EMAIL_U3" "$EMAIL_ADM")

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

TOK_U1=$(register_and_login "Pembeli Satu" "$EMAIL_U1" 0)
TOK_U2=$(register_and_login "Pembeli Dua" "$EMAIL_U2" 0)
TOK_U3=$(register_and_login "Bukan Pembeli" "$EMAIL_U3" 0)
TOK_ADM=$(register_and_login "Admin Ulasan" "$EMAIL_ADM" 1)

if [ -z "$TOK_U1" ] || [ -z "$TOK_U2" ] || [ -z "$TOK_U3" ] || [ -z "$TOK_ADM" ] || [ "$PROD_ID" -le 0 ]; then
    fail_test "Setup akun dan produk uji" "gagal inisialisasi"
    exit 1
fi

complete_purchase() {
    local tok="$1"
    http_call POST "api/cart" "$tok" "{\"product_id\":$PROD_ID,\"quantity\":1}"
    http_call POST "api/orders" "$tok" '{"recipient_name":"Budi Ulasan","recipient_phone":"081234567890","shipping_address":"Jl. Ulasan No. 1, Jakarta","payment_method":"transfer_bank","courier_code":"jne"}'
    local oid
    oid=$(json_get "$HTTP_BODY" "data.id")
    http_call POST "api/orders/$oid/pay" "$tok"
    http_call PUT "api/admin/orders/$oid/status" "$TOK_ADM" '{"status":"dikirim","tracking_number":"JNE-REVIEW-01"}'
    http_call POST "api/orders/$oid/complete" "$tok"
}

# U1 & U2 menyelesaikan pesanan untuk PROD_ID
complete_purchase "$TOK_U1"
complete_purchase "$TOK_U2"

# U3 hanya punya pesanan berstatus dikirim & dibatalkan (BUKAN selesai)
http_call POST "api/cart" "$TOK_U3" "{\"product_id\":$PROD_ID,\"quantity\":1}"
http_call POST "api/orders" "$TOK_U3" '{"recipient_name":"Budi U3","recipient_phone":"081234567890","shipping_address":"Jl. Belum Selesai No. 1, Jakarta","payment_method":"transfer_bank","courier_code":"jne"}'
ORD_U3_SHIP=$(json_get "$HTTP_BODY" "data.id")
http_call POST "api/orders/$ORD_U3_SHIP/pay" "$TOK_U3"
http_call PUT "api/admin/orders/$ORD_U3_SHIP/status" "$TOK_ADM" '{"status":"dikirim","tracking_number":"JNE-REVIEW-02"}'

http_call POST "api/cart" "$TOK_U3" "{\"product_id\":$PROD_ID,\"quantity\":1}"
http_call POST "api/orders" "$TOK_U3" '{"recipient_name":"Budi U3b","recipient_phone":"081234567890","shipping_address":"Jl. Batal No. 2, Jakarta","payment_method":"transfer_bank","courier_code":"jne"}'
ORD_U3_CANCEL=$(json_get "$HTTP_BODY" "data.id")
http_call POST "api/orders/$ORD_U3_CANCEL/cancel" "$TOK_U3"

# ------------------------------------------------------------------------------
# [1] Auth, 404 Produk, & Verifikasi Pembelian
# ------------------------------------------------------------------------------
echo ""
echo "--- [1] Auth (401), Produk 404, & Syarat Pembeli Terverifikasi (403) ---"
http_call POST "api/products/$PROD_ID/reviews" "" '{"rating":5,"comment":"Bagus"}'
check_code "32 tanpa token -> 401" "401" "$HTTP_CODE"

http_call PUT "api/reviews/1" "" '{"rating":5,"comment":"Edit"}'
check_code "33 tanpa token -> 401" "401" "$HTTP_CODE"

http_call DELETE "api/reviews/1" ""
check_code "34 tanpa token -> 401" "401" "$HTTP_CODE"

http_call GET "api/products/99999999/reviews" ""
check_code "31 produk tidak ada -> 404" "404" "$HTTP_CODE"

http_call POST "api/products/99999999/reviews" "$TOK_U1" '{"rating":5,"comment":"Tes"}'
check_code "32 produk tidak ada -> 404" "404" "$HTTP_CODE"

http_call POST "api/products/$PROD_ID/reviews" "$TOK_U3" '{"rating":5,"comment":"Belum selesai"}'
check_code "32 user dengan pesanan dikirim/dibatalkan (bukan selesai) -> 403" "403" "$HTTP_CODE"

# ------------------------------------------------------------------------------
# [2] Validasi Rating & Komentar (400) + XSS Plain Text & Batas 1000 Karakter
# ------------------------------------------------------------------------------
echo ""
echo "--- [2] Validasi Rating (1-5 int) & Komentar (maks 1000) ---"
http_call POST "api/products/$PROD_ID/reviews" "$TOK_U1" '{"rating":0}'
check_code "32 rating=0 -> 400" "400" "$HTTP_CODE"

http_call POST "api/products/$PROD_ID/reviews" "$TOK_U1" '{"rating":6}'
check_code "32 rating=6 -> 400" "400" "$HTTP_CODE"

http_call POST "api/products/$PROD_ID/reviews" "$TOK_U1" '{"rating":3.5}'
check_code "32 rating=3.5 (desimal) -> 400" "400" "$HTTP_CODE"

http_call POST "api/products/$PROD_ID/reviews" "$TOK_U1" '{"rating":"abc"}'
check_code "32 rating=\"abc\" -> 400" "400" "$HTTP_CODE"

http_call POST "api/products/$PROD_ID/reviews" "$TOK_U1" '{"rating":null}'
check_code "32 rating=null -> 400" "400" "$HTTP_CODE"

STR_1001=$(php -r 'echo str_repeat("a", 1001);')
http_call POST "api/products/$PROD_ID/reviews" "$TOK_U1" "{\"rating\":5,\"comment\":\"$STR_1001\"}"
check_code "32 komentar 1001 karakter -> 400" "400" "$HTTP_CODE"

STR_1000=$(php -r 'echo str_repeat("b", 1000);')
http_call POST "api/products/$PROD_ID/reviews" "$TOK_U1" "{\"rating\":4,\"comment\":\"$STR_1000\"}"
check_code "32 komentar 1000 karakter diterima -> 201" "201" "$HTTP_CODE"
REV_U1_ID=$(json_get "$HTTP_BODY" "data.id")

http_call POST "api/products/$PROD_ID/reviews" "$TOK_U1" '{"rating":5,"comment":"Duplikat"}'
check_code "32 POST kedua dari user sama -> 409" "409" "$HTTP_CODE"

# ------------------------------------------------------------------------------
# [3] Balapan 2 POST Bersamaan (U2) + Komentar Berisi <script> & Karakter Khusus
# ------------------------------------------------------------------------------
echo ""
echo "--- [3] Balapan POST Ganda & Komentar <script>/Karakter Khusus ---"
XSS_BODY='{"rating":5,"comment":"<script>alert(1)</script> & \"mantap\" 100%"}'
TMP_R1=$(mktemp)
TMP_R2=$(mktemp)
curl -sS -o /dev/null -w '%{http_code}' -X POST \
    -H "Content-Type: application/json" -H "Accept: application/json" \
    -K <(printf 'header = "Authorization: Bearer %s"\n' "$TOK_U2") \
    --data-binary "$XSS_BODY" "${BASE_URL}/api/products/$PROD_ID/reviews" > "$TMP_R1" &
P1=$!
curl -sS -o /dev/null -w '%{http_code}' -X POST \
    -H "Content-Type: application/json" -H "Accept: application/json" \
    -K <(printf 'header = "Authorization: Bearer %s"\n' "$TOK_U2") \
    --data-binary "$XSS_BODY" "${BASE_URL}/api/products/$PROD_ID/reviews" > "$TMP_R2" &
P2=$!
wait "$P1" "$P2"
C1=$(cat "$TMP_R1"); C2=$(cat "$TMP_R2"); rm -f "$TMP_R1" "$TMP_R2"

if { [ "$C1" = "201" ] && [ "$C2" = "409" ]; } || { [ "$C1" = "409" ] && [ "$C2" = "201" ]; }; then
    pass_test "32 balapan 2 POST bersamaan: tepat satu 201 dan satu 409 ($C1 vs $C2)"
else
    fail_test "32 balapan 2 POST bersamaan" "diharapkan satu 201 & satu 409, diterima $C1 & $C2"
fi

# ------------------------------------------------------------------------------
# [4] GET Ulasan, Ringkasan, Produk avg_rating/review_count
# ------------------------------------------------------------------------------
echo ""
echo "--- [4] GET Ulasan (31) & Sinkronisasi avg_rating/review_count pada Produk ---"
http_call GET "api/products/$PROD_ID/reviews?page=1&limit=10" "$TOK_U2"
check_code "31 GET ulasan dengan JWT -> 200" "200" "$HTTP_CODE"
REV_U2_ID=$(json_get "$HTTP_BODY" "summary.my_review.id")

GET_CHECK=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true);
    $s = $d["summary"] ?? [];
    if ((float)($s["average"] ?? -1) !== 4.5) { echo "avg=" . var_export($s["average"] ?? null, true); exit; }
    if ((int)($s["count"] ?? -1) !== 2) { echo "count=" . ($s["count"] ?? -1); exit; }
    $dist = $s["distribution"] ?? [];
    if (($dist["4"] ?? -1) !== 1 || ($dist["5"] ?? -1) !== 1 || ($dist["1"] ?? -1) !== 0) { echo "dist=" . json_encode($dist); exit; }
    if (($s["can_review"] ?? false) !== true) { echo "can_review_false"; exit; }
    $myComment = $s["my_review"]["comment"] ?? "";
    if ($myComment !== "<script>alert(1)</script> & \"mantap\" 100%") { echo "xss_mismatch=$myComment"; exit; }
    echo "OK";
' "$HTTP_BODY")
if [ "$GET_CHECK" = "OK" ]; then
    pass_test "31 average=4.5, count=2, distribution={4:1,5:1}, can_review=true, komentar <script> utuh"
else
    fail_test "31 isi ringkasan & komentar utuh" "$GET_CHECK"
fi

# Cek publik (tanpa token) & user U3 (non-pembeli selesai)
http_call GET "api/products/$PROD_ID/reviews" ""
PUB_CAN=$(json_get "$HTTP_BODY" "summary.can_review")
PUB_MY=$(json_get "$HTTP_BODY" "summary.my_review")
if [ "$HTTP_CODE" = "200" ] && [ "$PUB_CAN" = "false" ] && [ "$PUB_MY" = "null" ]; then
    pass_test "31 akses publik (tanpa token) -> 200 dengan can_review=false & my_review=null"
else
    fail_test "31 akses publik" "HTTP=$HTTP_CODE can_review=$PUB_CAN my_review=$PUB_MY"
fi

http_call GET "api/products/$PROD_ID/reviews" "$TOK_U3"
U3_CAN=$(json_get "$HTTP_BODY" "summary.can_review")
if [ "$HTTP_CODE" = "200" ] && [ "$U3_CAN" = "false" ]; then
    pass_test "31 can_review=false untuk user tanpa pesanan selesai"
else
    fail_test "31 can_review U3" "HTTP=$HTTP_CODE can_review=$U3_CAN"
fi

# Cek avg_rating & review_count di GET /api/products/{id} dan GET /api/products
http_call GET "api/products/$PROD_ID" ""
SHOW_AVG=$(json_get "$HTTP_BODY" "data.avg_rating")
SHOW_CNT=$(json_get "$HTTP_BODY" "data.review_count")
if [ "$HTTP_CODE" = "200" ] && [ "$SHOW_AVG" = "4.5" ] && [ "$SHOW_CNT" = "2" ]; then
    pass_test "Detail produk (GET /api/products/{id}) cocok: avg_rating=4.5, review_count=2"
else
    fail_test "Detail produk rating" "HTTP=$HTTP_CODE avg=$SHOW_AVG cnt=$SHOW_CNT"
fi

http_call GET "api/products?search=ZZ-UJI-ORDER&limit=5" ""
LIST_MATCH=$(php -r '
    $d = json_decode(ltrim($argv[1], "\xEF\xBB\xBF\\"), true);
    foreach (($d["data"] ?? []) as $p) {
        if ((int)$p["id"] === (int)$argv[2]) {
            echo ((float)$p["avg_rating"] === 4.5 && (int)$p["review_count"] === 2) ? "OK" : json_encode($p);
            exit;
        }
    }
    echo "not_found";
' "$HTTP_BODY" "$PROD_ID")
if [ "$LIST_MATCH" = "OK" ]; then
    pass_test "Daftar produk (GET /api/products) cocok: avg_rating=4.5, review_count=2"
else
    fail_test "Daftar produk rating" "$LIST_MATCH"
fi

# ------------------------------------------------------------------------------
# [5] PUT (33) & DELETE (34) + CASCADE saat produk uji dihapus
# ------------------------------------------------------------------------------
echo ""
echo "--- [5] Edit (33), Hapus Pemilik/Admin/User Lain (34), & CASCADE ---"
http_call PUT "api/reviews/$REV_U1_ID" "$TOK_U2" '{"rating":1,"comment":"Bukan milikku"}'
check_code "33 PUT ulasan milik user lain -> 404" "404" "$HTTP_CODE"

http_call PUT "api/reviews/$REV_U1_ID" "$TOK_U1" '{"rating":5,"comment":"Diedit jadi bintang 5"}'
check_code "33 PUT ulasan oleh pemilik -> 200" "200" "$HTTP_CODE"

http_call DELETE "api/reviews/$REV_U1_ID" "$TOK_U2"
check_code "34 DELETE ulasan oleh user lain -> 404" "404" "$HTTP_CODE"

http_call DELETE "api/reviews/$REV_U1_ID" "$TOK_U1"
check_code "34 DELETE ulasan oleh pemilik -> 200" "200" "$HTTP_CODE"

http_call DELETE "api/reviews/$REV_U2_ID" "$TOK_ADM"
check_code "34 DELETE ulasan orang lain oleh admin -> 200" "200" "$HTTP_CODE"

# Uji ON DELETE CASCADE saat produk uji dihapus
http_call POST "api/products/$PROD_ID/reviews" "$TOK_U1" '{"rating":5,"comment":"Akan ikut terhapus cascade"}'
check_code "32 buat ulasan sebelum uji CASCADE -> 201" "201" "$HTTP_CODE"
http_call DELETE "api/products/$PROD_ID" "$TOK_ADM"
check_code "7 hapus produk uji -> 200" "200" "$HTTP_CODE"

CASCADE_LEFT=$(php -r '
    require "/var/www/html/mygadget-api/config/database.php";
    $pid = (int)$argv[1];
    echo $conn->query("SELECT COUNT(*) c FROM reviews WHERE product_id = $pid")->fetch_assoc()["c"];
' "$PROD_ID")
if [ "$CASCADE_LEFT" = "0" ]; then
    pass_test "Menghapus produk otomatis menghapus ulasannya (ON DELETE CASCADE, sisa=0)"
else
    fail_test "ON DELETE CASCADE ulasan" "sisa=$CASCADE_LEFT"
fi
PROD_ID=0

echo ""
echo "=============================================================================="
echo " Ringkasan Uji Ulasan & Rating: LULUS=$PASS_COUNT | GAGAL=$FAIL_COUNT"
echo "=============================================================================="

if [ "$FAIL_COUNT" -gt 0 ]; then
    exit 1
fi
exit 0
