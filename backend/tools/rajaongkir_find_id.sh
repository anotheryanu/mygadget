#!/usr/bin/env bash
# ==============================================================================
# MyGadget — Alat bantu mencari ID lokasi asal/tujuan RajaOngkir (Komerce)
#
# Cara pakai:
#   ./tools/rajaongkir_find_id.sh "Kotabumi"
#   ./tools/rajaongkir_find_id.sh "Jakarta Selatan" "Lampung Utara"
#
# Hasil: mencetak id dan label setiap hasil (maks. 10), untuk diisi ke
#        config/rajaongkir.php -> origin_destination_id / origin_label.
#
# Catatan:
# - API key dibaca dari config/rajaongkir.php di webroot (TIDAK pernah dicetak).
# - Skrip ini hanya untuk administrator; tidak dipanggil aplikasi Android.
# ==============================================================================

set -u

CONFIG_FILE="${MYGADGET_CONFIG:-/var/www/html/mygadget-api/config/rajaongkir.php}"

if [ "$#" -lt 1 ]; then
    echo "Pemakaian: $0 \"<kata kunci lokasi>\" [\"<kata kunci kedua>\"]"
    echo "Contoh:    $0 \"Kotabumi\""
    exit 1
fi

if ! command -v php >/dev/null 2>&1; then
    echo "Error: skrip ini memerlukan 'php' (untuk membaca konfigurasi & cURL)."
    exit 1
fi

if [ ! -r "$CONFIG_FILE" ]; then
    echo "Konfigurasi RajaOngkir belum ada: $CONFIG_FILE"
    echo ""
    echo "Langkah singkat:"
    echo "  1. cp /var/www/html/mygadget-api/config/rajaongkir.example.php \\"
    echo "        /var/www/html/mygadget-api/config/rajaongkir.php"
    echo "  2. Isi 'api_key' (Shipping Cost dari collaborator.komerce.id) dan set 'enabled' => true."
    echo "  3. chmod 640 config/rajaongkir.php   (pemilik: user Anda, grup: www-data)"
    echo "  4. Jalankan lagi: $0 \"$1\""
    exit 1
fi

php -r '
    $configFile = $argv[1];
    $keywords   = array_slice($argv, 2);

    $cfg = require $configFile;
    if (!is_array($cfg)) {
        fwrite(STDERR, "Konfigurasi tidak valid (harus mengembalikan array).\n");
        exit(2);
    }
    $key = trim((string)($cfg["api_key"] ?? ""));
    if ($key === "" || stripos($key, "ISI_") === 0 || stripos($key, "YOUR_") === 0) {
        fwrite(STDERR, "api_key belum diisi di config/rajaongkir.php. Isi key Shipping Cost lebih dulu.\n");
        exit(2);
    }
    $base = trim((string)($cfg["base_url"] ?? "https://rajaongkir.komerce.id/api/v1/"));
    if ($base === "") { $base = "https://rajaongkir.komerce.id/api/v1/"; }
    $base = rtrim($base, "/") . "/";

    foreach ($keywords as $kw) {
        $kw = trim($kw);
        if ($kw === "") { continue; }
        if (mb_strlen($kw, "UTF-8") < 3) {
            fwrite(STDERR, "Kata kunci \"$kw\" terlalu pendek (minimal 3 karakter).\n");
            continue;
        }

        $url = $base . "destination/domestic-destination?" . http_build_query(["search" => $kw]);
        $ch  = curl_init($url);
        curl_setopt_array($ch, [
            CURLOPT_RETURNTRANSFER => true,
            CURLOPT_HTTPHEADER     => ["key: " . $key, "Accept: application/json"],
            CURLOPT_TIMEOUT        => 10,
            CURLOPT_CONNECTTIMEOUT => 5,
            CURLOPT_SSL_VERIFYPEER => true,
            CURLOPT_SSL_VERIFYHOST => 2,
        ]);
        $raw  = curl_exec($ch);
        $code = (int)curl_getinfo($ch, CURLINFO_HTTP_CODE);
        $err  = curl_errno($ch);
        curl_close($ch);

        echo "== Pencarian: \"$kw\" (HTTP $code) ==\n";
        if ($raw === false || $err !== 0) {
            echo "   Gagal menghubungi RajaOngkir (jaringan). Coba lagi nanti.\n\n";
            continue;
        }
        $decoded = json_decode((string)$raw, true);
        if (!is_array($decoded)) {
            echo "   Respons bukan JSON yang valid.\n\n";
            continue;
        }
        $metaCode = $decoded["meta"]["code"] ?? null;
        if ((int)$metaCode !== 200) {
            $msg = $decoded["meta"]["message"] ?? "tanpa pesan";
            echo "   API menolak (meta.code=" . var_export($metaCode, true) . "): $msg\n\n";
            continue;
        }
        $rows = $decoded["data"] ?? [];
        if (!is_array($rows) || count($rows) === 0) {
            echo "   Tidak ada hasil. Coba kata kunci lain.\n\n";
            continue;
        }
        $n = 0;
        foreach ($rows as $r) {
            if (!is_array($r)) { continue; }
            $id = $r["id"] ?? null;
            if ($id === null) { continue; }
            $label = isset($r["label"]) && is_string($r["label"]) ? $r["label"] : "";
            if ($label === "") {
                $parts = [];
                foreach (["subdistrict_name", "district_name", "city_name", "province_name", "zip_code"] as $k) {
                    if (!empty($r[$k])) { $parts[] = $r[$k]; }
                }
                $label = implode(", ", $parts);
            }
            printf("   id=%-8s %s\n", $id, $label);
            if (++$n >= 10) { break; }
        }
        echo "\n";
    }
    echo "Isi salah satu id di atas ke config/rajaongkir.php -> origin_destination_id,\n";
    echo "dan label-nya ke origin_label.\n";
' "$CONFIG_FILE" "$@"
