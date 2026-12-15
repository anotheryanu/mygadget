<?php
// config/response.php

function sendResponse($status, $message, $data = null, $code = 200) {
    http_response_code($code);
    header('Content-Type: application/json');
    echo json_encode([
        'status'  => $status,
        'message' => $message,
        'data'    => $data
    ]);
    exit;
}

function sendError($message, $errors = [], $code = 400) {
    http_response_code($code);
    header('Content-Type: application/json');
    echo json_encode([
        'status'  => false,
        'message' => $message,
        'errors'  => $errors
    ]);
    exit;
}
