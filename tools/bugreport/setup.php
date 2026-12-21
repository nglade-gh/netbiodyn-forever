<?php
/**
 * Command-line initialisation of the NetBioDyn bug-report service.
 *
 *   php setup.php --user=nicolas --email=nicolas.glade@gmail.com --name="Nicolas Glade"
 *
 * Creates the private data directory and config.json with the first administrator.
 * Refuses to overwrite an existing configuration unless --force is given.
 * Additional administrators and notification addresses are managed from admin.php.
 */

if (PHP_SAPI !== 'cli') {
    http_response_code(403);
    exit("Ce script s'exécute uniquement en ligne de commande.\n");
}

require __DIR__ . '/common.php';

function setup_arg($name, $default = null) {
    global $argv;
    foreach ($argv as $arg) {
        if (strpos($arg, '--' . $name . '=') === 0) {
            return substr($arg, strlen('--' . $name . '='));
        }
    }
    return $default;
}

function setup_flag($name) {
    global $argv;
    return in_array('--' . $name, $argv, true);
}

function setup_read_secret($prompt) {
    fwrite(STDOUT, $prompt);
    $stty = @shell_exec('stty -g 2>/dev/null');
    if ($stty) {
        @shell_exec('stty -echo');
    }
    $line = fgets(STDIN);
    if ($stty) {
        @shell_exec('stty ' . escapeshellarg(trim($stty)));
        fwrite(STDOUT, "\n");
    }
    return $line === false ? '' : rtrim($line, "\r\n");
}

$dataOverride = setup_arg('data');
if ($dataOverride !== null && $dataOverride !== '') {
    putenv('BUGREPORT_DATA_DIR=' . $dataOverride);
}

$dataDir = bugreport_data_dir();
$configFile = $dataDir . '/config.json';

if (is_file($configFile) && !setup_flag('force')) {
    fwrite(STDERR, "Configuration existante : $configFile\nUtilisez --force pour la remplacer, ou ajoutez les comptes depuis admin.php.\n");
    exit(1);
}

$username = setup_arg('user');
if ($username === null || $username === '') {
    fwrite(STDOUT, 'Identifiant du premier administrateur : ');
    $username = trim((string) fgets(STDIN));
}
if (!preg_match('/^[A-Za-z0-9_.-]{2,32}$/', $username)) {
    fwrite(STDERR, "Identifiant invalide (2 à 32 caractères parmi lettres, chiffres, . _ -).\n");
    exit(1);
}

$email = setup_arg('email');
if ($email === null || $email === '') {
    fwrite(STDOUT, 'Adresse e-mail (notifications) : ');
    $email = trim((string) fgets(STDIN));
}
if (!bugreport_valid_email($email)) {
    fwrite(STDERR, "Adresse e-mail invalide.\n");
    exit(1);
}

$name = setup_arg('name', $username);
$notifyArg = setup_arg('notify');

$password = setup_arg('password');
if ($password === null) {
    $password = setup_read_secret('Mot de passe (8 caractères minimum) : ');
    $confirm = setup_read_secret('Confirmez le mot de passe : ');
    if ($password !== $confirm) {
        fwrite(STDERR, "Les deux mots de passe diffèrent.\n");
        exit(1);
    }
}
if (strlen($password) < 8) {
    fwrite(STDERR, "Le mot de passe doit faire au moins 8 caractères.\n");
    exit(1);
}

if (!bugreport_ensure_dir($dataDir) || !bugreport_ensure_dir($dataDir . '/reports/new') || !bugreport_ensure_dir($dataDir . '/reports/done')) {
    fwrite(STDERR, "Impossible de créer le dossier de données : $dataDir\n");
    exit(1);
}

$allowedArg = setup_arg('allowed-origin');
$allowedOrigins = array();
if ($allowedArg !== null && trim($allowedArg) !== '') {
    foreach (explode(',', $allowedArg) as $item) {
        $normalized = bugreport_normalize_origin($item);
        if ($normalized !== '' && !in_array($normalized, $allowedOrigins, true)) {
            $allowedOrigins[] = $normalized;
        }
    }
}

$mailFromArg = setup_arg('mail-from');
$defaultHost = isset($_SERVER['HTTP_HOST'])
    ? preg_replace('/[^A-Za-z0-9.-]/', '', (string) $_SERVER['HTTP_HOST'])
    : 'localhost';
if ($defaultHost === '') {
    $defaultHost = 'localhost';
}
$mailFrom = ($mailFromArg !== null && bugreport_valid_email($mailFromArg))
    ? $mailFromArg
    : 'netbiodyn-bugs@' . $defaultHost;

$notify = array($email);
if ($notifyArg !== null && $notifyArg !== '') {
    foreach (explode(',', $notifyArg) as $item) {
        $item = trim($item);
        if (bugreport_valid_email($item) && !in_array($item, $notify, true)) {
            $notify[] = $item;
        }
    }
}

$config = array(
    'admins' => array(
        array(
            'username' => $username,
            'name' => $name,
            'email' => $email,
            'passwordHash' => password_hash($password, PASSWORD_DEFAULT),
            'superadmin' => true,
        ),
    ),
    'notify' => $notify,
    'mail_from' => $mailFrom,
    'allowed_origins' => $allowedOrigins,
);

if (!bugreport_save_config($config)) {
    fwrite(STDERR, "Écriture de $configFile impossible.\n");
    exit(1);
}

fwrite(STDOUT, "Configuration écrite : $configFile\n");
fwrite(STDOUT, "Dossier privé : $dataDir\n");
fwrite(STDOUT, "Notifications : " . implode(', ', $notify) . "\n");
fwrite(STDOUT, "Origines CORS autorisées : " . (count($allowedOrigins) ? implode(', ', $allowedOrigins) : '(aucune)') . "\n");
fwrite(STDOUT, "Déposez report.php, admin.php et common.php dans le dossier web du site puis ouvrez admin.php.\n");
