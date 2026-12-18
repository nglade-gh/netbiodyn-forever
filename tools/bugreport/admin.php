<?php
/**
 * Private administration of the NetBioDyn bug reports.
 *
 * Login uses the accounts stored in config.json (password_hash / password_verify).
 * From this page the administrators can read reports, mark them as handled and add
 * co-administrators and notification recipients.
 */

$secureCookie = (!empty($_SERVER['HTTPS']) && $_SERVER['HTTPS'] !== 'off');
session_set_cookie_params(0, '/', '', $secureCookie, true);
@ini_set('session.cookie_samesite', 'Lax');
@ini_set('session.use_strict_mode', '1');
session_start();

require __DIR__ . '/common.php';

function admin_csrf() {
    if (empty($_SESSION['csrf'])) {
        $_SESSION['csrf'] = bin2hex(random_bytes(24));
    }
    return $_SESSION['csrf'];
}

function admin_csrf_field() {
    return '<input type="hidden" name="csrf" value="' . bugreport_h(admin_csrf()) . '">';
}

function admin_redirect($url) {
    header('Location: ' . $url);
    exit;
}

function admin_flash($message, $error = false) {
    $_SESSION['flash'] = array('message' => $message, 'error' => $error);
}

function admin_find_account($config, $username) {
    foreach ($config['admins'] as $index => $admin) {
        if (isset($admin['username']) && $admin['username'] === $username) {
            return $index;
        }
    }
    return null;
}

function admin_is_super($admin) {
    return is_array($admin) && !empty($admin['superadmin']);
}

/** Second factor: send a six-digit code to the e-mail address of the account. */
function admin_send_code_email($config, $email, $code) {
    if (!bugreport_valid_email($email)) {
        return false;
    }
    $from = isset($config['mail_from']) && bugreport_valid_email($config['mail_from'])
        ? $config['mail_from']
        : 'netbiodyn-bugs@' . (isset($_SERVER['HTTP_HOST']) ? preg_replace('/[^A-Za-z0-9.-]/', '', $_SERVER['HTTP_HOST']) : 'localhost');
    $subject = '[NetBioDyn] Code de connexion administration';
    $body = "Connexion à l'administration des signalements NetBioDyn\n\n";
    $body .= "Code de vérification : " . $code . "\n\n";
    $body .= "Valable 10 minutes, utilisable une seule fois.\n";
    $body .= "Si vous n'êtes pas à l'origine de cette demande, changez votre mot de passe.\n";
    $headers = 'From: ' . $from . "\r\n";
    $headers .= 'Content-Type: text/plain; charset=UTF-8' . "\r\n";
    $headers .= 'MIME-Version: 1.0' . "\r\n";
    return @mail($email, $subject, $body, $headers);
}

/** Starts a pending two-factor login (code stored hashed in the session, 10 min). */
function admin_start_pending($config, $admin) {
    $code = (string) random_int(100000, 999999);
    $_SESSION['bugreport_pending'] = array(
        'username' => $admin['username'],
        'email' => isset($admin['email']) ? $admin['email'] : '',
        'codeHash' => hash('sha256', $code),
        'expires' => time() + 600,
        'attempts' => 0,
        'sentAt' => time(),
    );
    return admin_send_code_email($config, isset($admin['email']) ? $admin['email'] : '', $code);
}

/** Maximum login attempts per client during 15 minutes. */
function admin_rate_allowed($max = 10, $window = 900) {
    $dir = bugreport_data_dir() . '/rate-login';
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

function admin_load_reports() {
    $reports = array();
    foreach (array('new', 'done') as $status) {
        $files = glob(bugreport_reports_dir($status) . '/*.json');
        if ($files === false) {
            continue;
        }
        foreach ($files as $file) {
            $report = json_decode((string) @file_get_contents($file), true);
            if (is_array($report)) {
                $report['_status'] = $status;
                $reports[] = $report;
            }
        }
    }
    usort($reports, function ($a, $b) {
        return strcmp((string) ($b['receivedAt'] ?? ''), (string) ($a['receivedAt'] ?? ''));
    });
    return $reports;
}

function admin_page_start($title) {
    header('Content-Type: text/html; charset=utf-8');
    echo '<!doctype html><html lang="fr"><head><meta charset="utf-8">';
    echo '<meta name="viewport" content="width=device-width, initial-scale=1">';
    echo '<title>' . bugreport_h($title) . '</title>';
    echo '<style>';
    echo 'body{font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;margin:0;background:#f5f5f5;color:#222}';
    echo 'header{background:#2b2b3d;color:#fff;padding:12px 20px;display:flex;justify-content:space-between;align-items:center}';
    echo 'header a{color:#fff;text-decoration:none;margin-left:14px}';
    echo 'main{max-width:1100px;margin:20px auto;padding:0 16px}';
    echo 'section{background:#fff;border-radius:6px;padding:16px 20px;margin-bottom:18px;box-shadow:0 1px 3px rgba(0,0,0,.08)}';
    echo 'h1{font-size:1.35rem;margin:0 0 12px}h2{font-size:1.1rem;margin:0 0 10px}h3{font-size:1rem;margin:18px 0 8px}';
    echo 'table{width:100%;border-collapse:collapse;font-size:.92rem}th,td{text-align:left;padding:6px 8px;border-bottom:1px solid #e5e5e5;vertical-align:top}';
    echo 'th{background:#f0f0f4}.tag{display:inline-block;padding:1px 7px;border-radius:10px;font-size:.78rem;background:#e8e8ff;color:#2d2d7a}';
    echo '.tag.done{background:#e0f5e6;color:#1d6b35}.muted{color:#666;font-size:.88rem}';
    echo '.error{background:#ffe6e6;border:1px solid #f0a0a0;padding:8px 10px;border-radius:4px;margin-bottom:12px}';
    echo '.ok{background:#e6ffe9;border:1px solid #9be0a8;padding:8px 10px;border-radius:4px;margin-bottom:12px}';
    echo 'pre{white-space:pre-wrap;word-break:break-word;background:#fafafa;border:1px solid #e5e5e5;padding:10px;border-radius:4px;max-height:420px;overflow:auto;font-size:.85rem}';
    echo 'label{display:block;margin:8px 0 2px;font-weight:600;font-size:.9rem}';
    echo 'input[type=text],input[type=email],input[type=password],textarea{width:100%;box-sizing:border-box;padding:6px 8px;border:1px solid #ccc;border-radius:4px;font-family:inherit}';
    echo 'button{background:#2b2b3d;color:#fff;border:0;border-radius:4px;padding:7px 12px;cursor:pointer;margin-top:8px}';
    echo 'button.danger{background:#a52c2c}button.small{padding:3px 8px;font-size:.8rem;margin-top:0}';
    echo 'form.inline{display:inline}';
    echo '</style></head><body>';
}

function admin_page_header($loggedUser) {
    echo '<header><strong>NetBioDyn — signalements de bug</strong><span>';
    if ($loggedUser !== null) {
        echo '<span>Connecté : ' . bugreport_h($loggedUser) . '</span>';
        echo '<form class="inline" method="post" action="admin.php">' . admin_csrf_field()
            . '<input type="hidden" name="action" value="logout">'
            . '<a href="#" onclick="this.closest(\'form\').submit();return false;">Se déconnecter</a></form>';
    }
    echo '</span></header><main>';
}

function admin_page_end() {
    echo '</main></body></html>';
}

function admin_show_flash() {
    if (!empty($_SESSION['flash'])) {
        $flash = $_SESSION['flash'];
        unset($_SESSION['flash']);
        $class = !empty($flash['error']) ? 'error' : 'ok';
        echo '<div class="' . $class . '">' . bugreport_h($flash['message']) . '</div>';
    }
}

$dataDir = bugreport_data_dir();
$config = bugreport_load_config();
$loggedUser = isset($_SESSION['bugreport_admin']) ? $_SESSION['bugreport_admin'] : null;

// Idle timeout for an authenticated session (one hour without activity).
if ($loggedUser !== null) {
    $lastActivity = isset($_SESSION['bugreport_admin_at']) ? (int) $_SESSION['bugreport_admin_at'] : 0;
    if ($lastActivity === 0 || time() - $lastActivity > 3600) {
        unset($_SESSION['bugreport_admin'], $_SESSION['bugreport_admin_at']);
        $loggedUser = null;
        admin_flash('Session expirée. Reconnectez-vous.', true);
    } else {
        $_SESSION['bugreport_admin_at'] = time();
    }
}

// --------------------------------------------------------------- POST actions
if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    if (!hash_equals($_SESSION['csrf'] ?? '', $_POST['csrf'] ?? '')) {
        http_response_code(400);
        exit('Jeton de sécurité invalide.');
    }
    $action = isset($_POST['action']) ? $_POST['action'] : '';

    if ($action === 'login') {
        if (!admin_rate_allowed()) {
            admin_flash('Trop de tentatives de connexion. Réessayez plus tard.', true);
            admin_redirect('admin.php');
        }
        $username = isset($_POST['username']) ? trim((string) $_POST['username']) : '';
        $password = isset($_POST['password']) ? (string) $_POST['password'] : '';
        $index = is_array($config) ? admin_find_account($config, $username) : null;
        if ($index !== null && password_verify($password, (string) $config['admins'][$index]['passwordHash'])) {
            $admin = $config['admins'][$index];
            if (admin_start_pending($config, $admin)) {
                admin_flash('Un code de vérification a été envoyé à l\'adresse e-mail du compte.');
                admin_redirect('admin.php');
            }
            unset($_SESSION['bugreport_pending']);
            admin_flash('Impossible d\'envoyer le code de vérification par e-mail. Réessayez plus tard.', true);
            admin_redirect('admin.php');
        }
        admin_flash('Identifiant ou mot de passe incorrect.', true);
        admin_redirect('admin.php');
    }

    if ($action === 'verify_code') {
        $pending = isset($_SESSION['bugreport_pending']) ? $_SESSION['bugreport_pending'] : null;
        if (!is_array($pending)) {
            admin_flash('Session de connexion expirée. Recommencez.', true);
            admin_redirect('admin.php');
        }
        if (time() > (int) $pending['expires']) {
            unset($_SESSION['bugreport_pending']);
            admin_flash('Code expiré. Recommencez la connexion.', true);
            admin_redirect('admin.php');
        }
        if ((int) $pending['attempts'] >= 5) {
            unset($_SESSION['bugreport_pending']);
            admin_flash('Trop d\'essais. Recommencez la connexion.', true);
            admin_redirect('admin.php');
        }
        $code = isset($_POST['code']) ? preg_replace('/\D/', '', (string) $_POST['code']) : '';
        if (hash_equals((string) $pending['codeHash'], hash('sha256', $code))) {
            $username = (string) $pending['username'];
            unset($_SESSION['bugreport_pending']);
            session_regenerate_id(true);
            $_SESSION['bugreport_admin'] = $username;
            $_SESSION['bugreport_admin_at'] = time();
            $loggedUser = $username;
            admin_redirect('admin.php');
        }
        $_SESSION['bugreport_pending']['attempts'] = (int) $pending['attempts'] + 1;
        admin_flash('Code de vérification incorrect.', true);
        admin_redirect('admin.php');
    }

    if ($action === 'resend_code') {
        $pending = isset($_SESSION['bugreport_pending']) ? $_SESSION['bugreport_pending'] : null;
        if (!is_array($pending) || time() - (int) $pending['sentAt'] < 30) {
            admin_flash('Patientez avant de demander un nouveau code.', true);
            admin_redirect('admin.php');
        }
        $index = is_array($config) ? admin_find_account($config, (string) $pending['username']) : null;
        if ($index !== null && admin_start_pending($config, $config['admins'][$index])) {
            admin_flash('Un nouveau code a été envoyé.');
            admin_redirect('admin.php');
        }
        $_SESSION['bugreport_pending'] = $pending;
        admin_flash('Impossible d\'envoyer le code de vérification.', true);
        admin_redirect('admin.php');
    }

    if ($action === 'cancel_login') {
        unset($_SESSION['bugreport_pending']);
        admin_redirect('admin.php');
    }

    if ($action === 'logout') {
        $_SESSION = array();
        session_destroy();
        admin_redirect('admin.php');
    }

    if ($loggedUser === null || !is_array($config) || admin_find_account($config, $loggedUser) === null) {
        http_response_code(403);
        exit('Accès refusé.');
    }

    switch ($action) {
        case 'mark_done':
        case 'mark_new':
            $id = isset($_POST['id']) ? (string) $_POST['id'] : '';
            $found = bugreport_find_report($id);
            if ($found !== null) {
                $target = bugreport_reports_dir($action === 'mark_done' ? 'done' : 'new') . '/' . $id . '.json';
                if (@rename($found['path'], $target)) {
                    admin_flash($action === 'mark_done' ? 'Signalement marqué comme traité.' : 'Signalement remis dans les nouveaux.');
                } else {
                    admin_flash('Déplacement du fichier impossible.', true);
                }
            }
            admin_redirect('admin.php' . (isset($_POST['return_id']) && $_POST['return_id'] !== '' ? '?id=' . urlencode((string) $_POST['return_id']) : ''));

        case 'delete_report':
            $id = isset($_POST['id']) ? (string) $_POST['id'] : '';
            $found = bugreport_find_report($id);
            if ($found !== null) {
                if (@unlink($found['path'])) {
                    admin_flash('Signalement supprimé.');
                } else {
                    admin_flash('Suppression du fichier impossible.', true);
                }
            }
            admin_redirect('admin.php');

        case 'delete_done':
            $deleted = 0;
            $files = glob(bugreport_reports_dir('done') . '/*.json');
            if ($files === false) {
                $files = array();
            }
            foreach ($files as $file) {
                if (@unlink($file)) {
                    $deleted++;
                }
            }
            admin_flash($deleted . ' signalement(s) traité(s) supprimé(s).');
            admin_redirect('admin.php');

        case 'delete_all':
            $deleted = 0;
            foreach (array('new', 'done') as $status) {
                $files = glob(bugreport_reports_dir($status) . '/*.json');
                if ($files === false) {
                    $files = array();
                }
                foreach ($files as $file) {
                    if (@unlink($file)) {
                        $deleted++;
                    }
                }
            }
            admin_flash($deleted . ' signalement(s) supprimé(s).');
            admin_redirect('admin.php');

        case 'change_email':
            $email = isset($_POST['email']) ? trim((string) $_POST['email']) : '';
            $index = admin_find_account($config, $loggedUser);
            if (!bugreport_valid_email($email)) {
                admin_flash('Adresse e-mail invalide.', true);
            } elseif ($index === null) {
                admin_flash('Compte introuvable.', true);
            } else {
                $oldEmail = isset($config['admins'][$index]['email']) ? (string) $config['admins'][$index]['email'] : '';
                $config['admins'][$index]['email'] = $email;
                if ($oldEmail !== '' && $oldEmail !== $email && in_array($oldEmail, $config['notify'], true)) {
                    $kept = array();
                    foreach ($config['notify'] as $item) {
                        $kept[] = ($item === $oldEmail) ? $email : $item;
                    }
                    $config['notify'] = array_values(array_unique($kept));
                }
                $saved = bugreport_save_config($config);
                admin_flash($saved ? 'Adresse e-mail mise à jour. Le prochain code de connexion sera envoyé à cette adresse.' : 'Écriture de la configuration impossible.', !$saved);
            }
            admin_redirect('admin.php');

        case 'change_password':
            $current = isset($_POST['current_password']) ? (string) $_POST['current_password'] : '';
            $new = isset($_POST['new_password']) ? (string) $_POST['new_password'] : '';
            $confirm = isset($_POST['confirm_password']) ? (string) $_POST['confirm_password'] : '';
            $index = admin_find_account($config, $loggedUser);
            if ($index === null) {
                admin_flash('Compte introuvable.', true);
            } elseif (!password_verify($current, (string) $config['admins'][$index]['passwordHash'])) {
                admin_flash('Mot de passe actuel incorrect.', true);
            } elseif (strlen($new) < 8) {
                admin_flash('Le nouveau mot de passe doit faire au moins 8 caractères.', true);
            } elseif ($new !== $confirm) {
                admin_flash('Les deux nouveaux mots de passe diffèrent.', true);
            } else {
                $config['admins'][$index]['passwordHash'] = password_hash($new, PASSWORD_DEFAULT);
                $saved = bugreport_save_config($config);
                admin_flash($saved ? 'Mot de passe mis à jour.' : 'Écriture de la configuration impossible.', !$saved);
            }
            admin_redirect('admin.php');

        case 'add_admin':
            $username = isset($_POST['username']) ? trim((string) $_POST['username']) : '';
            $name = isset($_POST['name']) ? trim((string) $_POST['name']) : '';
            $email = isset($_POST['email']) ? trim((string) $_POST['email']) : '';
            $password = isset($_POST['password']) ? (string) $_POST['password'] : '';
            if (!preg_match('/^[A-Za-z0-9_.-]{2,32}$/', $username)) {
                admin_flash('Identifiant invalide (2 à 32 caractères parmi lettres, chiffres, . _ -).', true);
            } elseif (admin_find_account($config, $username) !== null) {
                admin_flash('Cet identifiant existe déjà.', true);
            } elseif (strlen($password) < 8) {
                admin_flash('Le mot de passe doit faire au moins 8 caractères.', true);
            } elseif (!bugreport_valid_email($email)) {
                admin_flash('Une adresse e-mail valide est obligatoire : elle reçoit le code de connexion.', true);
            } else {
                $config['admins'][] = array(
                    'username' => $username,
                    'name' => $name !== '' ? $name : $username,
                    'email' => $email,
                    'passwordHash' => password_hash($password, PASSWORD_DEFAULT),
                );
                if (!empty($_POST['notify']) && !in_array($email, $config['notify'], true)) {
                    $config['notify'][] = $email;
                }
                if (bugreport_save_config($config)) {
                    admin_flash('Administrateur ajouté : ' . $username . '.');
                } else {
                    admin_flash('Écriture de la configuration impossible.', true);
                }
            }
            admin_redirect('admin.php');

        case 'remove_admin':
            $username = isset($_POST['username']) ? (string) $_POST['username'] : '';
            $targetIndex = admin_find_account($config, $username);
            if ($username === $loggedUser) {
                admin_flash('Vous ne pouvez pas supprimer votre propre compte.', true);
            } elseif ($targetIndex === null) {
                admin_flash('Compte introuvable.', true);
            } elseif (admin_is_super($config['admins'][$targetIndex])) {
                admin_flash('Superadministrateur immuable : suppression impossible.', true);
            } elseif (count($config['admins']) <= 1) {
                admin_flash('Il doit rester au moins un administrateur.', true);
            } else {
                $kept = array();
                foreach ($config['admins'] as $admin) {
                    if ($admin['username'] !== $username) {
                        $kept[] = $admin;
                    }
                }
                $config['admins'] = $kept;
                $saved = bugreport_save_config($config);
                admin_flash($saved ? 'Administrateur supprimé : ' . $username . '.' : 'Écriture de la configuration impossible.', !$saved);
            }
            admin_redirect('admin.php');

        case 'add_notify':
            $email = isset($_POST['email']) ? trim((string) $_POST['email']) : '';
            if (!bugreport_valid_email($email)) {
                admin_flash('Adresse e-mail invalide.', true);
            } elseif (in_array($email, $config['notify'], true)) {
                admin_flash('Cette adresse reçoit déjà les notifications.', true);
            } else {
                $config['notify'][] = $email;
                $saved = bugreport_save_config($config);
                admin_flash($saved ? 'Adresse de notification ajoutée : ' . $email . '.' : 'Écriture de la configuration impossible.', !$saved);
            }
            admin_redirect('admin.php');

        case 'remove_notify':
            $email = isset($_POST['email']) ? (string) $_POST['email'] : '';
            $kept = array();
            foreach ($config['notify'] as $item) {
                if ($item !== $email) {
                    $kept[] = $item;
                }
            }
            $config['notify'] = $kept;
            $saved = bugreport_save_config($config);
            admin_flash($saved ? 'Adresse de notification supprimée.' : 'Écriture de la configuration impossible.', !$saved);
            admin_redirect('admin.php');

        default:
            admin_redirect('admin.php');
    }
}

// --------------------------------------------------------------- GET actions
$isLoggedIn = ($loggedUser !== null && is_array($config) && admin_find_account($config, $loggedUser) !== null);

if (isset($_GET['export'])) {
    if (!$isLoggedIn) {
        http_response_code(403);
        exit('Accès refusé.');
    }
    $payload = json_encode(
        array('exportedAt' => date('c'), 'reports' => admin_load_reports()),
        JSON_PRETTY_PRINT | JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES
    );
    header('Content-Type: application/json; charset=utf-8');
    header('Content-Disposition: attachment; filename="netbiodyn-bug-reports-' . date('Ymd-Hi') . '.json"');
    echo $payload;
    exit;
}

if (isset($_GET['download']) && isset($_GET['id'])) {
    if (!$isLoggedIn) {
        http_response_code(403);
        exit('Accès refusé.');
    }
    $found = bugreport_find_report((string) $_GET['id']);
    if ($found === null) {
        http_response_code(404);
        exit('Signalement introuvable.');
    }
    $content = (string) @file_get_contents($found['path']);
    header('Content-Type: application/json; charset=utf-8');
    header('Content-Disposition: attachment; filename="bug-report-' . $found['id'] . '.json"');
    echo $content;
    exit;
}

if (isset($_GET['download_model']) && isset($_GET['id'])) {
    if (!$isLoggedIn) {
        http_response_code(403);
        exit('Accès refusé.');
    }
    $found = bugreport_find_report((string) $_GET['id']);
    if ($found !== null) {
        $report = json_decode((string) @file_get_contents($found['path']), true);
        if (is_array($report) && !empty($report['modelIncluded']) && isset($report['model']) && $report['model'] !== '') {
            $name = trim((string) $report['modelName']);
            $name = preg_replace('/[^A-Za-z0-9_.-]+/', '_', $name);
            if ($name === '') {
                $name = 'model';
            }
            header('Content-Type: application/octet-stream; charset=utf-8');
            header('Content-Disposition: attachment; filename="' . $name . '.nbd2"');
            echo $report['model'];
            exit;
        }
    }
    http_response_code(404);
    exit('Modèle introuvable.');
}

if (!$isLoggedIn) {
    admin_page_start('Connexion — signalements NetBioDyn');
    admin_page_header(null);
    admin_show_flash();
    echo '<section style="max-width:420px;margin:40px auto">';
    $pending = isset($_SESSION['bugreport_pending']) ? $_SESSION['bugreport_pending'] : null;
    if (is_array($pending) && time() <= (int) $pending['expires']) {
        echo '<h1>Vérification</h1>';
        echo '<p class="muted">Un code à 6 chiffres a été envoyé par e-mail à l\'adresse du compte. Il est valable 10 minutes.</p>';
        echo '<form method="post" action="admin.php">' . admin_csrf_field();
        echo '<input type="hidden" name="action" value="verify_code">';
        echo '<label for="code">Code de vérification</label><input type="text" id="code" name="code" inputmode="numeric" autocomplete="one-time-code" maxlength="6" required>';
        echo '<button type="submit">Valider</button></form>';
        echo '<form method="post" action="admin.php" style="margin-top:10px">' . admin_csrf_field();
        echo '<input type="hidden" name="action" value="resend_code">';
        echo '<button type="submit" class="small">Renvoyer un code</button></form>';
        echo '<form method="post" action="admin.php" style="margin-top:6px">' . admin_csrf_field();
        echo '<input type="hidden" name="action" value="cancel_login">';
        echo '<button type="submit" class="small">Annuler</button></form>';
    } else {
        if (is_array($pending) && time() > (int) $pending['expires']) {
            unset($_SESSION['bugreport_pending']);
        }
        echo '<h1>Connexion</h1>';
        if (!is_array($config) || !$config['admins']) {
            echo '<div class="error">Aucun administrateur n\'est configuré : placez un fichier <code>config.json</code> contenant au moins un compte dans le dossier de données privé (<code>php-includes/netbiodyn-bugreport/</code> sur TuxFamily, <code>web/.bugreport-local/php-includes/netbiodyn-bugreport/</code> en local), ou créez le premier compte en ligne de commande avec <code>php setup.php</code> depuis le dossier contenant <code>admin.php</code>.</div>';
        } else {
            echo '<form method="post" action="admin.php">' . admin_csrf_field();
            echo '<input type="hidden" name="action" value="login">';
            echo '<label for="username">Identifiant</label><input type="text" id="username" name="username" autocomplete="username" required>';
            echo '<label for="password">Mot de passe</label><input type="password" id="password" name="password" autocomplete="current-password" required>';
            echo '<button type="submit">Se connecter</button></form>';
        }
    }
    echo '</section>';
    admin_page_end();
    exit;
}

admin_page_start('Signalements de bug — NetBioDyn');
admin_page_header($loggedUser);
admin_show_flash();

// Report detail
if (isset($_GET['id'])) {
    $id = (string) $_GET['id'];
    $found = bugreport_find_report($id);
    echo '<p><a href="admin.php">&larr; Retour à la liste</a></p>';
    if ($found === null) {
        echo '<section><div class="error">Signalement introuvable.</div></section>';
        admin_page_end();
        exit;
    }
    $report = json_decode((string) @file_get_contents($found['path']), true);
    if (!is_array($report)) {
        echo '<section><div class="error">Fichier de signalement illisible.</div></section>';
        admin_page_end();
        exit;
    }
    echo '<section><h1>Signalement ' . bugreport_h($report['id'] ?? $id) . '</h1>';
    echo '<p class="muted">Reçu le ' . bugreport_h($report['receivedAt'] ?? '') . ' — <span class="tag ' . ($found['status'] === 'done' ? 'done' : '') . '">' . ($found['status'] === 'done' ? 'traité' : 'nouveau') . '</span></p>';
    echo '<table>';
    foreach (array(
        'Modèle' => $report['modelName'] ?? '',
        'Version' => ($report['versionSha'] ?? '') . ' (' . ($report['versionDate'] ?? '') . ')',
        'Distribution' => $report['distribution'] ?? '',
        'Contact' => $report['contact'] ?? '',
        'URL' => $report['url'] ?? '',
        'Navigateur' => $report['userAgent'] ?? '',
        'Langue' => $report['language'] ?? '',
        'Fenêtre' => $report['screen'] ?? '',
    ) as $label => $value) {
        echo '<tr><th>' . bugreport_h($label) . '</th><td>' . bugreport_h($value) . '</td></tr>';
    }
    echo '</table>';
    echo '<p><a href="admin.php?id=' . urlencode($id) . '&amp;download=1">Télécharger le signalement (JSON)</a></p>';
    echo '<h3>Description</h3><pre>' . bugreport_h($report['description'] ?? '') . '</pre>';
    if (($report['steps'] ?? '') !== '') {
        echo '<h3>Étapes / attendu / obtenu</h3><pre>' . bugreport_h($report['steps']) . '</pre>';
    }
    if (!empty($report['modelIncluded'])) {
        echo '<h3>Modèle joint</h3>';
        echo '<p><a href="admin.php?id=' . urlencode($id) . '&amp;download_model=1">Télécharger le modèle (.nbd2)</a></p>';
        echo '<details><summary>Voir le JSON du modèle</summary><pre>' . bugreport_h($report['model'] ?? '') . '</pre></details>';
    }
    echo '<form method="post" action="admin.php">' . admin_csrf_field();
    echo '<input type="hidden" name="id" value="' . bugreport_h($id) . '">';
    echo '<input type="hidden" name="return_id" value="' . bugreport_h($id) . '">';
    if ($found['status'] === 'done') {
        echo '<input type="hidden" name="action" value="mark_new"><button type="submit">Marquer comme nouveau</button>';
    } else {
        echo '<input type="hidden" name="action" value="mark_done"><button type="submit">Marquer comme traité</button>';
    }
    echo '</form>';
    echo '<form method="post" action="admin.php" style="margin-top:8px" onsubmit="return confirm(\'Supprimer définitivement ce signalement ?\')">' . admin_csrf_field();
    echo '<input type="hidden" name="action" value="delete_report">';
    echo '<input type="hidden" name="id" value="' . bugreport_h($id) . '">';
    echo '<button type="submit" class="danger">Supprimer ce signalement</button></form>';
    echo '</section>';
    admin_page_end();
    exit;
}

// Mon compte (self-service: own e-mail and password only)
$meIndex = admin_find_account($config, $loggedUser);
$me = $meIndex !== null ? $config['admins'][$meIndex] : null;
if ($me !== null) {
    $meRole = admin_is_super($me) ? 'superadministrateur (immuable)' : 'administrateur';
    echo '<section><h1>Mon compte</h1>';
    echo '<p class="muted">Connecté : ' . bugreport_h($me['username']) . ' — ' . bugreport_h($me['name'] ?? '') . ' — ' . bugreport_h($meRole) . '</p>';
    echo '<h3>Adresse e-mail</h3>';
    echo '<form method="post" action="admin.php" style="display:flex;gap:8px;align-items:center;flex-wrap:wrap">' . admin_csrf_field();
    echo '<input type="hidden" name="action" value="change_email">';
    echo '<input type="email" name="email" value="' . bugreport_h($me['email'] ?? '') . '" required style="max-width:340px">';
    echo '<button type="submit" class="small">Changer l\'adresse e-mail</button></form>';
    echo '<p class="muted">Cette adresse reçoit le code de connexion ; si elle était dans la liste des notifications, elle y est remplacée.</p>';
    echo '<h3>Mot de passe</h3>';
    echo '<form method="post" action="admin.php">' . admin_csrf_field();
    echo '<input type="hidden" name="action" value="change_password">';
    echo '<div style="display:grid;grid-template-columns:1fr 1fr 1fr;gap:12px">';
    echo '<div><label for="current_password">Mot de passe actuel</label><input type="password" id="current_password" name="current_password" autocomplete="current-password" required></div>';
    echo '<div><label for="new_password">Nouveau mot de passe (8 caractères minimum)</label><input type="password" id="new_password" name="new_password" autocomplete="new-password" required></div>';
    echo '<div><label for="confirm_password">Confirmer le nouveau mot de passe</label><input type="password" id="confirm_password" name="confirm_password" autocomplete="new-password" required></div>';
    echo '</div>';
    echo '<button type="submit">Changer le mot de passe</button></form>';
    echo '</section>';
}

// Report list
$reports = admin_load_reports();

$query = isset($_GET['q']) ? trim((string) $_GET['q']) : '';
if ($query !== '') {
    $reports = array_values(array_filter($reports, function ($report) use ($query) {
        $haystack = strtolower(($report['description'] ?? '') . ' ' . ($report['steps'] ?? '') . ' ' . ($report['modelName'] ?? '') . ' ' . ($report['contact'] ?? '') . ' ' . ($report['id'] ?? ''));
        return strpos($haystack, strtolower($query)) !== false;
    }));
}

echo '<section><h1>Signalements (' . count($reports) . ')</h1>';
echo '<form method="get" action="admin.php" style="display:flex;gap:8px;align-items:center;flex-wrap:wrap">';
echo '<input type="text" name="q" value="' . bugreport_h($query) . '" placeholder="Rechercher (modèle, description, contact...)" style="max-width:420px">';
echo '<button type="submit" class="small">Filtrer</button>';
if (isset($_GET['q'])) {
    echo ' <a href="admin.php">Tout afficher</a>';
}
echo '</form>';
echo '<p style="display:flex;gap:10px;flex-wrap:wrap;align-items:center">';
echo '<a href="admin.php?export=all">Télécharger tous les rapports (JSON)</a>';
echo ' <form class="inline" method="post" action="admin.php" onsubmit="return confirm(\'Supprimer tous les signalements traités ?\')">' . admin_csrf_field();
echo '<input type="hidden" name="action" value="delete_done"><button type="submit" class="small danger">Supprimer les traités</button></form>';
echo ' <form class="inline" method="post" action="admin.php" onsubmit="return confirm(\'Supprimer TOUS les signalements (nouveaux et traités) ?\')">' . admin_csrf_field();
echo '<input type="hidden" name="action" value="delete_all"><button type="submit" class="small danger">Supprimer tous</button></form>';
echo '</p>';
if (!$reports) {
    echo '<p class="muted">Aucun signalement pour le moment.</p>';
} else {
    echo '<table><thead><tr><th>Reçu</th><th>Modèle</th><th>Résumé</th><th>Statut</th><th>Version</th><th></th></tr></thead><tbody>';
    foreach ($reports as $report) {
        $summary = trim((string) ($report['description'] ?? ''));
        if (strlen($summary) > 110) {
            $summary = substr($summary, 0, 110) . '…';
        }
        $rid = (string) ($report['id'] ?? '');
        echo '<tr>';
        echo '<td>' . bugreport_h($report['receivedAt'] ?? '') . '</td>';
        echo '<td>' . bugreport_h(($report['modelName'] ?? '') !== '' ? $report['modelName'] : '(sans nom)') . '</td>';
        echo '<td><a href="admin.php?id=' . urlencode($rid) . '">' . bugreport_h($summary) . '</a></td>';
        echo '<td><span class="tag ' . ($report['_status'] === 'done' ? 'done' : '') . '">' . ($report['_status'] === 'done' ? 'traité' : 'nouveau') . '</span></td>';
        echo '<td>' . bugreport_h($report['versionSha'] ?? '') . '</td>';
        echo '<td><form class="inline" method="post" action="admin.php" onsubmit="return confirm(\'Supprimer ce signalement ?\')">' . admin_csrf_field();
        echo '<input type="hidden" name="action" value="delete_report"><input type="hidden" name="id" value="' . bugreport_h($rid) . '">';
        echo '<button type="submit" class="small danger">Supprimer</button></form></td>';
        echo '</tr>';
    }
    echo '</tbody></table>';
}
echo '</section>';

// Admin management
echo '<section><h1>Administrateurs</h1>';
echo '<table><thead><tr><th>Identifiant</th><th>Nom</th><th>E-mail</th><th>Rôle</th><th></th></tr></thead><tbody>';
foreach ($config['admins'] as $admin) {
    $isSuper = admin_is_super($admin);
    echo '<tr><td>' . bugreport_h($admin['username']) . '</td><td>' . bugreport_h($admin['name'] ?? '') . '</td><td>' . bugreport_h($admin['email'] ?? '') . '</td>';
    echo '<td><span class="tag">' . ($isSuper ? 'superadmin' : 'admin') . '</span></td><td>';
    if ($admin['username'] !== $loggedUser && !$isSuper) {
        echo '<form class="inline" method="post" action="admin.php" onsubmit="return confirm(\'Supprimer cet administrateur ?\')">' . admin_csrf_field();
        echo '<input type="hidden" name="action" value="remove_admin">';
        echo '<input type="hidden" name="username" value="' . bugreport_h($admin['username']) . '">';
        echo '<button class="small danger" type="submit">Supprimer</button></form>';
    } elseif ($isSuper && $admin['username'] !== $loggedUser) {
        echo '<span class="muted">immuable</span>';
    } else {
        echo '<span class="muted">vous</span>';
    }
    echo '</td></tr>';
}
echo '</tbody></table>';
echo '<h3>Ajouter un administrateur</h3>';
echo '<p class="muted">Le nouveau compte est un administrateur ordinaire ; il peut être supprimé. Les superadministrateurs définis dans <code>config.json</code> sont immuables.</p>';
echo '<form method="post" action="admin.php">' . admin_csrf_field();
echo '<input type="hidden" name="action" value="add_admin">';
echo '<div style="display:grid;grid-template-columns:1fr 1fr;gap:12px">';
echo '<div><label for="new_username">Identifiant</label><input type="text" id="new_username" name="username" required></div>';
echo '<div><label for="new_name">Nom</label><input type="text" id="new_name" name="name"></div>';
echo '<div><label for="new_email">E-mail (reçoit le code de connexion)</label><input type="email" id="new_email" name="email" required></div>';
echo '<div><label for="new_password">Mot de passe (8 caractères minimum)</label><input type="password" id="new_password" name="password" required></div>';
echo '</div>';
echo '<label style="font-weight:400"><input type="checkbox" name="notify" value="1" checked> Recevoir aussi les notifications par e-mail</label>';
echo '<br><button type="submit">Ajouter l\'administrateur</button></form>';
echo '</section>';

// Notification recipients
echo '<section><h1>Notifications e-mail</h1>';
if (!$config['notify']) {
    echo '<p class="muted">Aucune adresse : aucun e-mail n\'est envoyé (les rapports restent consultables ici).</p>';
} else {
    echo '<table><tbody>';
    foreach ($config['notify'] as $email) {
        echo '<tr><td>' . bugreport_h($email) . '</td><td>';
        echo '<form class="inline" method="post" action="admin.php">' . admin_csrf_field();
        echo '<input type="hidden" name="action" value="remove_notify">';
        echo '<input type="hidden" name="email" value="' . bugreport_h($email) . '">';
        echo '<button class="small danger" type="submit">Retirer</button></form>';
        echo '</td></tr>';
    }
    echo '</tbody></table>';
}
echo '<h3>Ajouter une adresse</h3>';
echo '<form method="post" action="admin.php" style="display:flex;gap:8px;align-items:center;flex-wrap:wrap">' . admin_csrf_field();
echo '<input type="hidden" name="action" value="add_notify">';
echo '<input type="email" name="email" placeholder="adresse@exemple.org" required style="max-width:320px">';
echo '<button type="submit" class="small">Ajouter</button></form>';
echo '</section>';

admin_page_end();
