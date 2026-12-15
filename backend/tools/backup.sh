#!/usr/bin/env bash
# ==============================================================================
# MyGadget — Skrip Backup Terpadu (Tahap 8A)
#
# Membuat satu folder bertanda waktu di ~/Backups/mygadget-backup-YYYYMMDD-HHMMSS/
# yang berisi:
#   1. MyGadget-repo.zip       — arsip ~/Projects/MyGadget (termasuk .git)
#   2. MyGadget-android.zip    — arsip ~/AndroidStudioProjects/MyGadget
#                                (tanpa build/, app/build/, .gradle/)
#   3. backend-live/           — salinan lengkap /var/www/html/mygadget-api
#   4. mygadget.sql            — dump MariaDB/MySQL memakai kredensial aplikasi
#                                dari config/database.php lewat file opsi 600
#                                sementara (tanpa sudo, tanpa mencetak password)
#
# ==============================================================================
# PERINGATAN KEAMANAN PENTING:
# Salinan backend-live/ dan mygadget.sql MENGANDUNG RAHASIA (config/database.php,
# config/jwt.php, config/midtrans.php Server Key, dan data akun pengguna).
# JANGAN PERNAH mengunggah folder backup ini ke GitHub, Google Drive publik,
# atau media berbagi yang dapat diakses orang lain!
# ==============================================================================

set -euo pipefail

TIMESTAMP="$(date '+%Y%m%d-%H%M%S')"
BACKUP_ROOT="${HOME}/Backups/mygadget-backup-${TIMESTAMP}"
PROJECTS_DIR="${HOME}/Projects/MyGadget"
ANDROID_DIR="${HOME}/AndroidStudioProjects/MyGadget"
LIVE_DIR="/var/www/html/mygadget-api"
DB_CONFIG="${LIVE_DIR}/config/database.php"

for cmd in zip mysqldump php sha256sum; do
    if ! command -v "$cmd" >/dev/null 2>&1; then
        echo "Error: perintah '$cmd' tidak ditemukan." >&2
        exit 1
    fi
done

if [ ! -r "$DB_CONFIG" ]; then
    echo "Error: $DB_CONFIG tidak dapat dibaca." >&2
    exit 1
fi

TMP_MYSQL_CNF="$(mktemp)"
chmod 600 "$TMP_MYSQL_CNF"

cleanup() {
    rm -f "$TMP_MYSQL_CNF"
}
trap cleanup EXIT INT TERM

mkdir -p "$BACKUP_ROOT"

echo "=============================================================================="
echo " MyGadget — Membuat Backup Terpadu"
echo " Tujuan: $BACKUP_ROOT"
echo "=============================================================================="

# 1. Zip repo Projects/MyGadget (menyertakan .git karena ukurannya kecil)
echo "[1/4] Mengarsipkan ~/Projects/MyGadget ..."
(cd "$(dirname "$PROJECTS_DIR")" && zip -qr "${BACKUP_ROOT}/MyGadget-repo.zip" "$(basename "$PROJECTS_DIR")")

# 2. Zip proyek Android (tanpa direktori build & .gradle agar ramping)
echo "[2/4] Mengarsipkan ~/AndroidStudioProjects/MyGadget (tanpa build/ & .gradle/) ..."
(cd "$(dirname "$ANDROID_DIR")" && zip -qr "${BACKUP_ROOT}/MyGadget-android.zip" "$(basename "$ANDROID_DIR")" \
    -x "$(basename "$ANDROID_DIR")/build/*" \
    -x "$(basename "$ANDROID_DIR")/app/build/*" \
    -x "$(basename "$ANDROID_DIR")/.gradle/*")

# 3. Salin backend live
echo "[3/4] Menyalin backend live /var/www/html/mygadget-api ..."
cp -a "$LIVE_DIR" "${BACKUP_ROOT}/backend-live"

# 4. Dump SQL database mygadget lewat file opsi sementara berizin 600 (tanpa password di argv/layar)
echo "[4/4] Membuat dump database mygadget ..."
DB_NAME="$(php -r '
    $cnf = $argv[1];
    require "/var/www/html/mygadget-api/config/database.php";
    $content = "[client]\n"
        . "host=" . $host . "\n"
        . "user=" . $user . "\n"
        . "password=\"" . str_replace(["\\", "\""], ["\\\\", "\\\""], $pass) . "\"\n";
    file_put_contents($cnf, $content);
    chmod($cnf, 0600);
    echo $db;
' "$TMP_MYSQL_CNF")"

SQL_OUT="${BACKUP_ROOT}/mygadget.sql"
mysqldump --defaults-extra-file="$TMP_MYSQL_CNF" \
    --single-transaction --routines --triggers \
    "$DB_NAME" > "$SQL_OUT"

rm -f "$TMP_MYSQL_CNF"

# Verifikasi dump tidak kosong dan berakhir dengan "Dump completed"
if [ ! -s "$SQL_OUT" ]; then
    echo "Error: dump SQL kosong (0 byte)!" >&2
    exit 1
fi
if ! tail -n 5 "$SQL_OUT" | grep -q "Dump completed"; then
    echo "Error: dump SQL tidak diakhiri baris 'Dump completed'!" >&2
    exit 1
fi

echo ""
echo "=============================================================================="
echo " Backup Selesai & Terverifikasi"
echo "------------------------------------------------------------------------------"
echo " Ukuran berkas/folder:"
du -shc "${BACKUP_ROOT}/MyGadget-repo.zip" \
       "${BACKUP_ROOT}/MyGadget-android.zip" \
       "${BACKUP_ROOT}/backend-live" \
       "${BACKUP_ROOT}/mygadget.sql"
echo ""
echo " Checksum SHA-256 berkas arsip & dump:"
sha256sum "${BACKUP_ROOT}/MyGadget-repo.zip" \
          "${BACKUP_ROOT}/MyGadget-android.zip" \
          "${BACKUP_ROOT}/mygadget.sql"
echo "------------------------------------------------------------------------------"
echo " PERINGATAN: Folder backup ini memuat rahasia (database.php, jwt.php,"
echo " midtrans.php Server Key, dan data akun). JANGAN diunggah ke GitHub atau"
echo " Google Drive yang dibagikan publik!"
echo "=============================================================================="
