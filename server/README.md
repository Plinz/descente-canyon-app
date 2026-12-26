# Serveur de l'application

Backend léger de l'application Android. Il ne remplace pas descente-canyon.com : débits, topos, notes et
forum restent lus et publiés sur le site, depuis le téléphone, avec le compte de la personne. Le serveur
ne voit jamais un identifiant ni un cookie du site.

Il fait trois choses :

1. **Publier des fichiers signés** que l'app télécharge : un manifeste (`/v1/manifest.json`) et le
   catalogue. Chaque nuit, une tâche relit une partie des fiches du site (chaque fiche une fois tous les
   `DC_ROTATION_DAYS` jours) avec le scraper du dépôt, reconstruit `catalog.db` avec le même générateur
   que le build de l'APK, le vérifie et ne le publie que s'il a changé. Elle publie aussi un index
   (empreinte de chaque canyon) et un petit paquet par canyon : l'app ne télécharge que les canyons
   modifiés et les applique tout de suite dans sa base, sans redémarrer (un canyon interdit apparaît
   aussitôt). Le catalogue entier reste publié pour une app trop en retard. Sans serveur, ou si le
   serveur se tait, l'app garde le catalogue de son APK.
2. **Calculer les estimations de débit de tous les canyons**, quatre fois par jour, avec le modèle, les
   données et les sources météo (voir « Estimations de débit »), et de nouveau dans le quart d'heure
   pour un canyon qui reçoit un débit signalé. L'app ne fait que les afficher (listes, carte, fiche,
   sorties) : elle ne calcule plus rien elle-même.
3. **Héberger les traces GPS partagées** par les personnes qui utilisent l'app, classées par leurs votes,
   sans modération : des contrôles automatiques refusent ce qui ne peut pas être une trace du canyon, et
   les votes mettent en avant ou écartent le reste (voir « Traces et votes »).
4. **Servir le fond de carte topo** de l'app (`/tiles/…`) : OpenStreetMap (Protomaps), relief et courbes
   de niveau autour de chaque canyon, que l'app peut garder hors ligne (voir « Fond de carte »).
5. **Recevoir les canyons proposés** depuis l'app (le site n'accepte plus de nouveau canyon) et les
   modifications de ces canyons. Rien n'est publié avant votre relecture dans l'outil d'admin ; une fiche
   validée entre dans le catalogue comme les autres et arrive sur les téléphones sans mise à jour de
   l'app (voir « Canyons proposés »).

L'app reste utilisable sans le serveur, sans les estimations de débit (qu'il est seul à calculer).

## Architecture

```
descente-canyon.com ──► tâche catalogue (timer systemd, 02:15 UTC) ──► /srv/dc/publish/v1 (fichiers signés)
Open-Meteo, Météo-France,                                                 ▲
MeteoSwiss, débits du site ──► tâche estimations (00:20, 06:40, 12:40, 18:40)┤
débits du site (grille) ──► tâche relevés (tous les quarts d'heure) ──────────┘
                                                                         │
App ◄── Caddy (HTTPS automatique, journaux masqués) ◄────────────────────┘
App ──► Caddy ──► API (FastAPI) ──► SQLite (traces, votes, canyons proposés, quotas)
Protomaps, Mapterhorn ──► tâche tuiles (le 3 du mois) ──► /srv/dc/data/tiles/*.mbtiles ──► API /tiles
Vous ──► Caddy /admin ──► outil d'admin ──► SQLite ──► tâche app-canyons (10 min) ──► catalogue
restic ──► sauvegarde chiffrée chez un autre fournisseur        healthchecks.io ◄── fin de chaque tâche
```

| Chemin | Rôle |
| --- | --- |
| `dcserver/` | Code Python : manifeste et signature, publication atomique, API, traces, tâche catalogue, CLI |
| `tests/` | Tests (`pytest`), dont un test de bout en bout de la tâche catalogue sur les données du dépôt |
| `Dockerfile` | Image commune à l'API et aux tâches |
| `deploy/` | Compose, Caddyfile, timers systemd, script d'installation du VPS, sauvegarde |

### Contrat avec l'app

- `GET /v1/manifest.json` : enveloppe `{format, keyId, payload, signature}`. `payload` est le JSON du
  manifeste en base64 (schéma dans `dcserver/manifest.py`), `signature` sa signature ECDSA P-256
  (SHA256withECDSA, DER, base64). L'app refuse un manifeste mal signé ou dont la `sequence` recule ;
  le serveur la prend donc au moins égale à l'heure de publication en secondes Unix, pour qu'un état
  perdu ou restauré d'une sauvegarde plus ancienne publie encore un manifeste que les téléphones acceptent.
- `GET /v1/files/<sha256>.db.gz` : catalogue compressé (gzip), immuable. L'app vérifie le SHA-256 du
  fichier, la version et l'empreinte Room du schéma, l'intégrité SQLite, puis l'installe au démarrage
  suivant.
- `GET /v1/files/<sha256>.json.gz` (entrée `catalogIndex`) : index du catalogue, l'empreinte et la date
  de lecture de chaque canyon ; `GET /v1/catalog/bundles/<empreinte>.json.gz` : les lignes d'un canyon
  (`scripts/app/catalog_bundles.py`, l'empreinte est celle du contenu). L'app télécharge les paquets qui
  diffèrent des siens (400 au plus, sinon le catalogue entier) et les applique en une transaction.
- `GET /v1/files/<sha256>.json.gz` (entrée `predictions`) : estimations de débit de tous les canyons
  (schéma 1, `dcserver/predictions/job.py`), vérifiées par leur SHA-256 comme le reste.
- Traces : `GET /v1/canyons/{id}/tracks`, `POST /v1/canyons/{id}/tracks?role=APPROACH|RETURN|ESCAPE|FULL`
  (corps : le fichier GPX, 2 Mo au plus), `PUT /v1/tracks/{id}/vote` (`{"value": 1|0|-1}`),
  `DELETE /v1/tracks/{id}` (l'auteur seulement). Les écritures portent l'en-tête `X-Install-Key` : une clé
  aléatoire de l'installation, envoyée uniquement avec les contributions, jamais avec les lectures.
  Erreurs : `{"error": CODE}` (`TOO_FAR`, `DUPLICATE`, `RATE_LIMITED`…, voir `dcserver/tracks/service.py`).
- Canyons proposés : `POST /v1/canyon-proposals` (`{"kind": "NEW"|"EDIT", "canyonId", "content", "licence":
  "CC0-1.0"}`, 256 Ko au plus), `GET /v1/canyon-proposals/mine` (les propositions de l'installation et la
  décision prise), `DELETE /v1/canyon-proposals/{id}` (retirer une proposition en attente), avec
  `X-Install-Key`. `content` reprend les champs d'une fiche du site (`dcserver/canyons/content.py`) ; une
  fiche refusée par les contrôles renvoie `{"error": "INVALID_<CODE>", "field": "<champ>"}`.
  Une fiche reprise d'une base sous CC BY-NC-SA (OpenCanyon, CWiki, RopeWiki) part avec `"licence":
  "CC-BY-NC-SA-4.0"` et, dans `content`, ses `sources` (`[{"name", "url", "licence", "authors"?,
  "changes"?}]`, 5 au plus) : le catalogue les affiche comme ressources web du canyon. Une modification
  faite depuis l'app ou l'outil de relecture, qui ne les portent pas, les garde.
- Boîte à idées : `POST /v1/feedback` (`{"kind": "BUG"|"IDEA"|"CHANGE", "text", "technical"?: {"appVersion",
  "versionCode", "android", "device", "language"}, "contact"?: {"username", "email"?}}`, 32 Ko au plus, texte
  de 10 à 4 000 caractères), `GET /v1/feedback/mine` (les messages de l'installation, leur statut `NEW`,
  `READ`, `PLANNED`, `DONE` ou `DECLINED` et la réponse ; jamais le contact), `DELETE /v1/feedback/{id}`
  (l'auteur l'efface du serveur), avec `X-Install-Key`. Refus : `{"error": "TEXT_TOO_SHORT", "field":
  "text"}`, `BAD_EMAIL`, `RATE_LIMITED`, `TOO_MANY_OPEN`, `BLOCKED` (`dcserver/feedback/service.py`).

### Traces et votes

- À l'envoi, le serveur lit le GPX en refusant DTD et entités, garde la géométrie et l'altitude, jette
  les horaires (seul le mois de la sortie reste), simplifie le tracé (4 m), calcule longueur et
  dénivelés. Il refuse une trace qui ne passe pas à moins de 3 km d'un point GPS du canyon, qui s'en
  éloigne de plus de 15 km, de moins de 100 m ou de plus de 40 km, ou déjà envoyée.
- Pas de texte libre (ni nom ni commentaire) : rien à modérer. Le rôle (approche, retour, échappatoire,
  sortie complète) se choisit dans une liste.
- Une voix par installation et par trace (+1 fiable, −1 fausse ou dangereuse), modifiable. On ne vote
  pas pour ses propres traces. Un même réseau (IPv4 /24, IPv6 /48) pèse au plus 2 voix de chaque signe
  sur une trace : réinstaller l'app pour voter plusieurs fois ne suffit pas.
- Statut : **approuvée** (≥ 3 pour et trois fois plus de pour que de contre ; la meilleure de chaque rôle
  est la trace de référence), **écartée** (≥ 3 contre et deux fois plus de contre que de pour : masquée par
  défaut), **contestée** (au moins un contre), sinon **nouvelle**. Les seuils sont dans
  `dcserver/tracks/standing.py`.
- Quotas par jour : 80 essais et 30 traces par installation (250 et 120 par réseau), 150 votes par
  installation (400 par réseau).
- L'auteur supprime sa trace depuis l'app. Seule action manuelle prévue : le retrait d'un contenu
  illicite signalé (obligation d'hébergeur), avec `dcserver track delete <id>`.

### Canyons proposés

- **Qui propose quoi.** N'importe qui, depuis l'app (Mon espace › Proposer un canyon), propose un nouveau
  canyon ; sur la page d'un canyon ajouté dans l'app, « Proposer une modification ». Les fiches du site ne
  se modifient pas ici : le site reste leur source. Les propositions sont anonymes (HMAC de la clé
  d'installation et du réseau, comme les traces) et placées sous CC0, comme les traces.
- **Contrôles automatiques** (`dcserver/canyons/content.py`) : mêmes champs et mêmes formats que le site
  (cotation `v4a3III`, durées `1h30` / `45min` / `néant` en 10 caractères, navette `néant` / `5.0km`).
  Obligatoires : le nom, un point GPS de n'importe quel type (parking, entrée, sortie…) et au moins un
  texte (descente, approche, remarques…). Points à moins de 30 km les uns des autres, textes bornés,
  caractères de contrôle retirés. Quotas : 10 propositions par jour et par installation (30 par
  réseau), 20 en attente au plus.
- **Lieu déduit du point.** Pays, région, département, massif et bassin laissés vides sont repris du
  canyon du catalogue le plus proche du point qui place le canyon (l'entrée, sinon le premier point), à
  moins de 25 km (`canyon-reference.json`, réécrit par chaque catalogue). La commune ne l'est pas : le
  canyon voisin est souvent dans la commune d'à côté. Une fiche ne se publie qu'avec son pays (les
  filtres de zone de l'app en dépendent) : loin de tout canyon, vous l'écrivez avant de publier.
- **Rien n'est publié sans vous.** L'outil d'admin liste les propositions, montre la fiche (corrigeable
  avant publication), la carte avec les canyons du catalogue à moins de 5 km (en rouge les canyons
  interdits, souvent des fiches vidées exprès par le site), les autres propositions proches, les
  changements d'une modification champ par champ, et ce que l'auteur a déjà proposé. Vous publiez,
  refusez (motif dans une liste et note facultative, que l'auteur voit dans l'app) ou bloquez l'auteur.
- **Historique.** Chaque version publiée d'une fiche est gardée ; « Revenir à cette version » republie
  une ancienne version comme nouvelle version. Une fiche se masque (elle quitte le catalogue et les
  téléphones, son numéro reste pris) et se réaffiche. Vous pouvez aussi ajouter une fiche directement.
- **Publication.** Les canyons ajoutés ont des numéros à partir de 1 000 000 (le site s'arrête vers
  24 212). La tâche `app-canyons` (timer toutes les 10 min) reconstruit le catalogue sans relire le
  site dès que les fiches publiées ont changé ; les téléphones les reçoivent à leur prochaine lecture du
  manifeste (12 h au plus), comme une fiche du site modifiée. Dans l'app, rien ne les distingue d'une
  fiche du site, sauf ce que le site seul fournit : photos, débits, suivi des débits, vote d'intérêt
  (grisés ou absents), pas d'estimation de débit pour l'instant, pas de lien vers le site.
- **Copie dans le dépôt.** `docker compose run -T --rm --no-deps jobs canyons export > app-canyons.json`
  écrit les fiches publiées au format de `data-overlay/app-canyons.json` : la commiter de temps en temps
  pour que l'APK les embarque (consultables hors ligne dès l'installation) et pour en garder une copie
  hors du serveur. Le catalogue du serveur prend les deux sources (la base gagne, un canyon masqué reste
  dehors) et numérote les nouveaux canyons au-dessus de la copie du dépôt.

#### Outil d'admin

`https://<domaine>/admin/` (Caddy le transmet au service `admin` du compose). Une fois :
`openssl rand -hex 32`, la valeur dans `DC_ADMIN_TOKEN` de `/srv/dc/env`, puis `update.sh` (ou
`docker compose up -d admin`). Le jeton se tape une fois par navigateur (le gestionnaire de mots de passe
peut le retenir) : la page ouvre une session de 30 jours (7 jours sans utilisation), un cookie
`HttpOnly`, `Secure`, `SameSite=Strict` limité à `/admin`, dont le serveur ne garde que l'empreinte.
Changer `DC_ADMIN_TOKEN` (puis `docker compose up -d admin`) ferme toutes les sessions ; la page
« Serveur » les liste et ferme les autres. Comme fail2ban : après 10 jetons faux en une heure depuis une
même adresse (IPv4, ou bloc /64 en IPv6), cette adresse seule est bannie une heure, sans même que le
jeton soit comparé. Il n'y a pas de limite globale : une attaque venue d'ailleurs ne vous bloque pas. Le
jeton aléatoire de 32 octets rend de toute façon l'essai au hasard sans espoir. Le tunnel SSH reste
possible, et n'est jamais bloqué par des échecs venus d'Internet :

```bash
ssh -N -L 8090:127.0.0.1:8090 dc@<domaine>      # puis http://localhost:8090/admin/
```

Pour fermer l'accès depuis Internet : `DC_ADMIN_HOSTS=localhost,127.0.0.1,::1` dans `/srv/dc/env` (par
défaut l'outil répond à `localhost` et à `DC_DOMAIN`). Le nom d'hôte est vérifié pour qu'aucun autre site
ouvert dans le navigateur ne puisse atteindre l'outil, et chaque appel de la page porte l'en-tête
`X-DC-Admin` (un script peut envoyer le jeton dans `X-Admin-Token` à la place, que les journaux de Caddy
effacent).

- **Tableau de bord** : ce qui attend (propositions, retours non lus), traces et votes de la semaine,
  liens partagés actifs, activité des 30 derniers jours, état des tâches, du manifeste et du disque.
- **Propositions** et **Canyons ajoutés** : voir ci-dessus. Après une décision, la page passe à la
  proposition suivante ; `j` / `k` vont d'un élément à l'autre, `/` cherche.
- **Traces** : les traces partagées, les plus récentes d'abord (filtres par période, statut des votes,
  rôle, canyon), sur une carte d'ensemble ; le détail montre la trace, les votes reçus et comptés, ce que
  son auteur a envoyé d'autre, et donne le GPX. Les votes trient les traces sans modération : « Retirer
  la trace » (comme `dcserver track delete`) est réservé aux demandes légales et aux abus manifestes.
- **Retours** : la boîte à idées. Ouvrir un message nouveau le passe en « Lu » ; le statut et la réponse
  enregistrés sont ceux que l'auteur voit dans l'app (notifié au plus tard à la lecture suivante du
  manifeste, deux fois par jour). Le contact (compte descente-canyon.com et e-mail) n'y figure que si la
  personne, connectée dans l'app, l'a laissé joint. Un message fait ou non retenu est effacé un an après ;
  « Bloquer l'auteur » vaut aussi pour ses propositions de canyons.
- **Partages** : les liens partagés depuis l'app (sortie, séjour, liste), avec ce qu'ils contiennent ;
  « Supprimer le lien » (demande de l'auteur ou avis légal, comme `dcserver share delete`).
- **Auteurs** : une installation de l'app n'est connue que par l'empreinte de sa clé (12 premiers
  caractères). La fiche réunit ce qu'elle a fait (traces, votes, propositions, messages, liens), ses quotas
  du jour et les autres auteurs de ses réseaux. « Bloquer » refuse ses prochaines traces, votes,
  propositions, messages et liens (erreur `BLOCKED`), clôt ses propositions et messages ouverts ; ce qu'elle
  a déjà envoyé reste en place. « Traces sans limite » (ou le filtre « Sans limite ») lève, pour un
  contributeur de confiance qui apporte beaucoup de traces d'un coup, les quotas d'essais et de traces de son
  installation et de son réseau ; ses votes, propositions, messages et liens gardent les leurs, les contrôles
  de chaque fichier restent, et « Bloquer » reprend la levée. Sans auteur choisi, la page montre les quotas de 24 h : le plus actif de
  chacun, en rouge à 80 % de la limite. On y arrive depuis une trace, une proposition, un retour ou un lien.
- **Utilisation** : réseaux et requêtes de l'app par jour, versions en service, trafic et erreurs par route.
  Compté depuis le journal d'accès de Caddy (voir plus bas), sans rien garder d'une personne : seuls des
  totaux par jour sont conservés. Un « réseau » (IPv4 /24) n'est pas une personne : c'est une tendance.
- **Recherche** (champ du menu, Ctrl K) : canyons du catalogue et ajoutés, propositions, traces, retours,
  liens et auteurs, sans tenir compte des accents.
- **Sources** : chaque alerte dit depuis combien de jours elle dure. Une source qui répond avec des erreurs à
  trois passages de suite (18 h) lève une alerte « Erreurs » même si ses stations sont à jour (`ERROR_RUNS`
  dans `predictions/health.py`) ; une seule lecture ratée se répare seule et n'alerte pas.
- **Estimations** : bilan mois par mois des estimations contre les débits signalés ensuite, par horizon et
  heure de calcul : gros débits manqués, fausses alertes, calibration (gros débits signalés contre la somme
  des risques annoncés), niveau exact, avec les effectifs et un intervalle à 95 % ; ce qu'aurait donné un
  autre seuil d'alerte ; les manqués et les fausses alertes des 90 derniers jours avec ce que l'estimation
  lisait. Écrit à chaque passage complet des estimations dans `data/predictions/estimate-review.json`
  (`predictions/review.py`).
- **Serveur** : état de l'hôte (disque, mémoire, charge, conteneurs, alertes), tâches planifiées avec leur
  dernier passage et un bouton « Lancer », historique des 30 derniers passages du catalogue et des
  estimations (durée, résultat, chiffres, erreurs), derniers rapports, journal des estimations
  (justesse par horizon et heure de calcul, modèle fantôme contre modèle publié), manifeste signé
  (fonctions, messages), stockage, sessions.

**État de l'hôte et lancement à la main.** L'outil est un conteneur : il ne voit ni systemd ni docker. Deux
petits scripts de l'hôte, installés par `update.sh` dans `/usr/local/lib/dc/` (copiés, donc propriété de
root : le dépôt est modifiable par `dc`), font le pont : `host-status.sh` (toutes les 2 minutes,
`dc-host-status.timer`) écrit `/srv/dc/data/host/status.json` (état des unités `dc-*` et des conteneurs) ;
« Lancer » dépose un fichier vide `/srv/dc/data/host/requests/<tâche>`, que `dc-run-request.path` voit et
que `run-request.sh` (root) traduit en `systemctl start dc-<tâche>.service`, pour une liste fixe de noms
(catalogue, estimations, relevés, canyons ajoutés, fond de carte, sauvegarde), jamais pour autre chose, et
pas si la tâche tourne déjà. L'outil n'exécute donc rien lui-même, comme il ne signe rien. Sans ces scripts,
la page « Serveur » le dit (alerte « Hôte ») et les boutons restent grisés.

L'outil ne signe rien : fonctions et messages du manifeste se changent toujours en ligne de commande. Pour
fermer les propositions sans mise à jour de l'app (vacances, afflux de spam) :
`… manifest feature canyonProposals off` (l'app masque alors « Proposer un canyon » ; `on` pour rouvrir),
de même `… manifest feature feedback off` pour la boîte à idées (l'app ne la montre que si le manifeste
l'annonce : un serveur plus ancien ne la nomme pas). `docker compose run --rm --no-deps jobs canyons list`
liste les canyons ajoutés et compte les propositions en attente.

### Liens partagés

L'app partage ses propres liens, sur le domaine du serveur (`DC_DOMAIN`, `dc-app.fr`). Côté app, c'est
`dc.linkHost`, `dc-app.fr` par défaut, à côté de `dc.backendUrl` : les trois changent ensemble.
`DC_PUBLIC_URL` dans `/srv/dc/env` remplace l'adresse des liens que donne l'API, si besoin.

- `/c/<id>[-nom][/topo|conditions|photos|debits|carte]` : un canyon (sa carte, un point `?lat=&lon=`, une
  trace partagée `?trace=<id>` avec son GPX) ;
- `/s/<code>` : une sortie, un itinéraire sans date, un séjour ou une liste de favoris, gardés sous un
  code de 9 caractères (`/v1/shares`, table `shares`) jusqu'à 30 jours après leur dernier jour (un an
  pour un itinéraire ou une liste), modifiables par l'installation qui les a créés ;
- `/o/<id>#…` : une sortie entière dans le lien (QR code, ou sans serveur) : la partie après `#` n'arrive
  jamais ici, la page la lit dans le navigateur (`static/outing.js`).

Avec l'app installée, ces liens s'ouvrent directement dedans : Android lit
`/.well-known/assetlinks.json`, qui liste les certificats autorisés (`DC_ANDROID_CERT_SHA256`). Par
défaut seule la clé du workflow Release (APK de GitHub) y figure : **ajouter la clé de signature
d'application de Google Play** (Play Console > Tester et publier > Intégrité de l'application >
Signature de l'application, empreinte SHA-256), sinon les copies installées depuis Google Play ouvrent
ces liens dans le navigateur. Sans l'app, les pages disent ce qui est partagé (en 5 langues, sans
traceur ni indexation) et mènent au Play Store, qui transmet le lien à l'app à sa première ouverture.
`… jobs share delete <code>` supprime un lien sur demande, `… jobs share prune` les liens expirés (l'API
le fait aussi au passage) ; `… manifest feature shares off` fait revenir l'app aux liens qui portent
la sortie entière.

### Fond de carte

L'app dessine sa carte topo (style `scripts/map/build_topo_style.py`, généré au build avec l'adresse du
serveur) sur cinq jeux de tuiles servis par l'API sous `/tiles/<jeu>/{z}/{x}/{y}` (`dcserver/tiles/`) :

| Jeu | Contenu | Zooms | Taille (zones de 10 km) |
| --- | --- | --- | --- |
| `base` | Protomaps (OSM, schéma v4), toute la planète | 0-9 | ~1,5 Go |
| `detail` | le même, autour des canyons seulement | 10-15 | ~2,9 Go |
| `terrain` | relief Mapterhorn (terrarium WebP 512 px) : planète 0-6, Europe 7-9, zones 10-12 | 0-12 | ~2 Go |
| `contours` | courbes calculées ici (GDAL) : 100 m dès z10, 50 m dès z12, 10 m en z14 | 10-14 | ~2-3 Go |
| `extras` | sommets, hameaux (z12), refuges, sources, cols, grottes (z13-14) recopiés des tuiles détaillées | 12-14 | <0,1 Go |

Les zones sont les carrés de 10 km autour de chaque point GPS de la référence des canyons
(`canyon-reference.json`, refaite par la tâche catalogue) : un canyon ajouté a sa zone le mois suivant.
Hors zones, l'app agrandit `base` (carte simplifiée). `GET /tiles/offline-style.json` donne les sources
sans couche : l'app télécharge avec lui la zone d'un canyon (MapLibre ne lit le style d'une région
hors ligne qu'en HTTP), automatiquement pour les canyons des sorties prévues, à la demande depuis
Calques sur la carte du canyon, environ 3 Mo par canyon. Caddy ne journalise pas `/tiles/*`.

La tâche `job tiles` (timer `dc-tiles.timer`, le 3 de chaque mois à 03:30 UTC) refait `base` et
`detail` depuis la dernière version quotidienne de Protomaps (environ 4,5 Go lus par requêtes de plages,
rien d'autre n'est téléchargé), ajoute le relief et les courbes des nouvelles zones, puis refait
`extras`. Chaque jeu est écrit à côté de l'ancien et le remplace une fois complet ; il faut environ
6 Go libres en plus pendant la tâche. La première fois elle dure plusieurs heures (les courbes de toutes
les zones) ; `update.sh` la lance en arrière-plan. Une fois les cinq jeux là, elle passe le manifeste à
`mapTiles: true` : l'app, à partir de la version qui le connaît, quitte alors les tuiles en ligne
d'OpenTopoMap pour celles du serveur. `… manifest feature mapTiles off` y renvoie l'app (la tâche ne
le rallume plus). `… jobs job tiles --parts detail,extras` ne refait que certains jeux ; `… jobs
tiles-status` donne la taille de chacun.

Licences à citer (l'app les affiche dans la carte et dans Réglages > Sources des données) : données
© contributeurs OpenStreetMap (ODbL), tuiles Protomaps ; relief Mapterhorn (Copernicus DEM et modèles
nationaux, liste sur mapterhorn.com/attribution) ; polices Noto Sans (SIL OFL), dans l'APK.

## Développement

```bash
cd server
python3 -m venv .venv
.venv/bin/pip install -e ".[test]"
.venv/bin/python -m pytest -m "not slow"   # rapide
.venv/bin/python -m pytest -m slow         # tâche catalogue de bout en bout (~20 s)
```

API en local (l'émulateur Android joint la machine hôte en `10.0.2.2`) :

```bash
export DC_PEPPER=$(openssl rand -hex 32) DC_DATA_DIR=build/data DC_PUBLISH_DIR=build/publish DC_TRUSTED_PROXY=false
.venv/bin/dcserver canyon-reference --catalog-db ../app/build/generated/runtime-assets/main/databases/catalog.db
.venv/bin/dcserver api --host 0.0.0.0 --port 8080
```

### Estimations de débit

La tâche `predictions` fait le calcul que faisait l'app : `scripts/debit_model/runtime_reference.py`
(le calcul des variables du modèle), les fichiers du modèle de `modele_statistique/` et les mêmes
sources. Un modèle réentraîné et poussé sur le dépôt sert
dès la tâche suivante, sans nouvelle version de l'app. À chaque passage :

- **Débits signalés** : la grille « derniers débits » du site (une page), gardée jour par jour, et la
  page de débits des canyons qui ont un nouveau signalement, plus 200 pages jamais lues
  (`DC_DEBIT_PAGES_PER_RUN`) pour rattraper les débits signalés depuis la construction du modèle.
- **Météo** : Open-Meteo répond pour un point avec les valeurs de sa maille de 0,25°, la température
  corrigée de l'altitude du point (0,65 °C / 100 m). Près des côtes et dans le relief raide, ERA5
  (historique) peut répondre une autre maille qu'IFS (prévisions) : l'historique est gardé tel
  qu'ERA5 le répond au point, comme pour les données d'entraînement, et doit ensuite venir du même
  point de grille (sinon il est relu en entier). Chaque canyon est
  donc situé une fois (maille, altitude, fuseau), puis l'historique de 400 jours et les prévisions sont
  lus par maille : environ 630 mailles pour 4 100 canyons. Les appels sont comptés comme Open-Meteo
  les compte, espacés sous la limite horaire et arrêtés au budget du jour (`DC_OPENMETEO_DAILY_CALLS`,
  9 000 sur les 10 000 du plan gratuit) : environ 3 100 par jour en régime établi (une prévision par
  maille et par passage) ; les premiers jours remplissent les historiques (environ 3 jours pour tout
  couvrir, les canyons les plus signalés d'abord), dans ce que les passages suivants de la journée
  laissent (`DC_OPENMETEO_RESERVE`, 2 500).
- **Pluviomètres** : fichiers quotidiens et horaires de Météo-France (48 départements) et stations
  MeteoSwiss, lus pour tous les canyons. Les heures de publication bougent (une heure plus tard en UTC
  l'hiver, plusieurs heures certains jours) : une copie est relue, au plus toutes les heures et par
  requête conditionnelle (304 si rien n'a changé), tant qu'elle ne contient pas le jour que lit le
  modèle (J-2 pour le quotidien, la veille pour l'horaire et MeteoSwiss), puis gardée jusqu'au
  lendemain. Le fichier quotidien est en plus redemandé tant que la publication du jour n'est pas
  arrivée : elle complète des stations en retard. Le rapport du passage le dit (`gauges` : `withLastDay` stations utilisables, `downloads`, `notModified`, `incomplete`,
  `incompleteFiles`).
- **Stations hydrométriques** (`dcserver/predictions/river_gauges.py`) : les stations Hub'Eau
  (Licence Ouverte) liées à un canyon français par `modele_statistique/river_gauges.json` (en aval sur
  la même rivière d'après le réseau OpenStreetMap, ou dans son bassin ; voir
  `scripts/debit_model/link_river_gauges.py`). Chaque passage complet lit, par lots de 20 stations,
  les débits moyens journaliers (`QmnJ`, les 7 derniers jours relus) et les observations en temps
  réel depuis hier 0 h UTC, ou des 25 dernières heures si c'est plus long (toutes les 5 à 15 min, une
  demi-heure de retard) : la dernière valeur et celle de 24 h avant, et la moyenne d'hier (jour UTC)
  tant que son `QmnJ` n'est pas publié. Un lot plus long qu'une page de Hub'Eau (20 000 lignes) est
  lu page après page (5 au plus ; au-delà, ou si une page échoue, le lot compte dans `truncated`). Gardé
  dans `predictions/river-gauges.sqlite3`. Les variables `rg*` du modèle (quand il les lit) en
  sortent, et l'entrée `gauge` d'un canyon du fichier publié quand la station est montrée (ni
  influencée toute l'année, ni en désaccord avec les débits signalés du canyon) : débit mesuré, heure,
  débit 24 h avant, moyenne d'hier et débits de la station les jours des comptes rendus, par niveau.
  Le rapport du passage le dit (`riverGauges` : `calls`, `errors`, `truncated`, `withYesterday`,
  `fromRealtime`, `latest`). Environ 16 appels et 4 min ; une douzaine de stations ne publient pas
  de temps réel (sources du Tarn, torrents du Champsaur), et d'autres cessent de publier un débit en
  gardant la hauteur d'eau. La section `display` de l'asset liste par canyon les stations à montrer,
  la première qui mesure l'emportant : celles de son cours d'eau puis des rivières voisines qui
  suivent bien ses débits signalés (`scripts/debit_model/display_gauges.py`). Un canyon qui a trop
  peu de comptes rendus (moins de 15) pour juger une voisine reçoit les jauges les plus proches (une
  à moins de 15 km, ou trois à moins de 30 km, hors rivières régulées) : une tendance, que l'appli
  dit en toutes lettres (« pas la rivière du canyon, elle donne seulement une tendance »). Sans
  voisine, le canyon n'a pas de débit mesuré. Les Antilles (Hub'Eau 971 et 972, cours d'eau OSM
  `antilles-waterways.gpkg`) sont liées comme La Réunion.
  Les canyons espagnols du bassin de l'Èbre sont liés de même aux stations du SAIH Ebro
  (Confederación Hidrográfica del Ebro, réutilisation selon la loi espagnole 18/2015 en citant la
  source), lues par son API Open Data avec la clé `DC_SAIH_API_KEY` du compte (5 appels par minute,
  13 s entre deux, 365 jours gardés, heures locales espagnoles) : les dernières valeurs (1 appel), les
  24 h avant le passage (1 appel) et la moyenne de chaque jour local manquant depuis le `seriesEnd` le plus récent (1
  appel par jour, les plus récents d'abord, 6 au plus par passage). Sans clé, ces stations n'ont pas
  de valeur récente. Leur entrée publiée s'appelle `riverGauge` (avec `source`) : les applis
  jusqu'à 3.4.12 lisent `gauge` et l'attribuent à Hub'Eau. Le rapport : `riverGauges.saih`
  (`calls`, `errors`, `latest`, `days`, `missingDays`).
  Les stations fédérales suisses (BAFU, données ouvertes, GraphQL anonyme, 100 stations par appel)
  donnent les moyennes journalières (jour local suisse, 40 jours au plus), la dernière valeur en
  direct (12 h) et les moyennes horaires depuis hier minuit (valeur 24 h avant, moyenne d'hier tant
  que la journalière n'est pas publiée, 18 h au moins) ; celles des bassins internes de Catalogne
  (ACA, Socrata, un appel) la moyenne de chaque jour jusqu'à hier. Leur entrée publiée s'appelle
  `flowGauge` (les applis 3.5.x ne connaissent que Hub'Eau et le SAIH dans `riverGauge`). Rapport :
  `riverGauges.bafu`, `riverGauges.aca`.
  Code : `river_gauges.py` garde les valeurs et lance la lecture de chaque réseau, un module par
  réseau (`hubeau.py`, `saih.py`, `bafu.py`, `aca.py`, chacun avec `refresh(store, client, now)`) ;
  un nouveau réseau = un module, une ligne dans `RiverGauges.refresh`, le fournisseur dans
  `export_river_gauges.py` et dans `RiverGaugeSource` de l'appli.
- **Pluviomètres du SAIH Ebro** (`dcserver/predictions/saih_rain.py`) : ceux que lit le modèle
  (codes `SAIH_<station>` avec les pluviomètres Météo-France et MeteoSwiss), listés avec leurs 60
  derniers jours par `modele_statistique/saih_rain.json`. Chaque passage lit, par la même clé et au
  même rythme que les stations de débit (un seul client pour les deux), les jours locaux manquants
  depuis le `seriesEnd` de l'asset, les plus récents d'abord, 8 au plus (1 appel par jour et par
  100 pluviomètres, `inicio` à 00:15 : la réponse finit à 00:00 le lendemain) : la pluie du jour est le
  cumul `PACUM` horodaté 00:00 le lendemain, comme dans les statistiques journalières du site. Un
  pluviomètre à moins de 72 quarts d'heure (48 si le cumul de 00:00 est là) ou à plus de 400 mm n'a
  pas de valeur ce jour-là ; un jour dont la réponse n'atteint pas encore 00:00 est relu au passage
  suivant. Certains pluviomètres transmettent des heures plus tard : les 10 derniers jours sont
  redemandés pour ceux qui n'ont pas encore leur cumul. Gardé 40 jours dans
  `predictions/saih-rain.sqlite3`. Le rapport : `saihRain` (`calls`, `errors`, `days`, `askedAgain`,
  `missingDays`, `withYesterday`) et `gauges.saih` (pluviomètres SAIH lus pour les estimations).
- **Pluviomètres des autres réseaux** (`dcserver/predictions/rain_networks/`, un module par réseau,
  découvert automatiquement ; contrat dans son `__init__.py`) : ceux que lit le modèle (codes
  `<RÉSEAU>_<station>`), listés avec leurs 60 derniers jours par `modele_statistique/<réseau>_rain.json`
  (`export_rain_networks.py`). Un lecteur donne des jours (définitifs ou provisoires) ou des valeurs
  horaires / 10 minutes que le magasin additionne (22 heures sur 24 au moins). Gardé 40 jours dans
  `predictions/rain-networks.sqlite3`. Le rapport : `rainNetworks.<réseau>` (`gauges`, `calls`, `days`,
  `samples`, `withYesterday`, `errors`) et `gauges.networks`.
  - Italie, Espagne, Autriche, Slovénie, Crète et Madère : chaque module décrit sa source ; seul AEMET
    prend une clé (`AEMET_API_KEY`, sans elle les 8 derniers jours seulement).
  - `arpap` (Piémont, données ouvertes, sans clé) : flux temps réel (`/api_realtime/data_pie`, heures
    des 3 derniers jours) puis pluie journalière validée (`ptot`, environ 4 jours de retard).
  - **Pluviomètres pour les estimations seulement** (`scripts/debit_model/serving_gauges.py`) : pour les
    canyons que le modèle a appris sans aucun pluviomètre, `modele_statistique/serving_rain_gauges.json`
    liste les plus proches ; le serveur les lit quand les lookups du modèle n'en donnent pas. `meteohub`
    (Italie centrale et méridionale et, en secours, MeteoNetwork ; 7 jours ouverts sans compte, environ
    300 Mo au premier passage puis quelques Mo), `openhi` (Épire, 10 ou 15 minutes regroupées en heures), `ipma` (Portugal et Açores, flux de 24 h : l'historique se constitue sur le serveur,
    les pluviomètres comptent après 5 jours), `dwd` (Allemagne). Les sommes sur 14 et 30 jours
    apparaissent quand le serveur a gardé assez de jours.
- **Débits des autres réseaux** (`dcserver/predictions/river_networks/`, même principe).
- **Calcul** de J à J+4 pour chaque canyon dont l'historique météo est complet (le bilan
  hydrologique de tous les canyons est simulé d'un coup), puis publication. Les mailles déjà complètes sont mises à
  jour et publiées d'abord ; le remplissage des nouvelles mailles (jusqu'à 1 h 30 les premiers jours)
  vient ensuite, suivi d'une seconde publication qui ajoute leurs canyons. Le J du fichier est le jour
  du calcul dans le fuseau de chaque canyon.
- **Journal des estimations** (`dcserver/predictions/journal.py`) : chaque passage complet garde, pour
  chaque canyon, jour et horizon, les probabilités des six niveaux, le niveau et le risque affichés, la
  version du modèle et les valeurs des variables que le modèle a lues (les prévisions et non la
  réanalyse sur laquelle il a appris, les seuls pluviomètres et débits déjà publiés). L'estimation de
  chaque heure de passage est gardée à part (00:20, 06:40, 12:40, 18:40 UTC), la première de chaque
  créneau. `predictions/journal-pending.sqlite3` garde tout pendant 30 jours en attendant un débit
  signalé (environ 1,1 Go en régime établi avec les cinq jours, 1,3 Go avec un modèle fantôme) ;
  `predictions/journal.sqlite3` garde pour toujours les estimations qui en ont reçu un, avec lui
  (environ 60 Mo par an, sauvegardé). La **vérification en direct** en sort : la première estimation
  de chaque canyon pour chaque jour, comparée aux débits signalés des 90 derniers jours, publiée avec
  les estimations ; l'app l'affiche dans « Comprendre l'estimation ». La page Serveur de l'outil
  d'administration en montre le détail par horizon et par heure de calcul, avec le RPS (la mesure du
  walk-forward). Export pour l'entraînement : `server/tools/journal_export.py` (voir plus bas).
- **Modèle fantôme** : si `modele_statistique/shadow/` contient un modèle (fichiers `*.trees`,
  `*.mlp`, `thresholds.json`, et `feature_spec.json` s'il lit d'autres variables), chaque passage
  complet le calcule sur les mêmes valeurs que le modèle publié et le garde dans le journal, sans le
  publier : on le compare ainsi au modèle publié sur les mêmes débits signalés avant de le mettre en
  service. Les lookups restent ceux de `modele_statistique/`. Le supprimer du dépôt l'arrête.

**Tâche des relevés** (`reports`, tous les quarts d'heure) : elle relit la grille « derniers débits »
et, pour un nouveau débit signalé, lit la page du canyon, calcule de nouveau ce canyon et ceux qui le
comptent parmi leurs voisins, avec la météo déjà gardée (aucun appel Open-Meteo), puis publie le
fichier avec eux. Un débit signalé pour aujourd'hui ne change pas l'estimation d'aujourd'hui (le
modèle ne lit les débits que jusqu'à la veille) mais change celles des jours suivants ; un débit signalé pour
hier ou avant la change dans le quart d'heure. Elle ne fait rien pendant un passage complet, qui
l'attend s'il la trouve en cours.

**Rivières presque en direct** (`live_rivers.py`, dans la même tâche, une fois par heure) : les réseaux
qui donnent leurs dernières valeurs en quelques requêtes (Hub'Eau, SAIH de l'Èbre, BAFU, Autriche,
Lombardie) sont relus et le dernier débit de chaque station est publié à part (`rivers` du manifeste,
quelques Ko). L'app le met à la place de celui des estimations quand il est plus récent. Les
moyennes journalières, que le modèle lit, restent aux passages complets. Le rapport : `rivers`.

**Vigilance Météo-France** (`vigilance`, toutes les dix minutes, `vigilance/job.py`) : le bulletin de
l'Hexagone est lu dans le dépôt ouvert de Météo-France (sans clé, Licence Ouverte 2.0) et publié quand
il change (`vigilance` du manifeste, 7 Ko) : orages, pluie-inondation et crues, par département, avec
les départements que touche le bassin de chaque canyon. Rien outre-mer. Un
bulletin illisible laisse le dernier en place ; l'app juge à son heure s'il est périmé (il en sort un à
6 h et un à 16 h). Le rapport : `reports/vigilance-latest.json`. Après un changement de bassins, relancer
`tools/canyon_departments.py` (demande shapely).

Les réseaux de stations sont lus côte à côte (`parallel.py`, six à la fois au plus) ; le rapport donne
la durée de chacun (`seconds`).

**Rattrapage du matin** (`catch_up.py`, dans la tâche des relevés) : plusieurs réseaux publient la
veille après le passage de 06:40, et le suivant n'est qu'à 12:40. Une fois par heure entre 05 et 12 h
UTC, la tâche redemande les sources auxquelles la veille manque pour plus d'un dixième des stations ;
si des valeurs sont arrivées depuis la dernière publication, elle recalcule tous les canyons (sans
appel Open-Meteo) et publie ceux qui changent. `predictions/arrivals.jsonl` garde, à chaque passage
complet et à chaque vérification, ce que chaque source avait de la veille : de quoi voir à quelle
heure elles publient et ajuster la fenêtre. Le rapport : `catchUp` (`lacking`, `new`).

**Santé des sources** (onglet « Sources » de l'outil d'admin, `dcserver/predictions/health.py`) : après
chaque passage complet et chaque vérification du matin, `predictions/sources-health.json` dit, source par
source et station par station, ce qui a une valeur sur les 30 derniers jours. Une station est muette sans
valeur depuis 3 jours (5 pour l'AEMET ; 40 pour un poste Météo-France sans données horaires arrêté le
dernier jour d'un mois : relevé à la main, il est envoyé une fois par mois) ; trois stations proches arrêtées le même jour forment une alerte
« zone muette » (une source peut répondre sans erreur et ne plus rien donner pour une région) ; une source
sans aucune station à jour est en panne. Les stations sans valeur depuis 90 jours ne comptent plus.
Rien n'est demandé aux sources pour ce bilan. Le rapport : `health` (`alerts`, `sources`).

L'app affiche l'estimation du jour du fichier (moins de 14 h) ; sans réseau, ou si le serveur ne
publie plus, les jours restants du dernier fichier gardé (jusqu'à deux jours), comme une estimation
antérieure. Elle relit le manifeste toutes les 90 min, et dès que la fiche montre un débit signalé
plus récent que ceux du fichier. Le passage de 00:20 UTC (01:20 ou 02:20 à Paris) donne l'estimation
du nouveau jour. Interrupteur : `manifest feature serverPredictions off`.

## Mise en service

À faire une fois, quand le VPS (Debian 13) et le nom de domaine sont pris.

1. **DNS** : un enregistrement `A` (et `AAAA` si le VPS a une IPv6) du domaine choisi vers le VPS.
2. **Installation** (en root sur le VPS) : copier `deploy/bootstrap.sh` puis
   `bash bootstrap.sh "$(cat ~/.ssh/id_ed25519.pub)"` (depuis votre PC, la clé publique SSH). Le script met à
   jour le système, crée le compte `dc` (seul autorisé en SSH, par clé), installe Docker, le pare-feu
   (22, 80, 443), les mises à jour de sécurité automatiques, un swap de 2 Go, clone le dépôt dans
   `/srv/dc/repo` et copie les timers. Activer aussi le pare-feu du fournisseur avec les mêmes ports.
3. **Configuration** (en `dc`) : `cp /srv/dc/repo/server/deploy/env.example /srv/dc/env`, `chmod 600`,
   renseigner `DC_PEPPER` (`openssl rand -hex 32`) ; `cp .env.example .env` dans `server/deploy` avec le
   domaine et l'e-mail pour Let's Encrypt.
4. **Clé de signature**, sur votre PC, jamais dans git :
   ```bash
   openssl ecparam -name prime256v1 -genkey -noout | openssl pkcs8 -topk8 -nocrypt -out manifest-key.pem
   openssl pkey -in manifest-key.pem -pubout -outform DER | base64 -w0   # clé publique pour l'app
   ```
   Gardez une copie de `manifest-key.pem` hors du serveur (gestionnaire de mots de passe) : sans elle,
   les apps installées n'accepteraient plus aucun manifeste. La copier dans `/srv/dc/secrets/` (`chmod 600`).
5. **Démarrage** : `cd /srv/dc/repo/server/deploy && docker compose up -d --build`, puis une première
   tâche : `docker compose run --rm --no-deps jobs job catalog`. Vérifier
   `curl https://<domaine>/v1/health` et `curl https://<domaine>/v1/manifest.json`.
6. **Timers** : `sudo systemctl enable --now dc-catalog.timer dc-predictions.timer dc-reports.timer dc-app-canyons.timer dc-vigilance.timer dc-backup.timer`
   (après l'étape 7 pour le dernier). La tâche des estimations attend le premier catalogue
   (`data/catalog/current.db`). Pour l'outil d'admin, voir « Outil d'admin ».
7. **Sauvegarde** : créer un dépôt restic chez un autre fournisseur (Storage Box en SFTP, ou un bucket
   S3), `cp backup.env.example /srv/dc/backup.env`, le mot de passe restic dans
   `/srv/dc/secrets/restic-password` (et une copie ailleurs), puis `restic init`. Tester une restauration.
8. **Supervision** : trois contrôles sur healthchecks.io (tâche catalogue, `DC_HEALTHCHECKS_URL` ; tâche
   des estimations, `DC_HEALTHCHECKS_PREDICTIONS_URL`, période 6 h ; sauvegarde) et une sonde HTTP
   externe sur `/v1/health`.
9. **App** : dans `~/.gradle/gradle.properties` (ou les secrets du workflow de release),
   `dc.backendUrl=https://<domaine>` et `dc.backendPublicKey=<clé publique base64>`. Sans ces deux valeurs,
   l'app n'appelle aucun serveur. `dc.linkHost` (par défaut `dc-app.fr`) nomme le même domaine. Plusieurs clés publiques peuvent être données, séparées par des
   virgules, pour changer de clé sans bloquer les apps installées.

## Exploitation

- Messages et interrupteurs, signés à la volée :
  `docker compose run --rm --no-deps jobs manifest message-add --id site-2026-12 --level warning --fr "…" --en "…"`,
  `--link https://<domaine>/c/1000012` pour qu'un message ouvre un canyon ou une page (l'app ouvre ses
  propres liens elle-même), `… manifest message-remove --id …`, `… manifest feature communityTracks off`, `… manifest min-version 60`,
  `… manifest show`.
- Rapports de la tâche catalogue : `/srv/dc/data/reports/catalog-*.json` (fiches relues, modifiées,
  échecs). Elle ne publie rien si plus de 5 % des pages n'ont plus de nom de canyon (format du site
  changé), si plus de 30 % des fiches n'ont pas pu être lues, ou si le catalogue rétrécit (canyons
  −2 %, points −3 %, réglementations −5 %) ; healthchecks.io prévient alors par e-mail.
- Rapports de la tâche des estimations : `/srv/dc/data/reports/predictions-*.json` (canyons estimés,
  appels Open-Meteo du jour, mailles complètes, pages de débits lues, pluviomètres, vérification en direct,
  journal, modèle fantôme) ;
  dernier passage de la tâche des relevés : `/srv/dc/data/reports/reports-latest.json`.
  Lancer à la main : `docker compose run --rm --no-deps jobs job predictions` (`--dry-run` pour ne rien publier).
  Ne pas utiliser `--ids` sur une version d'avant le 30/11/2026 : elle effaçait la météo des autres canyons.
  Diagnostic en lecture seule (canyons sans estimation et pourquoi, budget, derniers passages) :
  `docker compose run --rm --no-deps -T --entrypoint python jobs /srv/dc/repo/server/tools/predictions_diag.py`.
  Export du journal (estimations qui ont reçu un débit signalé, avec lui et les variables lues) :
  `docker compose run --rm --no-deps -T --entrypoint python jobs /srv/dc/repo/server/tools/journal_export.py /srv/dc/data/journal-export.npz`,
  puis `scp dc@<domaine>:/srv/dc/data/journal-export.npz build/`.
- **Mettre à jour le serveur**, depuis votre PC, une seule commande :
  ```bash
  ssh -t dc@<domaine> /srv/dc/repo/server/deploy/update.sh
  ```
  Le script (`deploy/update.sh`) récupère la branche main, reconstruit l'image et redémarre l'API si
  l'image n'a pas été construite avec le code serveur du dépôt (son étiquette
  `fr.descentecanyon.server-source`, empreinte de `server/dcserver`, du Dockerfile et des dépendances ;
  peu importe qui a fait le `git pull` : les tâches des estimations et du catalogue le font aussi, et
  elles tournent avec l'image en place), recharge Caddy si sa configuration a changé, installe les unités systemd
  nouvelles ou modifiées, active les timers (la sauvegarde dès que `/srv/dc/backup.env` existe), lance
  en arrière-plan les tâches qui n'ont jamais tourné, puis vérifie `/v1/health`. Le relancer ne change
  rien. Le mot de passe sudo de `dc` n'est demandé que pour toucher à systemd. Options : `--rebuild`
  (reconstruire l'image quand même), `--no-jobs` (laisser les tâches attendre leur timer). La toute
  première fois, le script n'est pas encore sur le serveur : `git -C /srv/dc/repo pull` avant.
- Journaux : Caddy garde 7 jours d'accès, adresses tronquées (IPv4 /24, IPv6 /48), sans la clé
  d'installation, dans `/srv/dc/logs` (`access.log` et ses copies compressées ; dossier créé par
  `update.sh`, monté en lecture seule dans l'outil d'admin, qui en tire les totaux de la page
  « Utilisation » ; `DC_LOGS_DIR` pour un autre emplacement). L'API ne journalise pas les requêtes. La base garde, pour les traces et les votes, un
  HMAC de la clé d'installation et du réseau (avec `DC_PEPPER`, jamais stocké avec eux).
