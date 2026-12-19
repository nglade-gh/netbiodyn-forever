# Schémas de l'étude `INTEGRATION_NISMA.md` (v5)

Cinq schémas, sources Mermaid (`.mmd`) et rendus autonomes :

| Fichier | Sujet |
|---|---|
| `01-architecture` | Vue d'ensemble : NetBioDyn (NismaSession, aperçu verrouillé) ↔ service NISMA (IDE, `/api/compile`, `/api/handoff`, `/api/session-config`) |
| `02-sequence` | Séquence : clic NISMA, source en fragment, compilation C# côté service, retour par `postMessage` ou jeton one-shot, contrôles, aperçu verrouillé |
| `03-etats-netbiodyn` | États de NetBioDyn : édition graphique, session NISMA, aperçu verrouillé, source périmée (`nismaOutdated`), avertissement de retour |
| `04-service-nisma` | Service NISMA : construction (`Program.cs`, `NISMA_Lang`, `NISMA_Core`, `wwwroot`, ressources), routes, configuration |
| `05-trois-usages-nisma` | Les trois usages : NISMA lié à NetBioDyn (service), NISMA autonome sur serveur (étudiants), NISMA statique (option possible sans serveur) |

Pour chaque nom : `.mmd` (source), `.svg` (rendu vectoriel Mermaid), `.html` (page autonome
avec le SVG en ligne, thème sombre), `.png` (image prête à partager).

Régénération : éditer le `.mmd` puis le repasser à Mermaid (CLI `mmdc`, ou l'API JS de Mermaid
11) ; les `.html` et `.png` en découlent. Aucune dépendance externe dans les `.html` livrés.
