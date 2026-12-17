<?php
/**
 * Private administration of the NetBioDyn bug reports.
 *
 * Login uses the accounts stored in config.json (password_hash / password_verify).
 * From this page the administrators can read reports, mark them as handled and add
 * co-administrators and notification recipients.
 */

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

// --------------------------------------------------------------- POST actions
if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    if (!hash_equals($_SESSION['csrf'] ?? '', $_POST['csrf'] ?? '')) {
        http_response_code(400);
        exit('Jeton de sécurité invalide.');
    }
    $action = isset($_POST['action']) ? $_POST['action'] : '';

    if ($action === 'login') {
        $username = isset($_POST['username']) ? trim((string) $_POST['username']) : '';
        $password = isset($_POST['password']) ? (string) $_POST['password'] : '';
        $ok = false;
        if (is_array($config) && $config['admins']) {
            $index = admin_find_account($config, $username);
            if ($index !== null && password_verify($password, (string) $config['admins'][$index]['passwordHash'])) {
                session_regenerate_id(true);
                $_SESSION['bugreport_admin'] = $username;
                $loggedUser = $username;
                $ok = true;
            }
        }
        if ($ok) {
            admin_redirect('admin.php');
        }
        admin_flash('Identifiant ou mot de passe incorrect.', true);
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
            } elseif ($email !== '' && !bugreport_valid_email($email)) {
                admin_flash('Adresse e-mail invalide.', true);
            } else {
                $config['admins'][] = array(
                    'username' => $username,
                    'name' => $name !== '' ? $name : $username,
                    'email' => $email,
                    'passwordHash' => password_hash($password, PASSWORD_DEFAULT),
                );
                if (!empty($_POST['notify']) && $email !== '' && !in_array($email, $config['notify'], true)) {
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
            if ($username === $loggedUser) {
                admin_flash('Vous ne pouvez pas supprimer votre propre compte.', true);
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
if (isset($_GET['download_model']) && isset($_GET['id'])) {
    if ($loggedUser === null || !is_array($config) || admin_find_account($config, $loggedUser) === null) {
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

if ($loggedUser === null || !is_array($config) || admin_find_account($config, $loggedUser) === null) {
    admin_page_start('Connexion — signalements NetBioDyn');
    admin_page_header(null);
    admin_show_flash();
    echo '<section style="max-width:420px;margin:40px auto">';
    echo '<h1>Connexion</h1>';
    if (!is_array($config) || !$config['admins']) {
        echo '<div class="error">Aucun administrateur n\'est configuré. Lancez <code>php setup.php</code> dans le dossier des scripts sur le serveur.</div>';
    } else {
        echo '<form method="post" action="admin.php">' . admin_csrf_field();
        echo '<input type="hidden" name="action" value="login">';
        echo '<label for="username">Identifiant</label><input type="text" id="username" name="username" autocomplete="username" required>';
        echo '<label for="password">Mot de passe</label><input type="password" id="password" name="password" autocomplete="current-password" required>';
        echo '<button type="submit">Se connecter</button></form>';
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
    echo '</section>';
    admin_page_end();
    exit;
}

// Report list
$reports = array();
foreach (array('new', 'done') as $status) {
    $dir = bugreport_reports_dir($status);
    $files = glob($dir . '/*.json');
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

$query = isset($_GET['q']) ? trim((string) $_GET['q']) : '';
if ($query !== '') {
    $reports = array_values(array_filter($reports, function ($report) use ($query) {
        $haystack = strtolower(($report['description'] ?? '') . ' ' . ($report['steps'] ?? '') . ' ' . ($report['modelName'] ?? '') . ' ' . ($report['contact'] ?? '') . ' ' . ($report['id'] ?? ''));
        return strpos($haystack, strtolower($query)) !== false;
    }));
}

echo '<section><h1>Signalements (' . count($reports) . ')</h1>';
echo '<form method="get" action="admin.php" style="display:flex;gap:8px;align-items:center">';
echo '<input type="text" name="q" value="' . bugreport_h($query) . '" placeholder="Rechercher (modèle, description, contact...)" style="max-width:420px">';
echo '<button type="submit" class="small">Filtrer</button></form>';
if (!$reports) {
    echo '<p class="muted">Aucun signalement pour le moment.</p>';
} else {
    echo '<table><thead><tr><th>Reçu</th><th>Modèle</th><th>Résumé</th><th>Statut</th><th>Version</th></tr></thead><tbody>';
    foreach ($reports as $report) {
        $summary = trim((string) ($report['description'] ?? ''));
        if (strlen($summary) > 110) {
            $summary = substr($summary, 0, 110) . '…';
        }
        echo '<tr>';
        echo '<td>' . bugreport_h($report['receivedAt'] ?? '') . '</td>';
        echo '<td>' . bugreport_h(($report['modelName'] ?? '') !== '' ? $report['modelName'] : '(sans nom)') . '</td>';
        echo '<td><a href="admin.php?id=' . urlencode((string) ($report['id'] ?? '')) . '">' . bugreport_h($summary) . '</a></td>';
        echo '<td><span class="tag ' . ($report['_status'] === 'done' ? 'done' : '') . '">' . ($report['_status'] === 'done' ? 'traité' : 'nouveau') . '</span></td>';
        echo '<td>' . bugreport_h($report['versionSha'] ?? '') . '</td>';
        echo '</tr>';
    }
    echo '</tbody></table>';
}
echo '</section>';

// Admin management
echo '<section><h1>Administrateurs</h1>';
echo '<table><thead><tr><th>Identifiant</th><th>Nom</th><th>E-mail</th><th></th></tr></thead><tbody>';
foreach ($config['admins'] as $admin) {
    echo '<tr><td>' . bugreport_h($admin['username']) . '</td><td>' . bugreport_h($admin['name'] ?? '') . '</td><td>' . bugreport_h($admin['email'] ?? '') . '</td><td>';
    if ($admin['username'] !== $loggedUser) {
        echo '<form class="inline" method="post" action="admin.php">' . admin_csrf_field();
        echo '<input type="hidden" name="action" value="remove_admin">';
        echo '<input type="hidden" name="username" value="' . bugreport_h($admin['username']) . '">';
        echo '<button class="small danger" type="submit">Supprimer</button></form>';
    } else {
        echo '<span class="muted">vous</span>';
    }
    echo '</td></tr>';
}
echo '</tbody></table>';
echo '<h3>Ajouter un co-administrateur</h3>';
echo '<form method="post" action="admin.php">' . admin_csrf_field();
echo '<input type="hidden" name="action" value="add_admin">';
echo '<div style="display:grid;grid-template-columns:1fr 1fr;gap:12px">';
echo '<div><label for="new_username">Identifiant</label><input type="text" id="new_username" name="username" required></div>';
echo '<div><label for="new_name">Nom</label><input type="text" id="new_name" name="name"></div>';
echo '<div><label for="new_email">E-mail</label><input type="email" id="new_email" name="email"></div>';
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
