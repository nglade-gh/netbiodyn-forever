# Signalement de bug — service PHP pour TuxFamily

Le bouton **Signaler un bug** de l'application envoie un JSON au script public
`report.php`, placé à côté des dossiers `release-<sha>/` (donc en
`https://netbiodyn.tuxfamily.org/forever/report.php`). Les rapports et la configuration
vivent dans `php-includes/`, hors de la racine web.

## Fichiers

| Fichier | Déploiement | Rôle |
|---|---|---|
| `report.php` | `htdocs/forever/` | point d'entrée public (POST JSON, validation, limite de débit, stockage, notification) |
| `admin.php` | `htdocs/forever/` | consultation des rapports et gestion des administrateurs/notifications (connexion) |
| `common.php` | `htdocs/forever/` | fonctions partagées |
| `setup.php` | à exécuter en SSH depuis `htdocs/forever/` | initialisation de `config.json` (CLI uniquement) |

## Déploiement sur TuxFamily

```sh
# depuis le PC, avec un accès SSH/SFTP au site
rsync -av tools/bugreport/report.php tools/bugreport/admin.php tools/bugreport/common.php \
    LOGIN@ssh.tuxfamily.org:GROUPE/netbiodyn.tuxfamily.org-web/htdocs/forever/

# en SSH : création du dossier privé et du premier compte
cd GROUPE/netbiodyn.tuxfamily.org-web/htdocs/forever
php setup.php --user=nicolas --email=nicolas.glade@gmail.com --name="Nicolas Glade"
```

`setup.php` crée `GROUPE/netbiodyn.tuxfamily.org-web/php-includes/netbiodyn-bugreport/`
avec `config.json` (mode 0600), `reports/new/`, `reports/done/`, `rate/` et `salt.txt`.
Le dossier `php-includes` n'est jamais servi par Apache ; ne rien mettre en 0777.

Si le site a une autre arborescence, copier `php-includes/netbiodyn-bugreport` à
l'emplacement voulu et créer `htdocs/forever/bugreport-config.php` :

```php
<?php
return ['data_dir' => '/chemin/absolu/vers/netbiodyn-bugreport'];
```

## Notifications et co-administrateurs

- `setup.php` inscrit l'adresse de l'administrateur dans `notify` : chaque nouveau
  signalement envoie un e-mail récapitulatif (expéditeur `mail_from`, configurable dans
  `config.json`).
- La page `https://netbiodyn.tuxfamily.org/forever/admin.php` demande l'identifiant et le
  mot de passe du compte. Une fois connecté :
  - **Administrateurs** : ajouter un co-administrateur (identifiant, nom, e-mail, mot de
    passe de 8 caractères minimum) ou supprimer un compte ; cocher « Recevoir aussi les
    notifications » ajoute son e-mail à la liste.
  - **Notifications e-mail** : ajouter ou retirer des adresses ; une liste vide coupe les
    e-mails mais laisse les rapports consultables dans l'admin.
  - **Signalements** : liste (recherche, statut nouveau/traité), vue détail, téléchargement
    du modèle joint, marquage « traité ».
- Les mots de passe sont stockés hachés (`password_hash`, `PASSWORD_DEFAULT`). Les actions
  POST sont protégées par un jeton de session.

## Limites et sécurité

- `report.php` : POST uniquement, 1,2 Mo maximum, description obligatoire, 5 envois par
  heure et par IP (IP hachée avec le sel local, jamais stockée en clair), champ
  `website` (honeypot) ignoré, fichiers de rapport en 0600.
- Aucune donnée n'est envoyée sans l'action de l'utilisateur ; l'application propose
  toujours **Copier le rapport** et **Télécharger le rapport** (et le modèle) en repli
  si l'endpoint est absent ou hors ligne.
- Prévoir de purger périodiquement `reports/done/` et `rate/` (pas de tâche automatique
  ici).
