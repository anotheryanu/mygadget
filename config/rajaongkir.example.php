<?php
// config/rajaongkir.example.php - TEMPLATE konfigurasi RajaOngkir (Komerce). Aman masuk Git (hanya placeholder).
//
// Cara pakai:
//   cp config/rajaongkir.example.php config/rajaongkir.php
//   chmod 640 config/rajaongkir.php   (pemilik: user Anda, grup: www-data)
// Lalu isi api_key dan origin_destination_id. File config/rajaongkir.php TIDAK boleh masuk Git.
//
// Jika file asli tidak ada, enabled=false, atau api_key kosong/placeholder,
// server otomatis memakai tarif simulasi dari tabel couriers (tanpa error).

return [
    // true = pakai ongkir asli RajaOngkir (bila key valid & pelanggan mengirim destination_id)
    'enabled'                 => false,

    // API key "Shipping Cost" dari collaborator.komerce.id (Developer > Settings > Api Key). RAHASIA.
    'api_key'                 => 'ISI_API_KEY_RAJAONGKIR',

    'base_url'                => 'https://rajaongkir.komerce.id/api/v1/',

    // ID lokasi asal toko. Cari dengan: tools/rajaongkir_find_id.sh "<nama kecamatan/kota>"
    'origin_destination_id'   => 0,
    'origin_label'            => 'ISI_LABEL_LOKASI_ASAL',

    // Kode kurir yang diminta ke API (maks. dipisah titik dua saat dikirim)
    'couriers'                => ['jne', 'sicepat', 'jnt'],

    'timeout_seconds'         => 6,
    'connect_timeout_seconds' => 3,
];
