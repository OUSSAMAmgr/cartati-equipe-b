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
La version utilisée est épinglée dans `contracts.version` (actuellement `contracts-v1.0.0`).
```bash
scripts/fetch-contracts.sh            # copie les specs du tag épinglé dans target/contracts/ (non versionné)
scripts/fetch-contracts.sh contracts-v1.1.0   # essayer une autre version avant de changer l'épinglage
```
- Source : `../cartati-socle` (ou `CARTATI_SOCLE_DIR`) ; en CI, `CARTATI_SOCLE_GIT` (URL du dépôt).
- Ce dépôt **fournit** `switch.yaml`, `token.yaml` et **consomme** `issuer.yaml` (appels B→C).
- Changer un contrat = Pull Request sur `cartati-socle` + nouveau tag, puis mise à jour de `contracts.version`.

## Lancement en local
1. Démarrer le socle : voir `cartati-socle/README.md` (`mvn install` publie aussi `cartati-commons` en local).
2. `cp .env.example .env` et remplir les valeurs.
3. `mvn -q verify` puis `mvn -pl <service> spring-boot:run` : le service s'enregistre dans l'Eureka du socle
   et devient accessible via la gateway (http://localhost:8080).

## Conventions
- Structure de chaque service identique à `user-service` du socle :
  `config/ domain/ dto/ exception/ mapper/ repository/ security/ service/ web/`, packages `com.cartati.<service>`.
- Une fonctionnalité = un ticket Jira `CFL-<n>` = une branche `feature/CFL-<n>-<slug>` = un commit `CFL-<n> ...`.
