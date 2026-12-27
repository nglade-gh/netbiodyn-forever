<?php
/**
 * Public endpoint receiving a bug report from the Centyllion web app (POST JSON).
 *
 * Stores one JSON file per report in the private data directory and notifies the
 * addresses listed in config.json. No response reveals whether the config exists.
 */

require __DIR__ . '/common.php';

$config = bugreport_load_config();
$cors = bugreport_cors_decision($config);
bugreport_cors_headers($cors);
header('Content-Type: application/json; charset=utf-8');

if (!$cors['allowed']) {
    http_response_code(403);
    echo json_encode(array('ok' => false, 'error' => 'origin'));
    exit;
}

if (!isset($_SERVER['REQUEST_METHOD']) || $_SERVER['REQUEST_METHOD'] === 'OPTIONS') {
    http_response_code(204);
    exit;
}

// Sonde publique utilisée par l'interface NetBioDyn pour vérifier que le service est
// réellement configuré, joignable et autorise l'origine courante (CORS ci-dessus).
if (($_GET['health'] ?? '') === '1' && in_array($_SERVER['REQUEST_METHOD'] ?? '', array('GET', 'HEAD'), true)) {
    $ready = is_array($config) && !empty($config['admins']) && is_writable(bugreport_reports_dir('new'));
    http_response_code($ready ? 200 : 503);
    echo json_encode(array('ok' => $ready, 'service' => 'netbiodyn-bugreport'));
    exit;
}

if ($_SERVER['REQUEST_METHOD'] !== 'POST') {
    http_response_code(405);
    echo json_encode(array('ok' => false, 'error' => 'method'));
    exit;
}

$MAX_BODY = 1200000;
$raw = file_get_contents('php://input', false, null, 0, $MAX_BODY + 1);
if ($raw === false || strlen($raw) > $MAX_BODY) {
    http_response_code(413);
    echo json_encode(array('ok' => false, 'error' => 'too_large'));
    exit;
}

$data = json_decode($raw, true);
if (!is_array($data)) {
    http_response_code(400);
    echo json_encode(array('ok' => false, 'error' => 'invalid_json'));
    exit;
}

// Honeypot: a filled field means a robot; answer as if accepted, store nothing.
if (isset($data['website']) && is_string($data['website']) && trim($data['website']) !== '') {
    echo json_encode(array('ok' => true));
    exit;
}

$description = bugreport_select_string($data, 'description', 20000);
if ($description === '') {
    http_response_code(400);
    echo json_encode(array('ok' => false, 'error' => 'description'));
    exit;
}

if (!bugreport_rate_allowed()) {
    http_response_code(429);
    echo json_encode(array('ok' => false, 'error' => 'rate_limited'));
    exit;
}

$model = bugreport_select_string($data, 'model', 600000);
$modelIncluded = !empty($data['modelIncluded']) && $model !== '';

$id = date('Ymd-His') . '-' . bin2hex(random_bytes(3));
$report = array(
    'id' => $id,
    'receivedAt' => date('c'),
    'status' => 'new',
    'description' => $description,
    'steps' => bugreport_select_string($data, 'steps', 20000),
    'contact' => bugreport_select_string($data, 'contact', 500),
    'modelName' => bugreport_select_string($data, 'modelName', 500),
    'modelIncluded' => $modelIncluded,
    'model' => $modelIncluded ? $model : '',
    'versionSha' => bugreport_select_string($data, 'versionSha', 120),
    'versionDate' => bugreport_select_string($data, 'versionDate', 120),
    'distribution' => bugreport_select_string($data, 'distribution', 200),
    'url' => bugreport_select_string($data, 'url', 1500),
    'userAgent' => bugreport_select_string($data, 'userAgent', 1500),
    'language' => bugreport_select_string($data, 'language', 80),
    'screen' => bugreport_select_string($data, 'screen', 100),
);

$dir = bugreport_reports_dir('new');
$path = $dir . '/' . $id . '.json';
$json = json_encode($report, JSON_PRETTY_PRINT | JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
if ($json === false || @file_put_contents($path, $json . "\n", LOCK_EX) === false) {
    http_response_code(500);
    echo json_encode(array('ok' => false, 'error' => 'storage'));
    exit;
}
@chmod($path, 0600);

if (is_array($config)) {
    bugreport_mail_notify($config, $report);
}

echo json_encode(array('ok' => true, 'id' => $id));
