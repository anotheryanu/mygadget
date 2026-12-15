<?php
// config/midtrans.example.php - Contoh konfigurasi Midtrans Snap (Sandbox)
// Salin file ini menjadi /var/www/html/mygadget-api/config/midtrans.php
// lalu isi server_key dari Midtrans Dashboard (mode Sandbox).
// JANGAN pernah menyimpan Server Key asli di Git, laporan, log, atau Android.

return [
    'server_key'    => 'ISI_SERVER_KEY_SANDBOX',
    'is_production' => false,
    'snap_url'      => 'https://app.sandbox.midtrans.com/snap/v1/transactions',
    'api_url'       => 'https://api.sandbox.midtrans.com',
];
