<?php
// api/admin/refunds/update.php - PUT /api/admin/refunds/{id} (Endpoint No. 42, khusus admin)
// Menyetujui atau menolak pengajuan refund (simulasi, tidak mengubah stok maupun status pesanan).

require_once __DIR__ . '/../../../config/app.php';
require_once __DIR__ . '/../../../config/database.php';
require_once __DIR__ . '/../../../config/response.php';
require_once __DIR__ . '/../../../config/auth.php';
require_once __DIR__ . '/../../../config/refunds.php';

$payload = requireAuth('admin');
$adminId = (int)$payload['sub'];

$refundId = (int)($_GET['id'] ?? 0);
if ($refundId <= 0) {
    sendError('ID refund tidak valid', ['id' => 'invalid'], 400);
}

$rawBody = file_get_contents('php://input');
$input   = json_decode($rawBody, true);
if (!is_array($input) || json_last_error() !== JSON_ERROR_NONE) {
    sendError('Body JSON tidak valid', ['body' => 'invalid_json'], 400);
}

$action = isset($input['action']) && is_string($input['action'])
    ? strtolower(trim($input['action']))
    : '';
if (!in_array($action, ['setuju', 'tolak'], true)) {
    sendError('Aksi tidak valid (gunakan "setuju" atau "tolak")', ['action' => 'invalid'], 400);
}

$adminNote = null;
if (array_key_exists('admin_note', $input) && $input['admin_note'] !== null) {
    if (!is_string($input['admin_note'])) {
        sendError('Catatan admin harus berupa teks', ['admin_note' => 'invalid_type'], 400);
    }
    $trimmed = trim($input['admin_note']);
    $noteLen = function_exists('mb_strlen') ? mb_strlen($trimmed, 'UTF-8') : strlen($trimmed);
    if ($noteLen > 500) {
        sendError('Catatan admin maksimal 500 karakter', ['admin_note' => 'too_long'], 400);
    }
    if ($trimmed !== '') {
        $adminNote = $trimmed;
    }
}

if ($action === 'tolak') {
    $noteLen = $adminNote !== null
        ? (function_exists('mb_strlen') ? mb_strlen($adminNote, 'UTF-8') : strlen($adminNote))
        : 0;
    if ($noteLen < 5) {
        sendError('Catatan penolakan wajib diisi minimal 5 karakter', ['admin_note' => 'required'], 400);
    }
}

$newStatus     = ($action === 'setuju') ? 'disetujui' : 'ditolak';
$inTransaction = false;

try {
    $conn->begin_transaction();
    $inTransaction = true;

    $stmt = $conn->prepare('SELECT id, status FROM refunds WHERE id = ? FOR UPDATE');
    $stmt->bind_param('i', $refundId);
    $stmt->execute();
    $refund = $stmt->get_result()->fetch_assoc();
    $stmt->close();

    if (!$refund) {
        $conn->rollback();
        $inTransaction = false;
        sendError('Pengajuan refund tidak ditemukan', ['id' => 'not_found'], 404);
    }

    if ($refund['status'] !== 'diajukan') {
        $conn->rollback();
        $inTransaction = false;
        sendError(
            'Pengajuan refund sudah diproses dengan status ' . $refund['status'],
            ['status' => 'already_processed'],
            409
        );
    }

    $stmt = $conn->prepare(
        'UPDATE refunds
         SET status = ?, admin_note = ?, processed_by = ?, processed_at = NOW()
         WHERE id = ?'
    );
    $stmt->bind_param('ssii', $newStatus, $adminNote, $adminId, $refundId);
    $stmt->execute();
    $stmt->close();

    $conn->commit();
    $inTransaction = false;

    $detail = mg_fetch_refund_detail($conn, $refundId);
} catch (Throwable $e) {
    if ($inTransaction) {
        try {
            $conn->rollback();
        } catch (Throwable $ignored) {
        }
    }
    sendError('Gagal memproses pengajuan refund', ['db' => 'refund_update_failed'], 500);
}

$msg = ($newStatus === 'disetujui')
    ? 'Pengajuan refund disetujui'
    : 'Pengajuan refund ditolak';

sendResponse(true, $msg, $detail, 200);
