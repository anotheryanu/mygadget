#!/usr/bin/env bash
# ==============================================================================
# MyGadget — Skrip Uji Keamanan Runtime (Tahap 4B)
#
# Cara pakai:
#   ./security_check.sh http://192.168.100.29/mygadget-api
#   (atau http://127.0.0.1/mygadget-api)
#
# Catatan keamanan:
# - Password dibaca lewat `read -r -s` (tidak tampil, tidak ditulis ke file).
# - Token JWT hanya disimpan di variabel memori dan dikirim ke curl via stdin
#   (-K -), tidak dicetak ke layar dan tidak tersimpan ke file/riwayat.
# - Tidak membuat, mengubah, atau menghapus data nyata di database.
# ==============================================================================

set -u

if [ $# -lt 1 ] || [ -z "${1:-}" ]; then
    echo "Penggunaan: $0 <BASE_URL>"
    echo "Contoh    : $0 http://192.168.100.29/mygadget-api"
    exit 1
fi

if ! command -v curl >/dev/null 2>&1 || ! command -v python3 >/dev/null 2>&1; then
    echo "Error: skrip ini memerlukan 'curl' dan 'python3'."
    exit 1
fi

BASE_URL="${1%/}"
PASS_COUNT=0
FAIL_COUNT=0
SKIP_COUNT=0
DUMMY_TEXT_FILE=""

USER_EMAIL=""
USER_PASS=""
USER_TOKEN=""
USER_ID=""
USER_ROLE=""

ADMIN_EMAIL=""
ADMIN_PASS=""
ADMIN_TOKEN=""
ADMIN_ID=""
ADMIN_ROLE=""

cleanup() {
    if [ -n "$DUMMY_TEXT_FILE" ] && [ -f "$DUMMY_TEXT_FILE" ]; then
        rm -f "$DUMMY_TEXT_FILE"
    fi
    unset USER_EMAIL USER_PASS USER_TOKEN USER_ID USER_ROLE
    unset ADMIN_EMAIL ADMIN_PASS ADMIN_TOKEN ADMIN_ID ADMIN_ROLE
}
trap cleanup EXIT INT TERM

# ------------------------------------------------------------------------------
# Helper pencatatan hasil uji
# ------------------------------------------------------------------------------
check_status() {
    local label="$1"
    local expected="$2" # bisa satu kode ("401") atau beberapa dipisah "|" ("403|404")
    local actual="$3"

    local matched=0
    local IFS='|'
    for code in $expected; do
        if [ "$actual" = "$code" ]; then
            matched=1
            break
        fi
    done

    if [ "$matched" -eq 1 ]; then
        printf "[LULUS] %-62s (diharapkan: %s, diterima: %s)\n" "$label" "$expected" "$actual"
        PASS_COUNT=$((PASS_COUNT + 1))
    else
        printf "[GAGAL] %-62s (diharapkan: %s, diterima: %s)\n" "$label" "$expected" "$actual"
        FAIL_COUNT=$((FAIL_COUNT + 1))
    fi
}

skip_test() {
    local label="$1"
    local reason="$2"
    printf "[LEWATI] %-61s (%s)\n" "$label" "$reason"
    SKIP_COUNT=$((SKIP_COUNT + 1))
}

# ------------------------------------------------------------------------------
# Helper HTTP: hanya mengembalikan kode HTTP (token lewat stdin -K -, bukan argv)
# ------------------------------------------------------------------------------
http_status() {
    local method="$1"
    local path="$2"
    local token="${3:-}"
    local json_body="${4:-}"
    local url="${BASE_URL}/${path#/}"

    if [ -n "$token" ] && [ -n "$json_body" ]; then
        curl -sS -o /dev/null -w '%{http_code}' -X "$method" \
            -H "Content-Type: application/json" \
            -H "Accept: application/json" \
            -K <(printf 'header = "Authorization: Bearer %s"\n' "$token") \
            --data-binary "$json_body" \
            "$url"
    elif [ -n "$token" ]; then
        curl -sS -o /dev/null -w '%{http_code}' -X "$method" \
            -H "Accept: application/json" \
            -K <(printf 'header = "Authorization: Bearer %s"\n' "$token") \
            "$url"
    elif [ -n "$json_body" ]; then
        curl -sS -o /dev/null -w '%{http_code}' -X "$method" \
            -H "Content-Type: application/json" \
            -H "Accept: application/json" \
            --data-binary "$json_body" \
            "$url"
    else
        curl -sS -o /dev/null -w '%{http_code}' -X "$method" \
            -H "Accept: application/json" \
            "$url"
    fi
}

# Login aman: email & password dikirim lewat stdin ke python3 -> JSON -> curl stdin.
# Mengembalikan 3 baris ke stdout variabel: HTTP_CODE, TOKEN, USER_ID, ROLE (tidak dicetak).
do_login() {
    local email="$1"
    local pass="$2"
    local payload
    payload="$(printf '%s\n%s\n' "$email" "$pass" | python3 -c '
import json, sys
e = sys.stdin.readline().rstrip("\r\n")
p = sys.stdin.readline().rstrip("\r\n")
print(json.dumps({"email": e, "password": p}))
')"
    local raw
    raw="$(printf '%s' "$payload" | curl -sS -X POST \
        -H "Content-Type: application/json" \
        -H "Accept: application/json" \
        --data-binary @- \
        -w '\n%{http_code}' \
        "${BASE_URL}/api/login")"

    local code="${raw##*$'\n'}"
    local body="${raw%$'\n'*}"

    printf '%s' "$body" | python3 -c '
import json, sys
code = sys.argv[1]
token = ""
uid = ""
role = ""
try:
    d = json.loads(sys.stdin.read())
    data = d.get("data") or {}
    token = str(data.get("token") or "")
    u = data.get("user") or {}
    uid = str(u.get("id") or "")
    role = str(u.get("role") or "")
except Exception:
    pass
print(code)
print(token)
print(uid)
print(role)
' "$code"
}

# ------------------------------------------------------------------------------
# Input Kredensial Interaktif (Password tersembunyi via read -s)
# ------------------------------------------------------------------------------
echo "=================================================================="
echo "  MyGadget — Uji Keamanan Runtime"
echo "  Target BASE_URL: ${BASE_URL}"
echo "=================================================================="
echo ""
echo "Masukkan kredensial untuk pengujian (password tidak ditampilkan):"

read -r -p "Email User Biasa : " USER_EMAIL
read -r -s -p "Password User    : " USER_PASS
echo ""

read -r -p "Email Admin      : " ADMIN_EMAIL
read -r -s -p "Password Admin   : " ADMIN_PASS
echo ""
echo ""

echo "Memverifikasi login (token hanya di memori, tidak dicetak)..."
mapfile -t USER_LOGIN_RES < <(do_login "$USER_EMAIL" "$USER_PASS")
USER_PASS=""
USER_LOGIN_CODE="${USER_LOGIN_RES[0]:-000}"
USER_TOKEN="${USER_LOGIN_RES[1]:-}"
USER_ID="${USER_LOGIN_RES[2]:-}"
USER_ROLE="${USER_LOGIN_RES[3]:-}"

mapfile -t ADMIN_LOGIN_RES < <(do_login "$ADMIN_EMAIL" "$ADMIN_PASS")
ADMIN_PASS=""
ADMIN_LOGIN_CODE="${ADMIN_LOGIN_RES[0]:-000}"
ADMIN_TOKEN="${ADMIN_LOGIN_RES[1]:-}"
ADMIN_ID="${ADMIN_LOGIN_RES[2]:-}"
ADMIN_ROLE="${ADMIN_LOGIN_RES[3]:-}"

if [ "$USER_LOGIN_CODE" = "200" ] && [ -n "$USER_TOKEN" ]; then
    echo "  -> Login User Biasa berhasil (HTTP 200, role=${USER_ROLE:-unknown})"
else
    echo "  -> PERINGATAN: Login User Biasa gagal (HTTP ${USER_LOGIN_CODE}). Uji Grup C akan dilewati."
fi

if [ "$ADMIN_LOGIN_CODE" = "200" ] && [ -n "$ADMIN_TOKEN" ]; then
    echo "  -> Login Admin berhasil (HTTP 200, role=${ADMIN_ROLE:-unknown})"
else
    echo "  -> PERINGATAN: Login Admin gagal (HTTP ${ADMIN_LOGIN_CODE}). Uji Grup D, E(admin), G akan dilewati."
fi

# ------------------------------------------------------------------------------
# GRUP A: Tanpa Token (semua harus 401)
# ------------------------------------------------------------------------------
echo ""
echo "--- A. Tanpa Token (harus 401) ---"
check_status "A1. GET api/profile tanpa token"   "401" "$(http_status GET api/profile)"
check_status "A2. GET api/favorites tanpa token" "401" "$(http_status GET api/favorites)"
check_status "A3. GET api/users tanpa token"     "401" "$(http_status GET api/users)"
check_status "A4. POST api/uploads tanpa token"  "401" "$(http_status POST api/uploads)"
check_status "A5. POST api/products tanpa token" "401" "$(http_status POST api/products "" '{"name":"x"}')"

# ------------------------------------------------------------------------------
# GRUP B: Token Acak / Rusak (harus 401)
# ------------------------------------------------------------------------------
echo ""
echo "--- B. Token Acak / Rusak (harus 401) ---"
check_status "B1. GET api/profile dengan token rusak" "401" \
    "$(http_status GET api/profile "token.rusak.tidakvalid")"

# ------------------------------------------------------------------------------
# GRUP C: User Biasa (200 untuk fitur user, 403 untuk fitur admin)
# ------------------------------------------------------------------------------
echo ""
echo "--- C. Otorisasi User Biasa ---"
if [ -n "$USER_TOKEN" ] && [ "${USER_ROLE,,}" = "user" ] && [ -n "$USER_ID" ]; then
    check_status "C1. User GET api/profile"                     "200" "$(http_status GET api/profile "$USER_TOKEN")"
    check_status "C2. User GET api/favorites"                   "200" "$(http_status GET api/favorites "$USER_TOKEN")"
    check_status "C3. User POST api/products (ditolak)"         "403" "$(http_status POST api/products "$USER_TOKEN" '{"name":"TidakBoleh"}')"
    check_status "C4. User GET api/users (ditolak)"             "403" "$(http_status GET api/users "$USER_TOKEN")"
    check_status "C5. User PUT api/users/{id}/role (ditolak)"   "403" "$(http_status PUT "api/users/${USER_ID}/role" "$USER_TOKEN" '{"role":"admin"}')"
    check_status "C6. User DELETE api/users/{id} (ditolak)"     "403" "$(http_status DELETE "api/users/${USER_ID}" "$USER_TOKEN")"
    check_status "C7. User POST api/uploads (ditolak)"          "403" "$(http_status POST api/uploads "$USER_TOKEN")"
else
    skip_test "C1-C7. Uji User Biasa" "Token user tidak tersedia atau role akun bukan 'user' (dicegah agar tidak mengubah data)"
fi

# ------------------------------------------------------------------------------
# GRUP D: Admin (GET users 200; self-edit role & self-delete harus 403)
# ------------------------------------------------------------------------------
echo ""
echo "--- D. Otorisasi Admin & Proteksi Self-Admin ---"
if [ -n "$ADMIN_TOKEN" ] && [ "${ADMIN_ROLE,,}" = "admin" ] && [ -n "$ADMIN_ID" ]; then
    check_status "D1. Admin GET api/users?page=1&limit=1"             "200" "$(http_status GET "api/users?page=1&limit=1" "$ADMIN_TOKEN")"
    check_status "D2. Admin PUT role akun sendiri (self-forbidden)"   "403" "$(http_status PUT "api/users/${ADMIN_ID}/role" "$ADMIN_TOKEN" '{"role":"user"}')"
    check_status "D3. Admin DELETE akun sendiri (self-forbidden)"     "403" "$(http_status DELETE "api/users/${ADMIN_ID}" "$ADMIN_TOKEN")"
else
    skip_test "D1-D3. Uji Admin & Self-Admin" "Token admin tidak tersedia atau role akun bukan 'admin'"
fi

# ------------------------------------------------------------------------------
# GRUP E: Validasi Input (harus 400, tanpa membuat data nyata)
# ------------------------------------------------------------------------------
echo ""
echo "--- E. Validasi Input (harus 400, tanpa menulis data) ---"
check_status "E1. POST api/register email tidak valid & password pendek" "400" \
    "$(http_status POST api/register "" '{"name":"Uji Validasi","email":"bukan-email","password":"123","password_confirmation":"123"}')"

if [ -n "$ADMIN_TOKEN" ] && [ "${ADMIN_ROLE,,}" = "admin" ]; then
    check_status "E2. Admin POST api/products image_url javascript:" "400" \
        "$(http_status POST api/products "$ADMIN_TOKEN" '{"name":"Uji XSS","category":"Smartphone","brand":"Test","price":1000,"stock":1,"image_url":"javascript:alert(1)"}')"
    check_status "E3. Admin POST api/products image_url path traversal .." "400" \
        "$(http_status POST api/products "$ADMIN_TOKEN" '{"name":"Uji Traversal","category":"Smartphone","brand":"Test","price":1000,"stock":1,"image_url":"uploads/products/../secret.jpg"}')"
else
    skip_test "E2-E3. Validasi image_url admin" "Token admin tidak tersedia"
fi

# ------------------------------------------------------------------------------
# GRUP F: File Sensitif & Directory Listing lewat HTTP
# ------------------------------------------------------------------------------
echo ""
echo "--- F. Akses File Sensitif & Directory Listing ---"
check_status "F1. GET config/database.php"     "403|404" "$(http_status GET config/database.php)"
check_status "F2. GET config/jwt.php"          "403|404" "$(http_status GET config/jwt.php)"
check_status "F3. GET .htaccess.bak"           "403|404" "$(http_status GET .htaccess.bak)"
check_status "F4. GET api/products/index.php"  "403"     "$(http_status GET api/products/index.php)"

UPLOADS_RAW="$(curl -sS -w '\n%{http_code}' "${BASE_URL}/uploads/")"
UPLOADS_CODE="${UPLOADS_RAW##*$'\n'}"
UPLOADS_BODY="${UPLOADS_RAW%$'\n'*}"
if [ "$UPLOADS_CODE" = "403" ] || [ "$UPLOADS_CODE" = "404" ]; then
    if ! printf '%s' "$UPLOADS_BODY" | grep -qi "Index of"; then
        check_status "F5. GET uploads/ tanpa directory listing" "403|404" "$UPLOADS_CODE"
    else
        printf "[GAGAL] %-62s (body memuat 'Index of', HTTP: %s)\n" "F5. GET uploads/ tanpa directory listing" "$UPLOADS_CODE"
        FAIL_COUNT=$((FAIL_COUNT + 1))
    fi
else
    printf "[GAGAL] %-62s (diharapkan: 403|404 tanpa listing, diterima: %s)\n" "F5. GET uploads/ tanpa directory listing" "$UPLOADS_CODE"
    FAIL_COUNT=$((FAIL_COUNT + 1))
fi

# ------------------------------------------------------------------------------
# GRUP G: Upload File Teks Berekstensi .php (harus ditolak 400)
# ------------------------------------------------------------------------------
echo ""
echo "--- G. Validasi Upload (file teks berekstensi .php harus 400) ---"
if [ -n "$ADMIN_TOKEN" ] && [ "${ADMIN_ROLE,,}" = "admin" ]; then
    DUMMY_TEXT_FILE="$(mktemp /tmp/mygadget_harmless_XXXXXX.txt)"
    printf 'ini hanya teks biasa untuk uji validasi MIME upload\n' > "$DUMMY_TEXT_FILE"
    UPLOAD_CODE="$(curl -sS -o /dev/null -w '%{http_code}' -X POST \
        -H "Accept: application/json" \
        -K <(printf 'header = "Authorization: Bearer %s"\n' "$ADMIN_TOKEN") \
        -F "image=@${DUMMY_TEXT_FILE};filename=uji_tolak.php;type=text/plain" \
        "${BASE_URL}/api/uploads")"
    check_status "G1. Admin POST api/uploads file teks .php (ditolak)" "400" "$UPLOAD_CODE"
else
    skip_test "G1. Uji upload file teks .php" "Token admin tidak tersedia"
fi

# ------------------------------------------------------------------------------
# Ringkasan Akhir
# ------------------------------------------------------------------------------
echo ""
echo "=================================================================="
echo "  RINGKASAN UJI KEAMANAN RUNTIME"
echo "  LULUS  : ${PASS_COUNT}"
echo "  GAGAL  : ${FAIL_COUNT}"
echo "  LEWATI : ${SKIP_COUNT}"
echo "=================================================================="

if [ "$FAIL_COUNT" -gt 0 ]; then
    exit 1
fi
exit 0
