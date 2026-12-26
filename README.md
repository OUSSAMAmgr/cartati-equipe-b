# CARTATI · Équipe B : Switch interbancaire

**Rôle dans le paiement** : le switch route chaque demande vers la banque émettrice et produit la compensation du soir

## Services de ce dépôt
- `switch-service` : routage BIN, journal, timeout et reversal, anti-fraude, compensation, mode panne
- `token-service` : portefeuille mobile (token ↔ PAN, cryptogramme, anti-rejeu)

Ports : switch-service 8083 · token-service 8084

## Dépendances
- **cartati-socle** (dépôt de la cellule DevOps) : discovery (Eureka), gateway, user-service, bibliothèque
  `cartati-commons`, contrats OpenAPI (`contracts/`) et environnement d'intégration commun (`infra/`).
  Ce dépôt ne contient **aucune copie** du socle.
- Le frontend est dans le dépôt commun **cartati-frontend** (réalisé en fin de projet par les 3 équipes).

## Contrats d'API (épinglés)
Les contrats vivent uniquement dans `cartati-socle/contracts/` ; ce dépôt n'en garde **aucune copie**.
La version utilisée est épinglée dans `contracts.version` (actuellement `contracts-v1.4.0`).
```bash
scripts/fetch-contracts.sh            # copie les specs du tag épinglé dans target/contracts/ (non versionné)
scripts/fetch-contracts.sh contracts-v1.1.0   # essayer une autre version avant de changer l'épinglage
```
- Source : `../cartati-socle` (ou `CARTATI_SOCLE_DIR`) ; en CI, `CARTATI_SOCLE_GIT` (URL du dépôt).
- Ce dépôt **fournit** `switch.yaml`, `token.yaml` et **consomme** `issuer.yaml` (appels B→C) ; il publie et lit
  les messages Kafka de `events.yaml` (`payment.reversal`, `payment.status`, `clearing.file.ready`).
- Changer un contrat = Pull Request sur `cartati-socle` + nouveau tag, puis mise à jour de `contracts.version`.
- `mvn verify` (lancé à la racine) récupère lui-même les specs du tag épinglé (profil Maven `fetch-contracts`,
  `-Dcontracts.fetch.skip=true` pour s'en passer).

### Tests de contrat (`switch-service/src/test/java/.../contract/`)
- `SwitchContractTest` : requêtes et réponses du switch (décision, rejeu, 409, refus, 422, EN_ATTENTE, relais OTP,
  journal) validées contre `switch.yaml` ; après chaque test, toutes les requêtes reçues par l'émetteur simulé
  sont validées contre `issuer.yaml`.
- `IssuerStubContractTest` : chaque stub de `infra/wiremock/issuer-service` est servi et sa réponse validée contre
  `issuer.yaml`.
- Un écart (champ renommé, type changé, statut HTTP non documenté, valeur hors enum) fait échouer le build :
  le code ne peut pas s'éloigner du contrat sans que le contrat change d'abord (PR sur cartati-socle + tag).

## CI/CD (`.github/workflows/ci.yml`)
| Job | Quand | Rôle |
|---|---|---|
| `build` | toujours | `mvn verify` : unitaires, Testcontainers, tests de contrat sur la spec épinglée |
| `contracts-pin` | toujours | si `contracts.version` change : `openapi-diff` entre l'ancien et le nouveau tag sur `switch.yaml`, `issuer.yaml` et `token.yaml`, bloquant sans version majeure (`check-compat.sh` du socle) |
| `image` | push | `ghcr.io/<owner>/switch-service:<sha>` + `develop` ou `latest` (contexte `socle` = clone de cartati-socle) |
| `deploy` | push `main` | `repository_dispatch` « deploy » vers cartati-socle (`equipe-b`, tag = SHA) ; le socle déploie en SSH avec retour arrière |

Variable `SOCLE_REPOSITORY` (défaut `<owner>/cartati-socle`) ; secrets `SOCLE_READ_TOKEN`, `PACKAGES_TOKEN`
(lecture de `cartati-commons` sur GitHub Packages), `SOCLE_DISPATCH_TOKEN` (sans lui, pas de déploiement).

## Environnement local (`infra/docker-compose.local.yml`)
Lance uniquement les dépendances propres à l'équipe ; **suppose le socle démarré**
(`cd ../cartati-socle/infra && docker compose up -d` : Eureka 8761, Kafka 9092, Redis 6379, Jaeger 4318).
```bash
cp .env.example .env                      # remplir DB_PASSWORD et SPRING_DATA_REDIS_PASSWORD
cd infra && docker compose -f docker-compose.local.yml --env-file ../.env up -d --wait
cd .. && set -a && . ./.env && set +a && mvn -pl <service> spring-boot:run
```
| Conteneur | Port hôte | Rôle |
|---|---|---|
| `postgres-switch` | 127.0.0.1:15434 | Base de switch-service (`cartati_switch`) |
| `postgres-token` | 127.0.0.1:15435 | Base de token-service (`cartati_token`) |
| `issuer-service-stub` | 127.0.0.1:8085 | Stub WireMock de l'émetteur (équipe C), même port que le vrai service |

Le client sortant lit l'URL de l'émetteur dans `ISSUER_URL` : `http://localhost:8085` pointe sur le stub.
Chaque service a sa propre base : exporter `DB_URL` dans le terminal du service lancé (voir `.env.example`).
Le stub (`infra/wiremock/issuer-service/mappings/`) suit `issuer.yaml` du tag épinglé : `POST /authorizations`,
`GET /authorizations/{id}`, `/otp/challenge`, `/otp/verify` (`123456` = bon OTP), `/reversals` (`RELEASED`). Cartes de test :

| 4 derniers chiffres du PAN | Réponse du stub |
|---|---|
| `0002` | `REFUSEE` / `SOLDE_INSUFFISANT` |
| `0003` | `REFUSEE` / `CARTE_BLOQUEE` |
| `0004` | `EN_ATTENTE` / `OTP_REQUIRED` (3 essais) ; OTP `123456` → `AUTORISEE`, autre → `REFUSEE` / `OTP_INVALIDE` |
| `0005` | **réponse tardive** (7 s) : `AUTORISEE` arrive après le budget de timeout (B→C 5 s) ; le client doit couper à temps, rester `EN_ATTENTE` et ne jamais utiliser cette réponse |
| `0006` | `REFUSEE` / `PLAFOND_DEPASSE` |
| autre | `AUTORISEE`, code `A1B2C3` |


**Image Docker du service** (environnement commun, `cartati-socle/infra`) : `<service>/Dockerfile`, contexte =
racine de ce dépôt + contexte nommé `socle` pour compiler `cartati-commons` sans le copier ici
(modèle dans `cartati-socle/infra/README.md`). Activée par `COMPOSE_PROFILES=equipe-b` côté socle.

## Lancement en local
1. Démarrer le socle : `cd ../cartati-socle && mvn -q install` (publie `cartati-commons` en local), puis
   `cd infra && docker compose up -d`. Démarrer l'environnement local de l'équipe (ci-dessus).
2. `cp .env.example .env` et remplir les valeurs.
3. `mvn -q verify` puis `mvn -pl <service> spring-boot:run` : le service s'enregistre dans l'Eureka du socle
   et devient accessible via la gateway (http://localhost:8080).

## switch-service
- Port 8083, Swagger UI : http://localhost:8083/swagger-ui.html (bouton « Authorize » : coller un accessToken).
- Package `com.cartati.switching` (`switch` est un mot réservé de Java).
- Base PostgreSQL `cartati_switch`, schéma par migrations Flyway (`switch-service/src/main/resources/db/migration`).
- Tests : `mvn -q verify` démarre un PostgreSQL **Testcontainers** (Docker requis) partagé par toute la suite
  (`PostgresIntegrationTest`) ; requêtes authentifiées par `jwt()` de spring-security-test.
- Image : `docker build -f switch-service/Dockerfile --build-context socle=../cartati-socle -t cartati/switch-service .`

### Routage BIN et journal
- Table `bin_ranges` (plage de BIN → émetteur, la plus étroite l'emporte) ; BIN **453210** → `BANK_C`
  (issuer-service). Mise en cache dans Redis (`cartati:switch:bin-routes::<bin>`, TTL `cartati.switch.bin-cache-ttl`,
  10 min). Redis en panne : la base répond (fail-open), le paiement n'échoue pas. BIN inconnu : 422 `BIN_INCONNU`.
- Journal `transactions` : une ligne par `transactionId` (clé primaire = idempotence), inscrite **EN_ATTENTE
  avant l'appel à l'émetteur**, PAN masqué uniquement (ni PAN complet, ni CVV). Doublon : la décision stockée est
  rejouée sans rappeler l'émetteur ; même `transactionId` avec une autre demande : 409 `IDEMPOTENCY_CONFLICT`.

### Appel des émetteurs (résilience)
`POST /api/switch/authorizations` et `POST /api/switch/authorizations/{id}/otp` (jeton de service de
l'acquéreur), `GET /api/switch/transactions/{id}` (service, ADMIN, RESILIENCE_TESTER). Émetteurs dans
`cartati.switch.issuers.<id>.base-url` : `BANK_C` = `ISSUER_URL` (défaut `lb://issuer-service` via Eureka ;
en local `http://localhost:8085`, vrai service ou stub). Par émetteur :

```
Bulkhead (50 appels simultanés) ─► CircuitBreaker ─► TimeLimiter 5 s ─► RestClient (connexion 1 s, lecture 5 s)
```
| Ce qui arrive | Réponse à l'acquéreur | Journal |
|---|---|---|
| Décision de l'émetteur | AUTORISEE / REFUSEE / EN_ATTENTE `OTP_REQUIRED` | idem |
| Pas de réponse en 5 s, connexion coupée, réponse incohérente, 409 | EN_ATTENTE `ISSUER_TIMEOUT` (≤ 5 s) | `reversalStatus: PENDING` + reversal publié (voir ci-dessous) |
| Circuit ouvert, bulkhead plein, connexion refusée, 5xx | REFUSEE `BANQUE_INDISPONIBLE`, immédiat | idem |
| 404 `CARTE_INCONNUE` (PAN inconnu dans un BIN connu) | REFUSEE `FRAUDE_SUSPECTEE` | idem |

Circuit (fenêtre de 20 appels, au moins 10) : ≥ 50 % d'échecs → OUVERT 10 s → DEMI-OUVERT (3 appels d'essai)
→ FERMÉ ou de nouveau OUVERT. Un refus 4xx n'est pas un échec. Pas d'indicateur de santé sur les circuits
(un émetteur en panne ne rend pas le switch « unhealthy »). Métriques : `/actuator/prometheus`
(`resilience4j_circuitbreaker_state`...). Pas de Retry : l'incertitude est levée par le reversal.

### Traçage distribué (L16, config dans cartati-commons)
Chaque autorisation continue la trace de l'acquéreur (`traceparent` W3C) et la prolonge jusqu'à l'émetteur ; le
`transactionId` est en tag des spans et en baggage. L'appel à l'émetteur part d'un thread virtuel (TimeLimiter) :
l'exécuteur `issuerCallExecutor` est enveloppé par `TracingExecutors.propagating` (`IssuerCallConfig`), doublon du
mode panne compris. Événements Kafka : spans producteur (relais de l'outbox) et consommateur. Export par
`MANAGEMENT_OTLP_TRACING_ENDPOINT` (Compose : `http://jaeger:4318/v1/traces`). Test :
`AuthorizationTracingIntegrationTest`.

Métriques (L16, dashboard Grafana du socle « CARTATI · Vue d'ensemble des paiements ») :
`cartati_switch_authorizations_total{issuer, channel, step=REQUEST|OTP, status, refusal_code, pending_reason}`
(`AuthorizationMetrics` : une issue par transaction et par étape, rejeux non comptés, refus sans appel à
l'émetteur compris), `cartati_switch_fraud_refusals_total{rule}`, Resilience4j (`resilience4j_circuitbreaker_*`,
`_bulkhead_*`, `_timelimiter_*`), lag des consommateurs Kafka, outbox (`cartati_outbox_*`, commons).

### Événements Kafka (contrat `events.yaml`)
- Outbox transactionnelle de `cartati-commons` (tables `outbox_events`, `processed_events`, migration V3) :
  chaque changement du journal (décision, timeout, refus) écrit un `PaymentStatusChanged` (`source: SWITCH`) sur
  `payment.status` **dans la même transaction** ; le relais le publie ensuite (`acks=all`, idempotent). Kafka
  arrêté : le paiement fonctionne, les événements attendent en base. Un doublon rejoué ne publie rien.
- Topics créés au démarrage avec leur `.DLT` (`KafkaTopicsConfig`). Local : Kafka du socle (`localhost:9092`) ;
  Compose : `SPRING_KAFKA_BOOTSTRAP_SERVERS=kafka:19092`.
- Tests : sans Kafka par défaut (relais coupé, événements lus dans `outbox_events` et validés contre
  `events.yaml`) ; `KafkaIntegrationTest` démarre un vrai Kafka (Testcontainers, `apache/kafka:3.9.1`).

### Reversal automatique (timeout B→C)
1. Pas de réponse de l'émetteur en 5 s (ou réponse ambiguë) : journal EN_ATTENTE `ISSUER_TIMEOUT`,
   `reversalStatus: PENDING`, et **dans la même transaction** un `PaymentReversalRequested` sur
   `payment.reversal` (outbox). Jamais de nouvel appel d'autorisation, donc jamais de second débit.
2. L'émetteur libère la provision (ou pose une pierre tombale) et publie son accusé sur `payment.status`
   (`source: ISSUER`). `IssuerStatusListener` (idempotent par `eventId`) passe le journal à ANNULEE (ou REFUSEE
   si l'émetteur avait refusé), `reversalStatus: ACKNOWLEDGED`, et publie le nouveau statut pour l'acquéreur.
3. Pas d'accusé après `cartati.switch.reversal.retry-after` (1 min) : `ReversalRetryJob` (toutes les 30 s,
   `FOR UPDATE SKIP LOCKED`, sûr à 2 répliques) republie le reversal (`attempt` + 1) jusqu'à l'accusé.

### Capture et annulation (L13)
- `POST /api/switch/captures` (SERVICE) : relais de `POST /api/issuer/captures`. Le switch contrôle d'abord son
  journal (404 inconnue, 409 `TRANSITION_INTERDITE` si pas AUTORISEE, 422 `MONTANT_SUPERIEUR_AUTORISE`) ; déjà
  capturée du même montant : journal rejoué (`Idempotent-Replayed`) sans rappeler C, autre montant : 409
  `IDEMPOTENCY_CONFLICT`. Seule la confirmation de C passe le journal à CAPTUREE (+ `payment.status`).
- `POST /api/switch/authorizations/{id}/cancel` (SERVICE) : reversal `MERCHANT_CANCEL` envoyé à C par la voie HTTP
  synchrone ; AUTORISEE → ANNULEE (+ `payment.status`), déjà ANNULEE : rejoué, autre statut : 409.
- `POST /api/switch/refunds` (SERVICE, `Idempotency-Key` = `refundId`) : entrée CAPTUREE ou REMBOURSEE exigée (409),
  montant > capturé → 422 `REMBOURSEMENT_EXCESSIF` sans appel ; sinon relais de `POST /api/issuer/refunds`, qui
  fait foi (somme ≤ capturé sous son verrou). La confirmation est inscrite dans `refunds` (V6, une ligne par
  `refundId`, base de la compensation L14) et reportée sur le journal : cumul = `refundedTotal` de C (jamais en
  baisse), REMBOURSEE s'il l'annonce (+ `payment.status`). `refundId` déjà confirmé : rejoué sans rappeler C,
  autre montant ou autre transaction : 409. Conflit de version entre remboursements simultanés : réessai.
- Même chaîne de résilience que l'autorisation (Bulkhead → CircuitBreaker → TimeLimiter 5 s, mode panne compris),
  pas de Retry interne. Refus de C 404/409/422 relayé avec son `code` ; pas de réponse, connexion refusée, circuit
  ouvert : **503 `BANQUE_INDISPONIBLE`**, journal inchangé, l'opération (idempotente chez C) peut être redemandée.

### Compensation du soir (L14)
- **Journée de compensation** `D` = `[D-1 23:00Z, D 23:00Z)` (`cartati.switch.clearing.cutoff`). Contenu : captures
  (montant capturé, date **de l'émetteur** : `CaptureResponse.capturedAt`, colonne `captured_at`, V7) et
  remboursements (`refunds.refunded_at`, date de l'émetteur) de l'émetteur dans la période. Ni autorisations non
  capturées, ni refus, ni annulations : ils ne déplacent pas d'argent.
- **Job Spring Batch** `clearingJob` (dépôt des jobs dans la base du switch, tables `BATCH_*` par Flyway V8) :
  `clearingExtractStep` (chunk de 500 : curseur JDBC sur le journal → `clearing_file_lines`) puis
  `clearingPublishStep` (tasklet : CSV, totaux de contrôle, SHA-256, fichier READY et `ClearingFileReady` dans
  l'outbox, **une seule transaction**). Échec : fichier FAILED, 500 `COMPENSATION_ECHOUEE`.
- **CSV** `H` (fichier, émetteur, journée, rang, période, date) / `D` (une ligne par opération, PAN masqué) / `T`
  (nombre de lignes, captures, remboursements, net = captures − remboursements). Format exact : contrat
  `downloadClearingFile`.
- **Déclenchement** : batch planifié `ClearingScheduler` (cron `0 1 23 * * *` UTC, journée qui vient de se clore ;
  `cartati.switch.clearing.schedule-enabled=false` pour le couper) ; console `POST /api/switch/clearing/files`
  (ADMIN, RESILIENCE_TESTER ; `{"businessDate", "issuerId"}` facultatifs, journée en cours couverte jusqu'à maintenant).
  Chaque déclenchement manuel produit un nouveau rang (`sequence`) ; un seul fichier planifié par émetteur et par
  journée même avec 2 répliques (index unique partiel `uk_clearing_files_scheduled`, test à 4 lancements simultanés).
- **Lecture** (ADMIN, RESILIENCE_TESTER, SERVICE) : `GET /api/switch/clearing/files[?businessDate=&issuerId=]`,
  `GET /api/switch/clearing/files/{fileId}`, `GET /api/switch/clearing/files/{fileId}/content` (`text/csv`).
  L'émetteur reçoit `clearing.file.ready` (clé = `fileId`) et télécharge le contenu avec son jeton de service.
- Démo : `curl -X POST -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' -d '{}'
  http://localhost:8080/api/switch/clearing/files`.

### Mode panne (testeur de résilience)
`POST /api/switch/admin/fault-mode` (rôle **RESILIENCE_TESTER** seul ; `GET` aussi ADMIN ; `DELETE` lève tout) :
`{"issuerId":"BANK_C"|"ALL","mode":"…","delayMs":…,"durationSeconds":…}`. Pannes stockées en base
(`fault_modes`, partagées par les répliques, relues au plus toutes les secondes), injectées par `FaultInjector`
**sous** le TimeLimiter et le CircuitBreaker : c'est le vrai code de résilience qui réagit.

| Mode | Simulation | Comportement attendu |
|---|---|---|
| `SLOW_BANK` (`delayMs`) | attente avant l'appel | ≤ 5 s : décision normale, plus lente ; > 5 s : EN_ATTENTE `ISSUER_TIMEOUT` + reversal, la demande n'est jamais partie (pierre tombale chez C) |
| `BANK_DOWN` | échec « non délivré » sans appel | REFUSEE `BANQUE_INDISPONIBLE`, circuit ouvert après 10 appels (réponse immédiate) |
| `LOST_RESPONSE` | appel réel, réponse jetée | EN_ATTENTE `ISSUER_TIMEOUT` + reversal : C libère sa provision, paiement ANNULEE |
| `DUPLICATE_MESSAGE` | autorisation, capture, annulation ou remboursement envoyés 2 fois en parallèle (même `Idempotency-Key` ; pas l'OTP) | décision normale, un seul débit chez C (second message rejoué) |
| `NONE` | lève la panne de l'émetteur | retour à la normale (le circuit se referme après 10 s + 3 appels d'essai) |

### Anti-fraude
Évaluée sur chaque nouvelle demande (pas sur un doublon rejoué), après le journal et avant l'émetteur : une
règle déclenchée → REFUSEE `FRAUDE_SUSPECTEE` sans appel à l'émetteur (rien n'est provisionné, pas de reversal).

| Règle | Défaut (`cartati.switch.fraud.*`) | Mise en œuvre |
|---|---|---|
| Montant inhabituel | > 1 000 000 centimes (10 000,00 MAD) | comparaison `Money`, sans Redis |
| Vélocité | > 20 demandes par carte et par minute | Redis `INCR` + `PEXPIRE` atomiques (script Lua), chaque tentative compte |
| Pays incohérent | autre pays que le dernier vu depuis < 1 h | Redis, mis à jour seulement par une demande acceptée |

Clés Redis `cartati:switch:fraud:*:<empreinte>` : empreinte = HMAC-SHA256 du PAN avec `SWITCH_CARD_HASH_KEY`
(base64, 32 octets, **obligatoire**, dans `.env`), jamais le PAN. Redis indisponible : vélocité et pays sautés
(fail-open), le montant reste contrôlé. Métrique `cartati_switch_fraud_refusals_total{rule}`.

## token-service (portefeuille mobile, L15)
- Port 8084, Swagger UI : http://localhost:8084/swagger-ui.html. Package `com.cartati.token`, base `cartati_token`.
- **Vault** (table `tokens`) : un token de 16 chiffres (plage réservée `990000`, clé de Luhn valide, absente de
  la table BIN du switch) par carte et par téléphone. PAN **chiffré AES-256-GCM** (`PAN_ENCRYPTION_KEY`),
  empreinte HMAC (`PAN_HMAC_KEY`), PAN masqué pour l'affichage ; jamais de CVV. Le téléphone ne voit que le token.
- `POST /api/token/tokens` (provisioning) : jeton de service de **`issuer-service` uniquement**
  (`cartati.token.provisioning-clients`), idempotent sur (carte, téléphone) grâce à l'index unique partiel
  `uk_tokens_active_card_device` (deux demandes simultanées → un seul token, testé). `userId` = porteur.
- `GET /api/token/tokens` : le porteur (CLIENT) voit ses tokens ; émetteur, ADMIN, AGENT : tous (`cardId`).
- `DELETE /api/token/tokens/{token}` : porteur propriétaire ou émetteur → `SUSPENDED` (définitif, idempotent) ;
  un nouveau provisioning crée un nouveau token.
- Clés manquantes : le service refuse de démarrer (message explicite), aucune valeur par défaut.

### Cryptogramme et anti-rejeu (CFL-45)
- `POST /api/token/tokens/{token}/cryptograms` (porteur propriétaire) : ATC incrémenté **sous verrou de la ligne
  du token** (`SELECT ... FOR UPDATE`, deux demandes simultanées → deux ATC distincts), cryptogramme =
  `HMAC-SHA256(token, montant, devise, ATC, horodatage)` avec `CRYPTOGRAM_KEY`, base64url, **valable 60 s**.
  La valeur n'est pas stockée (table `cryptograms` : données signées, recalcul à la vérification).
- `POST /api/token/detokenize` (jeton de service de **`switch-service` uniquement**, absent de la gateway) :
  token actif → HMAC recalculé pour CE montant (`CRYPTOGRAMME_INVALIDE`) → expiration (`CRYPTOGRAMME_EXPIRE`) →
  consommation atomique `UPDATE cryptograms SET used_at = ... WHERE used_at IS NULL` (`CRYPTOGRAMME_REJOUE` ;
  8 appels simultanés → 1 succès, testé) → ATC strictement croissant `UPDATE tokens SET last_accepted_atc = :atc
  WHERE last_accepted_atc < :atc` (un QR plus ancien qu'un QR déjà payé → `CRYPTOGRAMME_REJOUE`). Même
  `transactionId` déjà servi → même réponse. Réponse : PAN, expiration, jamais de CVV.

### Paiement WALLET dans le switch
1. Même `transactionId` déjà au journal → réponse rejouée **sans rappeler le token-service** (empreinte calculée
   sur le QR : token, ATC, cryptogramme).
2. Détokenisation (`cartati.switch.token-service`, `TOKEN_SERVICE_URL`, défaut `lb://token-service`) : 1 s de
   lecture, 0,5 s de connexion, circuit breaker `token-service` (seules les pannes comptent), pas de Retry
   (l'appel consomme le cryptogramme).
3. Refus du token-service (422, 404) → **REFUSEE / FRAUDE_SUSPECTEE**, émetteur `TOKEN_SERVICE`, PAN masqué =
   token masqué, **l'émetteur n'est jamais appelé**. Token-service en panne, lent ou circuit ouvert →
   REFUSEE / BANQUE_INDISPONIBLE (aucun débit possible).
4. Sinon : la carte retrouvée suit le chemin normal (routage BIN, anti-fraude, émetteur) avec `tokenized: true`
   et sans CVV.

### JWT sans le socle complet
Le service valide les JWT de user-service (cartati-commons) en lisant son JWKS
(`CARTATI_SECURITY_JWT_JWKSETURI`, défaut `http://localhost:8080/.well-known/jwks.json` via la gateway).
La stack locale de l'équipe ne contient pas user-service :
- soit démarrer le socle (`cd ../cartati-socle/infra && docker compose up -d`) et se connecter par
  `POST http://localhost:8080/api/auth/login` ;
- soit fixer la clé publique (`CARTATI_SECURITY_JWT_PUBLICKEY`, X.509 PEM ou base64 sur une ligne) qui
  correspond à une clé privée de test, et signer soi-même ses jetons (claims `iss=cartati-user-service`,
  `aud=cartati`, `roles=[...]`).

## Conventions
- Structure de chaque service identique à `user-service` du socle :
  `config/ domain/ dto/ exception/ mapper/ repository/ security/ service/ web/`, packages `com.cartati.<service>`.
- Une fonctionnalité = un ticket Jira `CFL-<n>` = une branche `feature/CFL-<n>-<slug>` = un commit `CFL-<n> ...`.
__
