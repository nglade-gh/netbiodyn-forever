<?php
/**
 * Shared helpers of the NetBioDyn bug-report service.
 *
 * Deployment (for example on VirtuLab, while NetBioDyn itself is static on La Forge):
 *   web folder/report.php, admin.php, common.php   (public endpoints)
 *   private data directory outside the web root   (config.json, reports/, rate/, salt.txt)
 *
 * The private data directory is chosen by, in order: the BUGREPORT_DATA_DIR environment
 * variable, a bugreport-config.php file placed beside these scripts returning
 * ['data_dir' => '/absolute/private/path'], then the historical php-include/php-includes
 * layouts (local mirror and legacy deployments).
 *
 * Public origins allowed to POST a report across sites (CORS) are listed in
 * config.json → allowed_origins, and/or in the BUGREPORT_ALLOWED_ORIGINS environment
 * variable (comma-separated exact origins scheme://host[:port]).
 */

function bugreport_data_dir() {
    $env = getenv('BUGREPORT_DATA_DIR');
    if ($env !== false && $env !== '') {
        return rtrim($env, '/');
    }
    $override = __DIR__ . '/bugreport-config.php';
    if (is_file($override)) {
        $cfg = include $override;
        if (is_array($cfg) && !empty($cfg['data_dir'])) {
            return rtrim($cfg['data_dir'], '/');
        }
    }
    $candidates = array(
        dirname(__DIR__, 2) . '/php-include/netbiodyn-bugreport',
        dirname(__DIR__, 2) . '/php-includes/netbiodyn-bugreport',
        dirname(__DIR__) . '/php-include/netbiodyn-bugreport',
        dirname(__DIR__) . '/php-includes/netbiodyn-bugreport',
    );
    $existing = null;
    foreach ($candidates as $dir) {
        if (is_file($dir . '/config.json')) {
            return $dir;
        }
        if ($existing === null && is_dir($dir)) {
            $existing = $dir;
        }
    }
    return $existing !== null ? $existing : $candidates[0];
}

function bugreport_ensure_dir($dir) {
    if (!is_dir($dir)) {
        @mkdir($dir, 0700, true);
    }
    return is_dir($dir);
}

function bugreport_config_file() {
    return bugreport_data_dir() . '/config.json';
}

function bugreport_load_config() {
    $file = bugreport_config_file();
    if (!is_file($file)) {
        return null;
    }
    $raw = @file_get_contents($file);
    if ($raw === false) {
        return null;
    }
    $config = json_decode($raw, true);
    if (!is_array($config)) {
        return null;
    }
    if (!isset($config['admins']) || !is_array($config['admins'])) {
        $config['admins'] = array();
    }
    if (!isset($config['notify']) || !is_array($config['notify'])) {
        $config['notify'] = array();
    }
    return $config;
}

function bugreport_save_config($config) {
    $file = bugreport_config_file();
    if (!bugreport_ensure_dir(dirname($file))) {
        return false;
    }
    $json = json_encode($config, JSON_PRETTY_PRINT | JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
    if ($json === false) {
        return false;
    }
    $tmp = $file . '.' . bin2hex(random_bytes(4)) . '.tmp';
    if (@file_put_contents($tmp, $json . "\n", LOCK_EX) === false) {
        return false;
    }
    @chmod($tmp, 0600);
    if (!@rename($tmp, $file)) {
        @unlink($tmp);
        return false;
    }
    return true;
}

function bugreport_reports_dir($status) {
    $dir = bugreport_data_dir() . '/reports/' . ($status === 'done' ? 'done' : 'new');
    bugreport_ensure_dir($dir);
    return $dir;
}

function bugreport_h($value) {
    return htmlspecialchars((string) $value, ENT_QUOTES, 'UTF-8');
}

function bugreport_valid_email($email) {
    return is_string($email) && filter_var($email, FILTER_VALIDATE_EMAIL) !== false;
}

function bugreport_select_string($data, $key, $max) {
    if (!isset($data[$key]) || !is_string($data[$key])) {
        return '';
    }
    $value = str_replace("\0", '', trim($data[$key]));
    if (strlen($value) > $max) {
        $value = substr($value, 0, $max);
    }
    return $value;
}

function bugreport_salt() {
    $dir = bugreport_data_dir();
    bugreport_ensure_dir($dir);
    $file = $dir . '/salt.txt';
    if (is_file($file)) {
        $salt = trim((string) @file_get_contents($file));
        if ($salt !== '') {
            return $salt;
        }
    }
    $salt = bin2hex(random_bytes(16));
    @file_put_contents($file, $salt . "\n", LOCK_EX);
    @chmod($file, 0600);
    return $salt;
}

function bugreport_client_hash() {
    $ip = isset($_SERVER['REMOTE_ADDR']) ? (string) $_SERVER['REMOTE_ADDR'] : 'unknown';
    return hash('sha256', bugreport_salt() . ':' . $ip);
}

/** At most $max submissions per $window seconds for one client. */
function bugreport_rate_allowed($max = 5, $window = 3600) {
    $dir = bugreport_data_dir() . '/rate';
    if (!bugreport_ensure_dir($dir)) {
        return true;
    }
    $file = $dir . '/' . bugreport_client_hash() . '.json';
    $now = time();
    $times = array();
    if (is_file($file)) {
        $decoded = json_decode((string) @file_get_contents($file), true);
        if (is_array($decoded)) {
            $times = $decoded;
        }
    }
    $kept = array();
    foreach ($times as $time) {
        if (is_numeric($time) && (int) $time > $now - $window) {
            $kept[] = (int) $time;
        }
    }
    if (count($kept) >= $max) {
        return false;
    }
    $kept[] = $now;
    @file_put_contents($file, json_encode($kept), LOCK_EX);
    @chmod($file, 0600);
    return true;
}

function bugreport_find_report($id) {
    if (!is_string($id) || !preg_match('/^[A-Za-z0-9_.-]+$/', $id)) {
        return null;
    }
    foreach (array('new', 'done') as $status) {
        $file = bugreport_reports_dir($status) . '/' . $id . '.json';
        if (is_file($file)) {
            return array('path' => $file, 'status' => $status, 'id' => $id);
        }
    }
    return null;
}

function bugreport_request_scheme() {
    if (!empty($_SERVER['HTTP_X_FORWARDED_PROTO'])) {
        $forwarded = strtolower(trim(explode(',', (string) $_SERVER['HTTP_X_FORWARDED_PROTO'])[0]));
        if ($forwarded === 'http' || $forwarded === 'https') {
            return $forwarded;
        }
    }
    return (!empty($_SERVER['HTTPS']) && $_SERVER['HTTPS'] !== 'off') ? 'https' : 'http';
}

/** Exact origin scheme://host[:port], lowercase, no path; '' when invalid. */
function bugreport_normalize_origin($origin) {
    if (!is_string($origin)) {
        return '';
    }
    $origin = trim($origin);
    if ($origin === '') {
        return '';
    }
    $parts = parse_url($origin);
    if (!is_array($parts) || empty($parts['scheme']) || empty($parts['host'])) {
        return '';
    }
    if (isset($parts['path']) && $parts['path'] !== '' && $parts['path'] !== '/') {
        return '';
    }
    if (isset($parts['query']) || isset($parts['fragment']) || isset($parts['user']) || isset($parts['pass'])) {
        return '';
    }
    $scheme = strtolower($parts['scheme']);
    if ($scheme !== 'http' && $scheme !== 'https') {
        return '';
    }
    return $scheme . '://' . strtolower($parts['host']) . (isset($parts['port']) ? ':' . (int) $parts['port'] : '');
}

function bugreport_allowed_origins($config) {
    $origins = array();
    if (is_array($config) && !empty($config['allowed_origins']) && is_array($config['allowed_origins'])) {
        $origins = $config['allowed_origins'];
    }
    $env = getenv('BUGREPORT_ALLOWED_ORIGINS');
    if ($env !== false && trim($env) !== '') {
        $origins = array_merge($origins, explode(',', $env));
    }
    $result = array();
    foreach ($origins as $origin) {
        $normalized = bugreport_normalize_origin($origin);
        if ($normalized !== '' && !in_array($normalized, $result, true)) {
            $result[] = $normalized;
        }
    }
    return $result;
}

/**
 * Decides whether the request Origin may call report.php.
 * Returns ['allowed' => bool, 'origin' => normalized origin or null].
 * No Origin header (curl, server-to-server, local proxy) is allowed.
 */
function bugreport_cors_decision($config) {
    $raw = isset($_SERVER['HTTP_ORIGIN']) ? (string) $_SERVER['HTTP_ORIGIN'] : '';
    if (trim($raw) === '') {
        return array('allowed' => true, 'origin' => null);
    }
    $origin = bugreport_normalize_origin($raw);
    if ($origin === '') {
        return array('allowed' => false, 'origin' => null);
    }
    if (in_array($origin, bugreport_allowed_origins($config), true)) {
        return array('allowed' => true, 'origin' => $origin);
    }
    $host = isset($_SERVER['HTTP_HOST']) ? strtolower((string) $_SERVER['HTTP_HOST']) : '';
    if ($host !== '' && bugreport_normalize_origin(bugreport_request_scheme() . '://' . $host) === $origin) {
        return array('allowed' => true, 'origin' => $origin);
    }
    return array('allowed' => false, 'origin' => $origin);
}

function bugreport_cors_headers($decision) {
    header('Vary: Origin');
    if (!empty($decision['allowed']) && !empty($decision['origin'])) {
        header('Access-Control-Allow-Origin: ' . $decision['origin']);
        header('Access-Control-Allow-Methods: POST, OPTIONS');
        header('Access-Control-Allow-Headers: Content-Type');
        header('Access-Control-Max-Age: 600');
    }
}

function bugreport_admin_url($config) {
    if (!empty($config['admin_url'])) {
        return $config['admin_url'];
    }
    $host = isset($_SERVER['HTTP_HOST']) ? $_SERVER['HTTP_HOST'] : 'localhost';
    $dir = isset($_SERVER['SCRIPT_NAME']) ? rtrim(dirname($_SERVER['SCRIPT_NAME']), '/') : '';
    return bugreport_request_scheme() . '://' . $host . $dir . '/admin.php';
}

function bugreport_mail_notify($config, $report) {
    $notify = isset($config['notify']) && is_array($config['notify']) ? $config['notify'] : array();
    $notify = array_values(array_filter($notify, 'bugreport_valid_email'));
    if (count($notify) === 0) {
        return false;
    }
    $from = isset($config['mail_from']) && bugreport_valid_email($config['mail_from'])
        ? $config['mail_from']
        : 'netbiodyn-bugs@' . (isset($_SERVER['HTTP_HOST']) ? preg_replace('/[^A-Za-z0-9.-]/', '', $_SERVER['HTTP_HOST']) : 'localhost');
    $model = $report['modelName'] !== '' ? $report['modelName'] : '(unnamed)';
    $subject = '[NetBioDyn] Signalement ' . $report['id'] . ' - ' . preg_replace('/[^\x20-\x7E]/', '?', $model);
    $body = "Nouveau signalement de bug NetBioDyn\n";
    $body .= "ID : " . $report['id'] . "\n";
    $body .= "Reçu : " . $report['receivedAt'] . "\n";
    $body .= "Modèle : " . $model . "\n";
    $body .= "Version : " . $report['versionSha'] . " (" . $report['versionDate'] . ")\n";
    $body .= "Modèle joint : " . ($report['modelIncluded'] ? 'oui' : 'non') . "\n";
    $body .= "Contact : " . ($report['contact'] !== '' ? $report['contact'] : '(non renseigné)') . "\n\n";
    $body .= "Description :\n" . $report['description'] . "\n\n";
    if ($report['steps'] !== '') {
        $body .= "Étapes / attendu / obtenu :\n" . $report['steps'] . "\n\n";
    }
    $body .= "Technique :\n";
    $body .= "URL : " . $report['url'] . "\n";
    $body .= "Navigateur : " . $report['userAgent'] . "\n";
    $body .= "Langue : " . $report['language'] . "\n";
    $body .= "Fenêtre : " . $report['screen'] . "\n\n";
    $body .= "Consulter : " . bugreport_admin_url($config) . "?id=" . urlencode($report['id']) . "\n";
    $headers = 'From: ' . $from . "\r\n";
    $headers .= 'Content-Type: text/plain; charset=UTF-8' . "\r\n";
    $headers .= 'MIME-Version: 1.0' . "\r\n";
    if (bugreport_valid_email($report['contact'])) {
        $headers .= 'Reply-To: ' . $report['contact'] . "\r\n";
    }
    return @mail(implode(', ', $notify), $subject, $body, $headers);
}
