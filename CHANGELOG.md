# Changelog — psc-ps-api

## [2026-12-03]

### Ajouté

#### Index des structures (API PM) — collection `structure`
- Nouvelle collection `structure` : une structure (personne morale) par type + identifiant + SIRET + FINESS EJ +
  code postal, reconstruite en entier
  depuis `ps` (`StructureIndexService`, agrégation `$out` : jamais à moitié remplie, index conservés). MongoDB 4.2 minimum.
- Règles : type + identifiant tirés de `oldStructureId` (1 FINESS, 3 SIRET, 4 RPPS rang), sinon FINESS › SIRET ›
  id technique ; deux variantes qui diffèrent par le SIRET, le FINESS EJ ou le code postal donnent deux structures,
  chacune retrouvable par ses identifiants ; les variantes qui ne diffèrent que par la raison sociale, le code
  commune, le secteur, le SIREN ou l'id technique (doublons C/R) sont fusionnées, la plus fréquente est affichée ;
  ordre total (résultat stable d'une reconstruction à l'autre) ; `activitySectorCode` lu dans la workSituation.
- Index : `ids`, `identifierType`+`identifier`, texte `legalCommercialName` (français), `activitySectorCode`,
  `postalCode`, `typeRank`+`nbSituations`. Créés au premier passage ; un ancien index texte (extract-structures.js) est remplacé, un ancien index unique
  `structure_identifier_uidx` est supprimé avant la reconstruction.
- `POST /v2/structure/rebuild` : lance la reconstruction en tâche de fond (`202`, `409` si déjà en cours). Appelé par pscload.
- `GET /v2/structure?identifier=&limit=` : cherche dans tous les identifiants (FINESS site, SIRET, SIREN, FINESS EJ, RPPS rang).
- `GET /v2/structure/search?legalCommercialName=&activitySectorCode=&postalCode=&limit=` : tous les mots (entiers),
  casse/accents/pluriel ignorés, filtre exact sur le secteur, préfixe sur le code postal.
- Tri commun : FINESS › SIRET › RPPS rang, puis nombre de situations. `limit` : 20 par défaut, 100 au plus.
- Le test de reconstruction est sauté sur le Mongo embarqué des tests (3.5.5, trop ancien pour l'agrégation) ;
  il passe sur un MongoDB récent.

---

## [2026-04-02]

### Modifié

#### `PUT /v2/ps` (`updatePs`)
- Un compte désactivé n'est plus rejeté avec 410 GONE lors d'un PUT
- Le compte est désormais automatiquement réactivé (`activated = now`, `deactivated = null`) avant d'appliquer la mise à jour

---

## [2026-04-01]

### Modifié

#### `GET /v2/ps/search/name` (`rechercherParNomPrenom`)
- La recherche par nom couvre désormais à la fois le nom d'état civil (`lastNameLower`) et le nom d'exercice (`professions.lastNameLower`) via un `$or` MongoDB
- Remplacement de la recherche par regex (insensible à la casse) par une recherche par égalité (`is()`) sur `professions.lastNameLower` — plus performant, utilise l'index
- Ajout du champ calculé `lastNameLower` dans `fr.ans.psc.model.Profession`, alimenté automatiquement par `setLastName()`

### Migration base de données requise
- Créer les index : `search_nom_prenom_idx` (`lastNameLower + firstNamesLowerArray`) et `search_profession_lastname_idx` (`professions.lastNameLower`)
- Exécuter le script `migration-scripts/03-migrate-profession-lastname-lower.js` pour renseigner `professions.lastNameLower` sur les documents existants

---

## [2026-03-31]

### Modifié

#### `GET /v2/ps/search/name` (`rechercherParNomPrenom`)
- La réponse retourne désormais `List<PsSearchResult>` au lieu de `List<PsNameSearchResult>`
- Chaque résultat contient :
  - `nationalId` : identifiant national du PS
  - `professionCode` : code de la première profession du PS
  - `workLocations` : liste des lieux d'exercice de la première profession, chacun avec :
    - `companyName` : raison sociale (`legalCommercialName`)
    - `companyCedexOffice` : code cedex (`cedexOffice`)

#### `GET /v2/ps/search` (`rechercherNationalIdParTraitsIdentite`)
- Inchangé — retourne toujours `List<String>` (nationalIds)

### Ajouté
- `fr.ans.psc.model.PsSearchResult` — nouveau DTO de réponse pour `/v2/ps/search/name`
- `fr.ans.psc.model.WorkLocation` — DTO représentant un lieu d'exercice

### Supprimé
- `fr.ans.psc.model.PsNameSearchResult` — remplacé par `PsSearchResult`
- Schéma `PsNameSearchResult` retiré du fichier `psc-api-maj-v2.yaml`
