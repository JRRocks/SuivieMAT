# Workflow — ScanList

> **Fichier de mémoire longue durée.** Architecture technique et suivi d'avancement.
> **Règle absolue :** mettre à jour le tableau d'avancement (§ 6) et le journal (§ 7)
> à chaque évolution majeure, et systématiquement avant/après un `/clear`.
>
> Dernière mise à jour : 2026-12-04 — *Parenthèses d'une formule OCR mises bout à bout (1.17) ;
> mise à jour cherchée à chaque ouverture (1.16) ;
> mode et formule retenus par dossier, base en version 4 (1.15)*

---

## 1. Architecture générale

**MVVM + Repository**, une seule `Activity`, navigation intégralement Compose.

```
┌─────────────────────────────────────────────────────────┐
│  UI  (Jetpack Compose)                                   │
│  MainActivity → NavHost → écrans (Menu, Scan, Détail…)   │
└────────────────────────┬────────────────────────────────┘
                         │ StateFlow<UiState> / events
┌────────────────────────┴────────────────────────────────┐
│  ViewModels  (Hilt)                                      │
│  ScanViewModel · FolderViewModel · CompareViewModel …    │
└────────────────────────┬────────────────────────────────┘
                         │
┌────────────────────────┴────────────────────────────────┐
│  Domain / Repository                                     │
│  FolderRepository · ScanRepository · CompareEngine       │
│  RegexRuleRepository · CsvCodec · ExportManager          │
└──────────┬───────────────────────────────┬──────────────┘
           │                               │
┌──────────┴──────────┐        ┌───────────┴──────────────┐
│  Data (Room + DS)   │        │  Scanner (CameraX+MLKit) │
│  DAO · Entities     │        │  BarcodeAnalyzer         │
│  DataStore prefs    │        │  OcrAnalyzer + RegexEng. │
└─────────────────────┘        └──────────────────────────┘
```

### Découpage en packages

> Ce chemin est le *namespace* Kotlin du code source, volontairement distinct de
> l'`applicationId` (`com.suiviemat.app`) depuis le 2026-09-25 — voir décision 23 de
> `contexte.md` et `outils.md` § 3.

```
com.scanlist.app
├── data
│   ├── db          (ScanListDatabase, entity/Entities.kt, dao/, Converters)
│   ├── prefs       (SettingsDataStore, EmailPrefs)
│   ├── csv         (CsvCodec RFC 4180, ScanCsvBuilder, CompareCsvBuilder)  ✅ phase 8
│   │                (CsvText : des octets d'un fichier à son texte, encodage
│   │                d'Excel compris ; NameCsv : lecture du fichier de noms,
│   │                colonnes repérées par leur en-tête)                  ✅ 2026-12-02
│   │                (InventoryCsvBuilder, JournalCsvBuilder : les deux
│   │                fichiers d'un dossier suivi, décision 38)           ✅ 2026-12-02
│   └── repository  (Folder / Scan / RegexRule / Compare ; Tracking : le journal
│                    du suivi, écrit avec l'état du stock)                ✅ 2026-12-02
├── domain
│   ├── model       (Enums : ScanMode, FolderKind, MatchState… + ScanValue)
│   ├── compare     (CompareEngine, CompareOutcome ; CompareOverview :
│   │                dossiers et sessions par date — pur, testable)      ✅ 2026-10-27
│   ├── regex       (RegexRuleEngine : validation, extraction ;
│   │                RegexSuggester : formules déduites d'exemples)      ✅ 2026-10-26
│   ├── search      (FolderSearch : filtre casse + accents)              ✅ phase 6
│   ├── folders     (FolderTimeline : période et moment d'activité d'un dossier,
│   │                semaine du lundi — pur, testable)                   ✅ 2026-10-27
│   ├── nfc         (NfcValue : choix NDEF/UID, decodage RTD_TEXT — pur, testable)
│   ├── names       (AssignedName : mise en forme d'un nom ; NameImport :
│   │                rapprochement d'un fichier de noms avec un dossier, plan
│   │                d'import ; NameSuggestions : noms proposés à la saisie
│   │                — pur, testable)                                    ✅ 2026-12-02
│   ├── tracking    (StockEngine : verdict d'une perception ou d'une
│   │                réintégration, en mémoire ; NameChangeMovements : ce
│   │                que vaut un nom posé à la main ; StockDates : date du
│   │                dernier mouvement — pur, testable, décision 38)     ✅ 2026-12-02
│   ├── scan        (ScanMemory : le mode et les formules qu'un dossier ou une
│   │                comparaison a retenus ; ScanMemoryResolver : quelle formule
│   │                remettre, dans quel mode rouvrir, quoi retenir — pur,
│   │                testable, décision 40)                              ✅ 2026-12-02
│   ├── share       (SharedPayload : dossier entier ou comparaison ; ShareCodec :
│   │                octets versionnés, compressés, à empreinte ; ShareFrames : morceaux
│   │                de 32 Ko et accusé ; ShareInvites : ce que porte le QR code ;
│   │                FolderMerge, ComparisonMerge : la fusion)          ✅ 1.19
│   └── update      (AppVersion : comparaison numérique des versions ;
│                    ReleaseCatalog : ReleaseParser [réponse de GitHub],
│                    UpdateResolver [proposer ou non, quel APK], UpdatePolicy
│                    [cadence] — pur, testable)                          ✅ 2026-11-09
├── di              (AppModule : Room + DAO)
├── scanner
│   ├── BarcodeAnalyzer       (ImageAnalysis.Analyzer, filtré par mode)  ✅ phase 4
│   ├── ScanDebouncer         (verrou anti-rebond post-validation)       ✅ phase 4, rôle révisé le 2026-08-24
│   ├── ScanConsensus         (validation par lectures identiques + garde d'ambiguïté) ✅ 2026-08-24
│   ├── ScanFeedback          (vibration et bip du seul scan réussi,
│   │                          décisions 33 et 39)                       ✅ phase 4
│   ├── OcrAnalyzer           (ImageAnalysis.Analyzer, texte brut)       ✅ phase 5
│   ├── AnalysisRotation      (orientation physique → rotation d'analyse) ✅ phase 9
│   └── NfcTagDecoder         (pont Tag Android → NfcValue)
├── ui
│   ├── theme       (ScanListTheme [style « Bleu de travail », décision 27 :
│   │                Source Sans 3 / Source Code Pro embarquées], ShellColors
│   │                [en-tête bleu], CompareColors : rouge = à valider,
│   │                vert = validé ; gris réservé aux bandeaux neutres ;
│   │                TrackingColors : vert = en stock, orange = perçu)
│   ├── navigation  (Routes, ScanListNavHost, MainNavigationBar [barre du bas,
│   │                trois onglets, décision 28])
│   ├── common      (ScanListScaffold [en-tête bleu, compteur à droite du titre,
│   │                bande de comparaison dessous], HeaderCounter, MenuCard,
│   │                PrimaryButton, SecondaryButton ; ScanModePicker dans son
│   │                propre fichier, avec les échantillons d'étiquette dessinés ;
│   │                TimelineRow, lignes des listes par date de Dossiers et Comparer)
│   ├── folders     (liste filtrable, actions, détail, export + VM)      ✅ phase 6
│   │                (AssignedNames : « Ajouter un nom », fenêtre « Attribuer
│   │                un nom », résumé d'import ; NameImportViewModel,
│   │                décision 36)                                        ✅ 2026-12-02
│   ├── scan        (CameraPreview [réticule à remplissage progressif],
│   │                CameraPermissionGate, ScanViewModel, ScanScreens,
│   │                OcrPanel [PatternPill + CaptureToggleButton +
│   │                PatternEditorSheet + RegexLibrarySheet, partagée,
│   │                étape 4 de la refonte], RegexGeneratorSheet,
│   │                FormulaSheetParts [en-tête à croix, lignes à cocher,
│   │                bouton fixe : étape 7, décision 31],
│   │                NfcScanSurface)                                     ✅ phases 4-5
│   ├── compare     (onglet [CompareHomeScreen + CompareHomeViewModel],
│   │                session, CompareSections partagées,
│   │                CompareStartViewModel, CompareSessionViewModel)   ✅ phase 8
│   ├── tracking    (TrackingScreens : état du stock, historique, choix du
│   │                mode ; TrackingViewModel ; TrackingScanParts : le nom
│   │                rappelé dans l'en-tête du scan, la fenêtre du nom, la
│   │                fenêtre d'ajout d'un numéro absent, décision 38)    ✅ 2026-12-02
│   ├── share       (ShareComponents [feuilles, fenêtres d'arrivée, écrans d'échec,
│   │                NearbyPermissionGate], SendScreen + SendViewModel,
│   │                ReceiveScreen + ReceiveViewModel)                  ✅ 1.19
│   ├── settings    (EmailPrefsScreen)
│   └── update      (UpdateViewModel [porté par l'Activity], UpdateUi :
│                    UpdateHost [fenêtre posée à la racine de la navigation],
│                    AppVersionFooter [pied de l'onglet Nouveau scan])    ✅ 2026-11-09
├── export          (ExportManager, ExportFileName)                     ✅ phase 7
├── share           (PhoneLink + NearbyPhoneLink : la liaison des services Google ;
│                    NearbyPermissions ; QrCodes : le QR code dessiné par ZXing) ✅ 1.19
└── update          (UpdateRepository : interrogation de GitHub, téléchargement
                     contrôlé, intention d'installation — seul code réseau) ✅ 2026-11-09
```

Hors de l'application, à la racine du dépôt : `ocrbench/` (banc de mesure OCR, § 3 ter),
`verif-maj/` (vérification de la mise à jour sur émulateur, § 3 quater), `verif-noms/`
(mise à jour par-dessus la version précédente, puis attribution et import des noms, sur
émulateur) et `verif-suivi/` (même principe pour le suivi : mise à jour par-dessus la
1.13, stock, historique, fenêtre du nom, export en deux fichiers). `docs/previews/` garde
les aperçus soumis à l'utilisateur avant le code.

> `CameraPreview` vit dans `ui/scan` et non dans `scanner/` : c'est un composable Compose,
> alors que `scanner/` ne contient que du code sans dépendance à l'UI.

## 2. Modèle de données (Room)

> **Version 4 de la base depuis l'application 1.15** (2026-12-02). La migration 1 → 2
> (`ScanListDatabase.MIGRATION_1_2`, application 1.13) ajoute `scan_items.assignedName`
> et retire la table dormante `intruder_entries` ; la migration 2 → 3 (`MIGRATION_2_3`,
> application 1.14) ajoute la table `movements`, le journal du suivi ; la migration
> 3 → 4 (`MIGRATION_3_4`) ajoute sept colonnes, le mode et les formules retenus par un
> dossier ou une comparaison (décision 40). Aucune ne touche à une ligne existante.
> Elles sont écrites à la main, sans repli destructif : une migration manquante doit se
> voir, jamais effacer les dossiers du téléphone. `DatabaseMigrationTest` reconstruit
> la base des versions 1, 2 et 3 d'après leur schéma exporté (`app/schemas/…`), l'ouvre
> par le chemin de l'application, et vérifie que deux migrations faussées exprès sont
> refusées.

> **Décision d'implémentation :** les entités Room servent directement de modèles
> métier (`data/db/entity/Entities.kt`). Une couche de mapping entité ↔ modèle
> ajouterait plusieurs centaines de lignes sans bénéfice à cette échelle, la logique
> métier étant déjà isolée dans `domain/` (`CompareEngine`, `RegexRuleEngine`,
> `ScanValue`), testable sans Android.

### `folders`
| Colonne | Type | Note |
|---|---|---|
| `id` | Long PK auto | |
| `name` | String | nom affiché dans la liste déroulante |
| `kind` | enum | `SCAN` ou `COMPARISON` |
| `defaultScanMode` | enum | dernier mode utilisé : celui dans lequel le dossier se rouvre (décision 40) |
| `createdAt` / `updatedAt` | Long | epoch ms |
| `ocrPattern` / `ocrGroupIndex` | String? / Int | *(version 4)* dernière formule OCR du dossier et son groupe capturé |
| `qrPattern` | String? | *(version 4)* dernier filtre de conformité en Code 2D |
| `barcodePattern` | String? | *(version 4)* dernier filtre de conformité en Code-barres |

Une formule **par mode**, null tant que ce mode n'en a pas retenu : changer de mode ne
fait rien perdre, et la formule de l'OCR ne devient pas un filtre de codes. Retenir une
formule ne touche pas `updatedAt` : le dossier ne remonte pas dans les listes par date.

### `scan_items`
| Colonne | Type | Note |
|---|---|---|
| `id` | Long PK auto | |
| `folderId` | Long FK vers folders, `CASCADE` | |
| `value` | String | valeur normalisée (trim) — **clé de comparaison** |
| `rawValue` | String | texte brut avant regex, pour traçabilité OCR |
| `mode` | enum | `OCR`, `QR_CODE`, `BARCODE` ou `NFC` |
| `symbology` | String? | `EAN_13`, `CODE_128`, `QR_CODE`… ; en NFC, `NDEF` ou `UID` |
| `regexRuleId` | Long? | regex ayant produit la valeur (OCR) |
| `scannedAt` | Long | epoch ms |
| `assignedName` | String? | nom attribué au numéro, « qui a quoi » (décision 36) ; `null` tant que personne n'est désigné. **Mis en forme à l'écriture** par `AssignedName.normalize`, pour la saisie comme pour l'import |

> **Index unique `(folderId, value)`** : la règle « pas de doublon, par dossier » est
> appliquée par SQLite. L'insertion utilise `OnConflictStrategy.IGNORE` ; un doublon
> renvoie `-1`, ce qui déclenche le feedback « déjà scanné » sans interrompre le flux.

### `regex_rules`
| Colonne | Type | Note |
|---|---|---|
| `id` | Long PK auto | |
| `name` | String unique | nom donné par l'utilisateur |
| `pattern` | String | expression régulière |
| `groupIndex` | Int | 0 = « Tout » : ce qui est entre parenthèses, mis bout à bout, ou le match complet si la formule n'en a pas (décision 42, depuis la 1.17 ; avant, toujours le match complet) ; n = le seul groupe capturant n |
| `createdAt` / `lastUsedAt` | Long | tri de la bibliothèque par usage récent |

### `comparison_sessions`
| Colonne | Type | Note |
|---|---|---|
| `id` | Long PK auto | |
| `name` | String | |
| `sourceKind` | enum | `LOCAL_FOLDER` ou `CSV_IMPORT` |
| `sourceRef` | String | id du dossier ou nom du fichier importé |
| `resultFolderId` | Long? | dossier unique où la session est enregistrée |
| `createdAt` | Long | |
| `scanMode` | enum? | *(version 4)* dernier mode du scan de cette comparaison ; null tant qu'elle n'a pas été scannée |
| `ocrPattern` / `ocrGroupIndex` | String? / Int | *(version 4)* sa dernière formule OCR ; null tant qu'elle n'a pas la sienne, celle du dossier d'origine sert alors |

### `reference_entries`
| Colonne | Type | Note |
|---|---|---|
| `id` | Long PK auto | |
| `sessionId` | Long FK vers comparison_sessions, `CASCADE` | |
| `value` | String | valeur de référence, **normalisée à l'insertion** |
| `label` | String? | colonne libre du CSV (description) |
| `state` | enum | `MISSING` (défaut, 🔴) ou `FOUND` (🟢) |
| `matchedAt` | Long? | horodatage de la validation |

> **La normalisation se fait à l'insertion, pas à la lecture.** `markReference` retrouve
> sa ligne par égalité stricte sur `value` ; si la base gardait `"BAT  001"` là où le
> moteur renvoie `"BAT 001"`, aucun passage au vert ne serait jamais persisté. C'est le
> genre de défaut qui ne se voit qu'à l'usage — d'où la règle.

### `movements` — le journal du suivi *(version 3, décision 38)*
| Colonne | Type | Note |
|---|---|---|
| `id` | Long PK auto | |
| `folderId` | Long FK vers folders, `CASCADE` | le journal ne part qu'avec son dossier |
| `value` | String | numéro de l'article, tel qu'il est écrit dans le dossier |
| `kind` | enum | `PERCEPTION` ou `REINTEGRATION` |
| `name` | String | la personne : celle qui perçoit, ou celle qui rend |
| `movedAt` | Long | epoch ms — l'instant de la lecture |
| `origin` | enum | `SCAN`, `MANUAL` (nom posé à la main) ou `IMPORT` ; gardé en base, pas exporté |

> **Le journal s'allonge, c'est tout** : `MovementDao` n'a ni mise à jour ni
> suppression. L'article est désigné par sa valeur et non par l'identifiant de sa ligne :
> supprimer un numéro du dossier n'efface pas ce qui lui est arrivé.

> **L'état du stock n'a pas de table.** C'est `scan_items.assignedName` : un numéro
> nommé est perçu, un numéro sans nom est en stock. `MovementDao.move` écrit le nom et la
> ligne du journal dans une seule transaction — les deux ne peuvent pas se contredire.
> Depuis la 1.14, **toute** écriture du nom passe par là : scan du suivi, nom posé à la
> main, import d'un fichier de noms.

### `intruder_entries` — **retirée en version 2**
Elle n'était plus alimentée depuis la décision 14 (une valeur lue hors référence n'est
pas prise en compte) et ne restait dans le schéma que pour éviter une migration. La
migration 1 → 2 l'a supprimée, comme le prévoyait la décision 15.

## 3. Pipeline de scan (cœur de l'application)

```
CameraX Preview ──┬──► PreviewView (affichage)
                  └──► ImageAnalysis (STRATEGY_KEEP_ONLY_LATEST)
                          │
                          ▼
                  Analyzer selon le mode choisi
                          │
       ┌──────────────────┴──────────────────┐
       ▼                                     ▼
  BarcodeAnalyzer                       OcrAnalyzer
  BarcodeScannerOptions                 TextRecognition (latin)
  filtré : 2D seul OU 1D seul                │
  (masques de BarcodeFormats)                │
       │                                     ▼
       │                            Regex active appliquée
       │                            sur le texte reconnu (extraction)
       ▼                                     ▼
  N codes => N valeurs           N matches => N valeurs
       └──────────────┬──────────────────────┘
                      ▼
     [isCompare] ────────────────────────────────► ScanDebouncer ─► CompareEngine
                      │                              (verrou 1,5 s, chemin inchangé,
                      │ (scan de dossier)              hors périmètre du consensus)
                      ▼
     Filtre de conformité regex (QR/Code-barres uniquement — correspondance
     totale, formule vide = tout accepté ; en OCR le filtrage est déjà fait
     par l'extraction ci-dessus)
                      ▼
               ScanConsensus  (2026-08-24)
   compte les lectures identiques d'une même valeur ; ne valide qu'au bout de
   X occurrences (3 en QR/code-barres, 5 en OCR) ; une frame sans décodage ne
   casse pas un compteur en cours, un compteur abandonné expire (TTL 800 ms) ;
   garde d'ambiguïté : deux valeurs à un caractère près jamais vues ensemble
   dans la même image réinitialisent leurs deux compteurs
                      ▼
               ScanDebouncer
   devient un VERROU ANTI-REBOND POST-VALIDATION : la valeur vient d'être
   confirmée mais reste sous l'objectif, il évite les enregistrements en
   rafale du même code pendant qu'on ne l'a pas encore éloigné (~1500 ms)
                      ▼
              Insertion Room (IGNORE)
        ┌─────────────┴─────────────┐
        ▼                           ▼
   nouveau : vibration courte   doublon : rien inséré, NI SON NI
   + son + ligne ajoutée        VIBRATION (décisions 33 puis 39 :
                                seul le scan réussi se signale)
                      ▼
        ► retour immédiat à l'analyse (jamais de blocage)
```

**Points de vigilance :**
- L'analyseur ne doit **jamais** être suspendu pendant l'écriture en base : insertion sur
  `Dispatchers.IO`, hors du thread d'analyse. `ScanConsensus`, comme `ScanDebouncer`, tourne
  en synchrone sur le thread d'analyse — aucune coroutine par frame.
- Le filtrage par mode se fait dans les `BarcodeScannerOptions`, **pas** en post-traitement :
  un code du mauvais type n'est même pas décodé.
- **Le consensus s'applique au scan de dossier et au suivi** (décision 38), pas à la
  fonction Comparer (portée validée par l'utilisateur — voir décision 19 de
  `contexte.md`) ni au mode NFC (pas de bruit optique, le débouncer seul suffit).
- **Le suivi est une troisième destination du même pipeline** (`ScanViewModel.tracking`) :
  après le consensus et le verrou anti-rebond, la lecture ne va ni vers l'insertion ni
  vers `CompareEngine`, mais vers `StockEngine` — voir § 4 bis.
- La liste des éléments capturés est affichée en surimpression, ordre antéchronologique,
  alimentée par un `Flow` Room.

### 3 bis. Pipeline NFC/RFID (hors CameraX)

Le mode NFC ne participe pas au pipeline ci-dessus : pas de `ImageAnalysis.Analyzer`, pas
de flux camera. `ScanViewModel.analyzer` vaut `null` dans ce mode, et `ScanScreen` affiche
`NfcScanSurface` a la place de `CameraPreview`.

```
NfcAdapter.enableReaderMode (arme sur ON_RESUME, desarme sur ON_PAUSE de l'ecran)
        ▼
NfcAdapter.ReaderCallback : un Tag par detection (thread de service NFC)
        ▼
NfcTagDecoder.decode(tag)
   ├── contenu NDEF texte lisible  → valeur = ce texte           ("NDEF")
   └── pas de NDEF / illisible     → valeur = UID en hexadecimal ("UID")
        ▼
ScanViewModel.onNfcTagRead(DetectedNfcTag)
        ▼
   meme chemin que les codes optiques : ScanDebouncer, puis
   ScanRepository.recordAll OU CompareEngine.submit selon le contexte
```

- Toute la logique de choix NDEF-vs-UID et de decodage du format texte NFC Forum
  (RTD_TEXT) vit dans `domain/nfc/NfcValue.kt`, pure Kotlin, testable sans Android — au
  meme titre que `RegexRuleEngine`. `scanner/NfcTagDecoder.kt` n'est que le pont vers le
  SDK Android (`android.nfc.Tag`, `Ndef`).
- `enableReaderMode`/`disableReaderMode` suivent le cycle de vie de l'ecran et non la
  composition : un retour depuis les reglages systeme (activer le NFC) doit retrouver un
  lecteur arme, ce qu'une seule activation a la composition ne garantirait pas.
- Meme regle d'erreur que partout ailleurs : un tag sans UID, un payload NDEF corrompu ou
  une exception de lecture ne produisent rien — `NfcTagDecoder.decode` renvoie alors
  `null` et le callback ignore silencieusement le tag.

### 3 ter. Banc de mesure du moteur OCR (décision 35)

Hors de l'application, dans `ocrbench/` : il mesure, il ne livre rien. Résultats et
conclusion dans `outils.md` § 2 bis ; mode d'emploi dans `ocrbench/README.md`.

```
generate_samples.py ─► 32 étiquettes dessinées, valeur connue (net, moyen, difficile,
                       limite), en 540p / 720p / 1080p
prepare.sh ─────────► + modèles d'ocrs (empreinte vérifiée) + libocrbench.so (Rust, NDK)
bench.init.gradle ──► branche le tout sur l'APK de test de :app, sans toucher à son
                      fichier de build ; retire le mode debuggable pour la mesure
                                   │
                                   ▼   (émulateur ou téléphone, par `am instrument`)
OcrBenchmark ─► ML Kit (C++) et ocrs (Rust) alternés sur chaque image
            ─► traitement Kotlin de l'application (RegexRuleEngine, ScanConsensus,
               ScanDebouncer : les vraies classes) contre son portage Rust par JNI,
               après vérification que les deux rendent les mêmes valeurs
            ─► ML Kit aux trois résolutions, alternées
```

Deux règles de mesure, apprises en le faisant tourner :

- **Alterner, ne jamais mesurer l'un puis l'autre.** Un émulateur qui vient de démarrer
  travaille pour lui-même pendant plusieurs minutes (charge moyenne de 16 relevée) : le
  premier moteur mesuré en fait les frais. `run-on-device.sh` attend que la charge
  retombe, puis les moteurs se succèdent sur chaque image.
- **Mesurer le Kotlin tel qu'il est livré** : non debuggable, les deux paquets compilés
  à l'avance (`cmd package compile -m speed`). En debuggable, il serait bridé et le Rust
  paraîtrait gagner davantage.

### 3 quater. Mise à jour par les releases GitHub (décisions 34 et 41)

```
CI (build-debug-apk.yml)                      Application
────────────────────────                      ───────────
assembleOptimise -Papk.phoneOnly              chaque ouverture, chaque retour
   │                                          ou « Rechercher une mise à jour »
   ├─► release/SuivieMAT-debug.apk                    │
   │   (dans la branche, comme avant)                 ▼
   └─► release GitHub v<versionName>          GET api.github.com/.../releases/latest
       SuivieMAT-<version>-arm64-v8a.apk              │
       (jamais remplacée)                             ▼
                                              ReleaseParser ─► UpdateResolver
                                              version plus récente ? APK pour cet appareil ?
                                                 │ non : rien (« à jour » si demandé)
                                                 ▼ oui
                                              fenêtre « Mise à jour disponible »
                                              (sur les trois onglets seulement)
                                                 │ « Installer »
                                                 ▼
                                              téléchargement dans cache/updates/
                                              contrôles : taille, SHA-256 (GitHub),
                                              identifiant, versionCode, signature
                                                 ▼
                                              installateur d'Android (FileProvider)
                                              ─► confirmation de l'utilisateur
```

- **Où vit quoi** : la décision (plus récent ? quel APK ?) est pure et testée
  (`domain/update`) ; le réseau et l'APK sont dans `update/UpdateRepository`, derrière
  l'interface `UpdateSource` qui permet de le remplacer dans les tests ; l'état de la
  fenêtre dans `ui/update/UpdateViewModel`, porté par l'Activity pour survivre aux
  changements d'onglet. Le moment de la recherche est gardé par `UpdateViewModelTest`
  (ce que fait une ouverture) et `UpdateHostTest` (l'ouverture et le retour y sont bien
  branchés, dans une vraie activité quittée puis retrouvée).
- **Quand elle cherche** (décision 41, depuis la 1.16) : à chaque ouverture de
  l'application et à chaque retour dessus. `UpdateHost` écoute le moment où l'Activity
  redevient visible (`ON_START`) et appelle `UpdateViewModel.onAppOpened()` ; le
  lancement passe par le même chemin, il n'y a pas d'autre déclencheur. Aucune cadence,
  aucune date retenue : jusqu'à la 1.15, la recherche attendait six heures et ne
  repartait qu'au lancement, si bien qu'une version publiée dans la journée n'était pas
  proposée. Rien ne part tant qu'une fenêtre de mise à jour est en cours (proposition,
  téléchargement, installation), ni tant qu'une recherche est déjà partie.
- **« Plus tard » ne retient rien** : la fenêtre se ferme, et revient au retour suivant
  dans l'application tant que la version n'est pas installée. Choix de l'utilisateur,
  contre la recommandation (« six heures après »).
- **Le coût** : une requête à l'API de GitHub par ouverture. Sans compte, GitHub en
  accorde soixante par heure et par adresse ; au-delà, la recherche se tait comme hors
  connexion. Sans effet pour un téléphone ; à revoir avant d'en mettre plusieurs sur un
  même réseau (`plan-suivimat.md` § 0).
- **Sur erreur, ne rien faire** : hors connexion, réponse illisible, release sans APK
  pour l'appareil — la recherche automatique se tait. Seule la recherche demandée répond
  (« à jour », ou « recherche impossible »).
- **Jamais par-dessus la caméra** : `UpdateHost(promptAllowed = onglet racine)`. Une mise
  à jour trouvée pendant un scan attend le retour à un onglet.
- **Rien d'installé d'office** : un appui pour télécharger, puis la confirmation
  d'Android. La première fois, Android demande aussi d'autoriser SuivieMAT à installer
  des applications.
- **Comparaison des versions** : numérique, segment par segment (`AppVersion`) — `1.10`
  est plus récente que `1.9`. L'étiquette de la release doit être `v<versionName>`.
- **Sécurité** : seuls les fichiers de la page de releases du dépôt sont téléchargés
  (préfixe vérifié), en HTTPS ; l'APK reçu doit être cette application, signée par la
  même clé, dans une version qu'Android acceptera. Android refait ces contrôles et lui
  seul fait foi. Limite connue : la clé de debug est publique (`plan-suivimat.md` § 0).
- **Vérification de bout en bout** : `verif-maj/` (workflow *Verification de la mise a
  jour sur emulateur*) installe une « version 0.1 » et déroule tout le parcours, retour
  dans l'application et réouverture compris.

## 4. Moteur de comparaison

> **Sens de la comparaison (décision 14).** La fonction valide la **présence physique**
> des éléments de la liste de référence. Cette liste est le seul objet coloré : elle naît
> **entièrement en rouge** et chaque entrée passe au **vert** quand elle est lue. Un
> numéro inconnu de la liste **n'est pas pris en compte** — aucun enregistrement, aucun
> compteur, aucune ligne.

```
Chargement référence (dossier local OU CSV importé)
        ▼
   reference_entries, toutes en state = MISSING                     🔴 TOUT ROUGE
        ▼
   CompareEngine en mémoire : Map<clé normalisée, valeur affichée>
        ▼
   Pour chaque valeur lue :
        ├── présente et jamais lue  → Matched        → state = FOUND 🟢 VERT
        ├── présente et déjà lue    → AlreadyMatched → rien à écrire
        ├── absente de la référence → OutOfList      → rien du tout ⚪ bandeau fugace
        └── vide ou illisible       → Ignored        → rien
```

- **Aucune écriture hors du passage au vert.** `persistOutcome` n'a qu'un seul cas
  d'écriture ; c'est la garantie que la comparaison ne fabrique jamais de donnée.
- **Aucune action sur erreur** : décodage échoué, valeur vide ou illisible → ignoré
  silencieusement, le scan continue.
- L'écran affiche **deux sections** : « À valider » (rouge) puis « Validés » (vert), avec
  deux compteurs colorés et une barre d'avancement. Les rouges en tête : c'est la seule
  section sur laquelle il reste à agir, elle doit rester visible sans défiler.
- Le hors-liste ne se signale plus : ni son depuis la décision 33, ni vibration depuis la
  décision 39 (`ScanFeedback.outOfList()` et `duplicate()` sont supprimés). Il reste
  l'évènement `ScanEvent.OutOfList` et son bandeau gris, à durée 0. **Gris et non rouge** : le rouge est réservé aux
  entrées de référence à valider ; une lecture hors liste n'est pas une erreur, elle n'est
  simplement pas prise en compte.
- « Enregistrer » crée un dossier unique de type `COMPARISON` contenant **les seuls
  éléments validés**. Les manquants n'ont jamais été lus : ils n'ont pas leur place dans
  `scan_items`, c'est le `.csv` de la session qui les porte.

### Où vit quoi

| Élément | Fichier | Rôle |
|---|---|---|
| Verdict en mémoire | `domain/compare/CompareEngine.kt` | tranche sans requête SQL |
| Persistance | `data/repository/CompareRepository.kt` | crée la session, écrit le vert, construit le résultat |
| Scan branché | `ui/scan/ScanViewModel.kt` (`isCompare`) | même pipeline caméra, autre destination |
| Affichage partagé | `ui/compare/CompareSections.kt` | compteurs, barres, sections et lignes d'un seul état, utilisés par l'écran de scan **et** l'écran de session |
| Écran de session | `ui/compare/CompareSessionScreen` + `CompareSessionViewModel` | résultat, enregistrement, export, suppression |
| Onglet Comparer | `domain/compare/CompareOverview.kt` + `ui/compare/CompareHomeViewModel.kt` | dossiers et imports par date, avancement de la dernière session (`ComparisonDao.observeSessionProgress`) |

## 4 bis. Suivi : perception et réintégration (décision 38)

> Le nom porté par un numéro est celui qui détient l'article. Une **perception** attribue
> un article en stock à quelqu'un, nom obligatoire ; une **réintégration** remet en stock
> un article perçu. Tout mouvement s'écrit au journal, qui ne s'efface pas.

```
Écran Suivi d'un dossier ──► Perception | Réintégration ──► scan, dans le mode du dossier
                                                                              │
        (perception : la fenêtre du nom d'abord ; rien ne se lit sans nom)    │
                                                                              ▼
   ScanConsensus (3 lectures, 5 en OCR) ─► ScanDebouncer ─► StockEngine en mémoire :
        ├── perception d'un article en stock   → Perceived     → nom posé + ligne au journal 🟠
        ├── perception d'un article déjà perçu → AlreadyOut    → rien
        ├── réintégration d'un article perçu   → Reintegrated  → nom retiré + ligne au journal 🟢
        ├── réintégration d'un article en stock→ AlreadyIn     → rien
        ├── numéro absent du dossier           → Unknown       → perception : fenêtre « Ajouter
        │                                                         ce numéro ? » ; réintégration : rien
        └── vide ou illisible                  → Ignored       → rien
```

- **Verdict en mémoire, écriture ensuite**, comme la comparaison : le chemin critique du
  scan n'est pas suspendu. Le nom en cours et l'heure sont pris au moment de la lecture,
  sur le thread de la source ; l'écriture part sur `viewModelScope`.
- **Un refus ne fait rien** — ni son, ni vibration, ni bandeau (règle de l'utilisateur).
  Depuis la décision 39, Scanner et Comparer ne vibrent plus non plus sur une lecture
  sans effet ; ils publient encore leur évènement (`ScanEvent.Duplicate`,
  `AlreadyMatched`, `OutOfList`), le suivi n'en publie aucun.
- **Une fenêtre ouverte suspend la lecture** (`trackingOpen`, lu par le thread
  d'analyse) : la fenêtre du nom, comme celle d'un numéro absent du dossier.
- **Numéro absent du dossier** : sur « Ajouter », il entre par `ScanRepository.record`,
  le chemin d'une capture ordinaire, puis part au nom en cours **au moment de la
  lecture**. Sur « Annuler », son verrou anti-rebond repart, pour que la fenêtre ne se
  rouvre pas aussitôt.
- **Casse** : une lecture OCR est rapprochée à la casse près (décision 9), sauf si deux
  numéros du dossier ne diffèrent que par elle — seule l'écriture exacte les départage.

| Élément | Fichier | Rôle |
|---|---|---|
| Verdict en mémoire | `domain/tracking/StockEngine.kt` | tranche sans requête SQL |
| Journal et état | `data/repository/TrackingRepository.kt`, `data/db/dao/MovementDao.kt` | écrit le nom et le mouvement dans une transaction |
| Noms posés hors du suivi | `data/repository/ScanRepository.kt` (`assignName`, `applyNameImport`) + `domain/tracking/MovementDraft.kt` | un nom posé à la main ou importé écrit son mouvement |
| Scan branché | `ui/scan/ScanViewModel.kt` (`tracking`) | même pipeline, troisième destination |
| Écrans | `ui/tracking/TrackingScreens.kt`, `TrackingScanParts.kt` | stock, historique ; nom et fenêtres du scan (le choix du mode a disparu avec la décision 40) |
| Export | `data/csv/InventoryCsvBuilder.kt`, `JournalCsvBuilder.kt`, `export/ExportManager.writeAll` | deux fichiers, un envoi |

## 4 ter. Mode et formule retenus (décision 40)

> Un dossier se rouvre dans son dernier mode, avec sa dernière formule ; l'écran de
> choix du mode ne reste que sous « Nouveau scan ».

```
« Reprendre le scan » | Perception | Réintégration ──► scan (mode du dossier)
« Lancer le scan » d'une comparaison ──► scan (son mode, sinon celui de son dossier)
                                    └──► choix du mode, la première fois d'un fichier .csv

Ouverture de l'écran de scan (ScanViewModel.init)
   1. lire ce que la cible a retenu            folders / comparison_sessions
   2. formule du mode ouvert ?                  ScanMemoryResolver.formulaFor
        oui ─► la remettre (cochée si la bibliothèque la connaît)
        non ─► en OCR, la dernière formule enregistrée utilisée ; sinon, pas de filtre
   3. retenir le mode                           rememberMode
   4. retenir la formule si elle vient d'ailleurs   toRememberAtOpening
Pendant le scan : chaque formule valide tapée, choisie ou vidée ─► retenue pour ce mode
Pastille du mode ─► menu des quatre modes ─► Routes.scanAgain ─► le même scan, rouvert
```

- **Une formule par mode** (OCR, Code 2D, Code-barres), et non une par dossier : un
  détour par un autre mode ne fait rien perdre. Le NFC n'a pas de formule.
- **Pas de filtre caché** : en suivi et en comparaison, les codes se lisent sans filtre,
  comme avant ; celui du dossier n'y est ni appliqué ni effacé (`hasFormula`).
- **Une formule fausse en cours de frappe ne se retient pas** : la cible garde la
  dernière qui marchait.
- **Changer de mode rouvre l'écran** au lieu de changer de mode à chaud : un ViewModel
  et un analyseur neufs par mode, comme pour toute ouverture — le chemin critique du
  scan n'est pas touché. Le nom en cours d'une perception voyage dans la route
  (`ARG_HOLDER`) ; la liste « Mouvements » de l'écran repart de zéro.
- **Dans « Nouveau scan »**, tant que rien n'est capturé, il n'y a pas de dossier :
  l'en-tête reste comme avant, la pastille apparaît avec le dossier, qui naît avec la
  formule de sa première capture.
- **Deux écrans de scan coexistent un instant.** Au changement de mode, Navigation
  Compose compose le nouvel écran **avant** de retirer l'ancien : ce que l'ancien défait
  en partant s'applique après ce que le nouveau vient de poser. Tout ce qu'un écran de
  scan pose sur un objet partagé doit donc survivre au départ d'un autre : la veille
  interdite compte ses porteurs (`ScreenAwake`, dans `ScanScreens.kt`), et l'aperçu ne
  délie en sortant que ses propres cas d'usage (`CameraPreview` : jamais `unbindAll()`
  à la sortie ; celui qui ouvre, lui, prend la caméra entière). Le signal sonore et
  l'analyseur sont propres à chaque ViewModel, rien à partager. Gardé par
  `ScanScreenReplacementTest` (la veille) et par `verif-suivi/` (la caméra et la
  veille, lues sur l'émulateur). La torche, portée par le ViewModel, repart éteinte.

| Rôle | Fichier |
|---|---|
| Règles, sans Android | `domain/scan/ScanMemory.kt` (`ScanMemoryResolver`) |
| Colonnes et migration | `Entities.kt`, `ScanListDatabase.MIGRATION_3_4` |
| Lecture et écriture | `FolderRepository.rememberMode` / `rememberFormula`, `CompareRepository.scanMemory` / `launchMode` |
| Ouverture et suivi des changements | `ui/scan/ScanViewModel.kt` (`init`, `restore`, `writeFormula`, `reopenRoute`) |
| Pastille et menu | `ui/scan/ModeChip.kt` (`ModeLine`), logée dans `ScanListScaffold(subtitleContent = …)` |
| Navigation | `Routes.scanAgain`, `ScanListNavHost` (`onReopen`) ; `FolderResumeModeScreen` et `TrackingModeScreen` sont supprimés |

## 4 quater. Import et partage par QR code (décisions 44 à 47) — livré en 1.19

> Le plan arrêté le 2026-12-05 (onze puis douze tâches) est devenu cette description
> une fois livré. Aperçus validés : `docs/previews/partage/` (page à cocher, trois
> tours, planches et images) ; rendu réel à côté : `valide-et-reel.png`.

**Fichier .csv dans Dossiers.** `FolderCsv` lit l'export d'un dossier, l'inventaire
d'un dossier suivi et une simple liste (§ 5) ; `ShareRepository.reviewCsv` en fait le
résumé (nom du dossier, numéros, noms), `importCsv` l'écrit par `ShareDao.createFolder` :
dossier, numéros normalisés, noms (`AssignedName.normalize`) et leur ligne de journal
(`PERCEPTION`, origine `IMPORT`), d'un seul tenant. Le mode est celui que la colonne
`mode` porte le plus souvent, sinon Code 2D. Le dossier s'ouvre ensuite.

**Ce qui part.** `ShareRepository.outgoingFolder` / `outgoingComparison` → `SharedPayload`
→ `ShareCodec.encode` (« SMAT », version 1, genre, CRC32, longueur, contenu Deflate ;
énumérations par leur nom) → `ShareFrames.split` (morceaux de 32 000 octets au plus).

**La liaison** (`share/PhoneLink`, décision 46). Le téléphone qui envoie tire un jeton
(`ShareInvites.newToken`, 12 caractères), l'affiche dans un QR code peu dense
(`SUIVIEMAT;1;<jeton>;D|C;<nom>`, ZXing, correction M), et s'annonce sous ce jeton
(Nearby Connections, `P2P_POINT_TO_POINT`, service `com.suiviemat.app.partage`). Celui qui
reçoit lit le code avec la caméra (`BarcodeAnalyzer` en Code 2D ; tout autre code ne fait
rien, décision 7), cherche l'annonce de ce jeton, s'y relie sous le même nom ; toute
autre demande est refusée. Les morceaux passent ; quand tout est là, il renvoie un
accusé, et l'envoyeur affiche « Envoyé ». Une coupure côté envoyeur remet le QR code.

**L'arrivée.** `ShareCodec.decode` refuse un bloc abîmé, coupé ou d'une autre version
(écran « versions différentes »). `ShareRepository.arrival` prépare le résumé et, si le
nom existe, le plan de fusion (`FolderMerge`, `ComparisonMerge`). Rien n'est écrit avant
le choix : `receiveAsNew` (copie à côté, nom « (2) », date de création d'origine,
journal recopié tel quel) ou `merge` (numéros nouveaux, lignes de journal absentes,
détenteurs changés par un mouvement reçu plus récent ; pour une comparaison, verts
ajoutés). Le dossier ou la comparaison s'ouvre à la place de l'écran de réception.

**Choix du développeur** (décision 47) : une comparaison reçue est rangée comme une
comparaison dont le dossier d'origine n'existe pas ici (`LOCAL_FOLDER`, référence
vide) : elle s'affiche seule dans Comparer, garde son mode et sa formule. À instants
égaux, le mouvement du téléphone qui reçoit l'emporte. Un nom posé avant la 1.14, sans
ligne de journal, part tel quel, sans mouvement inventé. Un numéro reçu absent d'une
comparaison d'ici est ignoré.

**Ce qui le garde.** `ShareCodecTest` (format, empreinte, morceaux, QR code),
`ShareMergeTest`, `FolderCsvTest` (dont un QR code produit puis relu par le décodeur de
ZXing), `ShareRepositoryTest` (base Room en mémoire), `ShareFlowTest` (deux téléphones
simulés : vrais ViewModels, deux bases, un « air » à la place de la radio),
`capture/ShareCapturesTest` (dix-huit écrans en PNG). Cinq règles faussées exprès
(premier mouvement gagnant, journal recopié en double, rouge reçu passé au vert,
empreinte non vérifiée, journal perdu à la réception) font chacune échouer au moins un
test.

**Ce que seul le téléphone montre** (recette R25 à R29) : la lecture du code d'un écran
à l'autre, l'autorisation « Appareils à proximité », la liaison elle-même (distance,
durée, coupure). L'émulateur n'a ni Bluetooth ni Wi-Fi direct.

## 5. Format CSV

**Export** — UTF-8 avec BOM (compatibilité Excel FR), séparateur `;`, échappement RFC 4180 :

```csv
valeur;nom;mode;symbologie;date_scan
BAT-2024-0001;DURAND Paul;Code 2D;QR_CODE;2026-08-20 10:42:13
BAT-2024-0002;;Code 2D;QR_CODE;2026-08-20 10:42:15
```

La colonne `nom` (décision 36, 1.13) vient **juste après le numéro** : c'est celle que
l'utilisateur remplit dans un tableur avant de réimporter le fichier. Vide tant qu'aucun
nom n'est attribué.

**Export d'un dossier suivi** (décision 38) — dès que le journal du dossier porte un
mouvement, deux fichiers partent ensemble, à la place du précédent :

`<nom> inventaire <AAAA-MM-JJ>.csv` (`InventoryCsvBuilder`), une ligne par article, dans
l'ordre du scan :

```csv
valeur;etat;nom;date
BAT-2024-0001;PERCU;DURAND Paul;2026-12-02 08:22:49
BAT-2024-0002;EN STOCK;;2026-12-02 09:10:15
BAT-2024-0003;EN STOCK;;
```

`date` est celle du dernier mouvement de l'article ; elle reste vide pour un article qui
n'a jamais bougé, ou dont le nom a été posé avant que le journal existe (1.13). Les
en-têtes `valeur` et `nom` étant ceux de l'export simple, ce fichier se réimporte par
« Importer des noms ».

`<nom> journal <AAAA-MM-JJ>.csv` (`JournalCsvBuilder`), une ligne par mouvement, du
premier au dernier ; le nom est celui qui perçoit, ou celui qui rend :

```csv
date;mouvement;valeur;nom
2026-12-02 08:22:49;PERCEPTION;BAT-2024-0001;DURAND Paul
2026-12-02 09:10:15;REINTEGRATION;BAT-2024-0002;DUBOIS Hugo
```

Noms de fichiers (`ExportFileName.tracked`) : des espaces et non des tirets bas, « inventaire »
et non « etat », à la demande de l'utilisateur ; la date ne porte pas l'heure.

**Export d'une session de comparaison** (`CompareCsvBuilder`) — les manquants d'abord,
comme à l'écran :

```csv
valeur;etat;libelle;date_validation
BAT-0001;MANQUANT;;
BAT-0002;TROUVE;Rack A - travée 2;2026-08-21 14:40:00
```

C'est le **seul document qui porte les manquants**. Le dossier de résultat, lui, ne
contient que les éléments réellement lus.

**Import d'une liste de référence** (Comparer) — tolérant : détection automatique du
séparateur (`;` ou `,`), BOM optionnel, en-tête optionnel. **Première colonne = valeur de
référence**, deuxième colonne si présente = libellé. Lignes vides ignorées. Décodé en
UTF-8 seulement (constat C2 de `plan-suivimat.md`, toujours ouvert).

**Import d'un dossier** (Dossiers › icône d'import › « Fichier .csv », décision 44) —
`FolderCsv` : mêmes encodages que les noms (`CsvText`), colonnes repérées par leur
en-tête : `valeur` (ou « numéro », « code »…), `nom` (ou « Noms », « Détenteur »…),
`mode` (« Code 2D », « Code-barres »… comme l'export l'écrit), `symbologie`,
`date_scan`. L'inventaire (`valeur;etat;nom;date`) se relit aussi : `nom` donne le
détenteur, `etat` et `date` sont ignorés. Sans en-tête : numéro en première colonne,
nom en deuxième. Doublons et lignes vides écartés, la première occurrence gagne.

**Import des noms d'un dossier** (décision 36) — `NameCsv`, puis `NameImport` :

- **encodage** (`CsvText`) : UTF-8 avec ou sans BOM, UTF-16 avec BOM, sinon
  Windows-1252 — ce qu'Excel écrit selon le type d'enregistrement choisi. Un classeur
  (`.xlsx`, `.xls`) est reconnu à sa signature et refusé avec un message ;
- **colonnes repérées par leur en-tête** : `nom` (ou « Noms », « NOM Prénom »,
  « Détenteur »…) et `valeur` (ou « numéro », « code »…), où qu'elles soient. Sans
  en-tête : numéro en première colonne, nom en deuxième. Un en-tête sans colonne de nom
  est refusé ;
- **rapprochement** avec les numéros du dossier, du plus strict au plus tolérant :
  identique, puis à la casse près, puis aux espaces et aux zéros de tête près (Excel
  réécrit `01234` en `1234`). Les deux derniers ne valent que s'ils désignent une seule
  ligne : un numéro ambigu est signalé absent plutôt que deviné ;
- **règles** : le nom du fichier remplace un nom différent ; une case vide n'efface
  rien ; un numéro absent du dossier est ignoré et listé dans le résumé ; rien n'est
  écrit avant « Importer ».

## 6. Étapes de développement

| # | Phase | Contenu | État |
|---|---|---|---|
| 0 | **Consignes** | Dossier `consignes/` + 3 fichiers `.md` | ✅ Fait |
| 1 | **Squelette projet** | Gradle KTS, version catalog, manifest, thème M3, `MainActivity`, Hilt | ✅ Fait |
| 2 | **Couche données** | Entities, DAO, `ScanListDatabase`, DataStore, repositories, `CsvCodec`, `RegexRuleEngine`, `CompareEngine`, 42 tests unitaires | ✅ Fait |
| 3 | **Navigation + menus** | `ScanListNavHost` reproduisant la hiérarchie imposée, écrans coquilles | ✅ Fait |
| 4 | **Scan codes** | CameraX + `BarcodeAnalyzer` (QR seul / 1D seul), `ScanDebouncer`, multi-codes, feedback haptique/sonore, torche, écran maintenu allumé | ✅ Fait |
| 5 | **Scan OCR** | `OcrAnalyzer`, éditeur regex à la volée, aperçu live, bibliothèque de formules, capture armée explicitement, messages d'erreur traduits | ✅ Fait |
| 6 | **Dossiers** | Liste filtrable, consultation, reprise de scan, suppression de ligne avec annulation, renommage, suppression de dossier, copie d'une valeur | ✅ Fait |
| 7 | **Export CSV + mail** | `ScanCsvBuilder`, `ExportFileName`, `ExportManager`, écran d'export, `FileProvider` + Intent, purge du cache | ✅ Fait |
| 8 | **Comparer** | Import CSV / dossier local, `CompareEngine` branché au scan, liste de référence rouge → verte, compteurs et barre d'avancement, enregistrement en dossier, export `.csv` à colonne `etat` | ✅ Fait |
| 9 | **Finitions** | Permissions, torche, rotation, écran allumé, gestion mémoire, icône | ✅ Fait (2026-10-27) — non vérifié sur téléphone |
| 10 | **Build & test terrain** | APK debug, installation sur Galaxy S25, test sur 10 batteries | ⬜ À faire |
| 11 | **Refonte de l'interface** (décision 27) | Style uniforme en 7 étapes, 5 variantes par étape soumises à l'utilisateur sur le canevas de maquettes : 1 style global ✅ (C, « Bleu de travail ») · 2 menu principal ✅ (E, barre de navigation, décision 28) · 3 choix du mode ✅ (E, échantillons d'étiquette) · 4 écran de scan ✅ (B, caméra pleine et tiroir, décision 29) · 5 dossiers ✅ (B, liste par date et boutons) · 6 comparer ✅ (G, mélange de B et C : avancement dans la liste, décision 30) · 7 export et fenêtres de formules ✅ (A pour l'export, inchangé ; C pour les formules, décision 31) | ✅ Terminée (7/7) — non vérifiée sur téléphone |
| 12 | **Mise à jour intégrée** (décision 34) | Release GitHub par version publiée par la CI ; recherche au lancement et à la demande, fenêtre « Mise à jour disponible », téléchargement contrôlé, installation par Android ; pied de l'onglet Nouveau scan avec la version. Voir § 3 quater | ✅ Fait (2026-11-09, 1.12) — **vérifié de bout en bout sur émulateur** (Android 14, release réelle) ; non vérifié sur téléphone |
| 14 | **Noms attribués : « qui a quoi »** (décisions 36 et 37) | Nom par numéro (`scan_items.assignedName`, base en version 2), fenêtre « Attribuer un nom » ouverte en touchant une ligne, noms déjà saisis proposés, colonne `nom` à l'export, « Importer des noms » avec résumé avant écriture ; texte des boutons en demi-gras (défaut de police corrigé). Voir § 2 et § 5 | ✅ Fait (2026-12-02, 1.13) — **vérifié de bout en bout sur émulateur** (Android 14, par-dessus la 1.12 publiée) ; non vérifié sur téléphone |
| 13 | **Comparaison des moteurs OCR** (décision 35) | Banc `ocrbench/` : ML Kit (C++) contre `ocrs` (Rust), traitement Kotlin contre son portage Rust, ML Kit à trois résolutions ; exécuté sur émulateur par GitHub Actions. Voir § 3 ter et `outils.md` § 2 bis | ✅ Fait (2026-11-09) — moteur actuel conservé ; à refaire sur le S25 en phase 10 |
| 15 | **Suivi : perception et réintégration** (décisions 38 et 39) | Bouton « Suivi » sur la fiche d'un dossier, état du stock avec bande verte ou orange, perception (nom obligatoire, puis scans à la chaîne) et réintégration par scan, numéro absent ajouté sur confirmation, journal des mouvements en ajout seul (base en version 3), écran Historique, export en deux fichiers (inventaire et journal) ; plus aucune vibration sur une lecture sans effet. Voir § 4 bis et § 5 | ✅ Fait (2026-12-02, 1.14) — **vérifié de bout en bout sur émulateur** (Android 14, par-dessus la 1.13 publiée), hors lecture d'étiquettes ; non vérifié sur téléphone : points R1 à R8 de la recette (§ 6 bis) |
| 16 | **Mode et formule retenus par dossier** | « Reprendre le scan » et le Suivi ouvrent la caméra dans le dernier mode du dossier, avec sa dernière formule ; le mode se change depuis l'écran de scan ; « Nouveau scan » garde son écran de choix | ✅ Fait (1.15, 2026-12-02). Vérifié sur émulateur avant publication, caméra et veille comprises ; reste la recette R17 à R21 sur le téléphone |
| 17 | **Mise à jour cherchée à chaque ouverture** (décision 41) | L'application demande à GitHub sa dernière release à chaque ouverture et à chaque retour dessus, sans attendre six heures ; « Plus tard » ne vaut que jusqu'au retour suivant | ✅ Fait (1.16, 2026-12-02). Vérifié sur émulateur avant publication ; reste la recette R22, qui ne se verra qu'à la version suivante |
| 18 | **Formule OCR : ce que gardent les parenthèses** | Lire une étiquette « lettre, espace, chiffres » et une étiquette collée avec une seule formule, et enregistrer le numéro sans espace | ✅ Fait (1.17, 2026-12-04). Vérifié par les tests et sur émulateur avant publication ; reste la recette R23, la lecture réelle sur le téléphone |
| 19 | **Regex Auto : plusieurs exemples, une formule** | Des exemples écrits avec et sans séparateur, ou de formats différents, donnent une formule commune au lieu du refus « pas le même format » | 🔄 Trois questions posées le 2026-12-05 sur aperçu (`docs/previews/regex-auto/`), **toujours sans réponse** : à reposer telles quelles — Q1 ce que garde la formule (A sans l'espace, recommandé / B tel que lu), Q2 des formats différents (A une formule pour tous, recommandé / B garder le refus), Q3 la ligne « Enregistre » (oui, recommandé / non). Aucun code |
| 20 | **Nouveau logo, simple, en SVG** | Remplacer l'image détaillée du logo (rayonnage, cartons, presse-papiers) par un dessin simple, vectoriel, aux couleurs de l'appli | ✅ Fait (1.18, 2026-12-05) : E « Liste au vert », dessin bleu sur fond clair (décision 43). Vérifié par les tests et par le rendu d'Android (Robolectric), à côté de l'aperçu validé ; reste la recette R24, l'écran d'accueil du S25 |
| 21 | **Import dans Dossiers et partage par QR code** (décisions 44 à 47) | Un fichier .csv crée un dossier depuis l'onglet Dossiers ; un QR code relie deux téléphones (services Google « Appareils à proximité »), qui se passent un dossier, ou une comparaison depuis Comparer ; au choix, nouveau dossier ou fusion si le nom existe | ✅ Codé (1.19, 2026-12-05), voir § 4 quater : 504 tests, 0 échec (47 nouveaux, dont deux téléphones simulés), cinq règles faussées exprès refusées, dix-huit écrans rendus à côté des aperçus validés (`docs/previews/partage/valide-et-reel.png`). Vérification sur émulateur et publication : voir le journal. **Reste la recette R25 à R29**, dont la liaison elle-même, qui demande deux téléphones |
| 22 | **Les deux dernières captures toujours visibles** (décision 48) | La liste du tiroir revient en tête à chaque lecture et au repli ; déplié sur une longue liste, le tiroir s'arrête sous l'en-tête | ✅ Fait (1.20, 2026-12-24), vérifié par les tests, **non vérifié sur téléphone** (R30, R31) |

## 6 bis. Recette sur le téléphone

**La liste unique de ce que seul le Galaxy S25 peut montrer** (créée le 2026-12-02, avec
la 1.14, à partir des « non vérifié sur téléphone » du journal). Un point
entre ici dès qu'une livraison le déclare non vérifié ; il en sort sur le mot de
l'utilisateur. États : `à essayer`, `bon` (date), `défaut` (date, ses mots). Le message
de livraison n'en cite que trois, les plus risqués.

| N° | Depuis | Ce qu'il fait | Ce qu'il doit voir | État |
|---|---|---|---|---|
| R1 | 1.14 | Ouvrir l'application, accepter la mise à jour proposée | La 1.14 s'installe par-dessus la version en place ; les dossiers et les noms sont toujours là ; la fiche d'un dossier montre « Suivi » avec le nombre de perçus | à essayer |
| R2 | 1.14 | Suivi › Perception : donner un nom, puis scanner trois étiquettes à la suite sans toucher l'écran | Un bip à chacune ; les trois articles passent à l'orange, au nom donné | à essayer |
| R3 | 1.14 | Suivi › Réintégration : scanner un article perçu | Un bip ; l'article repasse au vert ; l'historique montre la perception puis la réintégration, avec l'heure | à essayer |
| R4 | 1.14 | En perception, relire un article déjà perçu ; en réintégration, lire un article en stock | Rien : ni bip, ni vibration, rien à l'écran | à essayer |
| R5 | 1.14 | En perception, scanner un numéro qui n'est pas dans le dossier | La fenêtre « Ajouter ce numéro ? » ; « Ajouter » le fait entrer dans le dossier et partir au nom en cours ; « Annuler » n'écrit rien | à essayer |
| R6 | 1.14 | Ouvrir la fenêtre du nom (Perception, ou « Changer ») et taper un nom | Le clavier s'ouvre tout seul ; « Scanner » reste grisé tant que le champ est vide ; les noms déjà saisis sont proposés | à essayer |
| R7 | 1.14 | Exporter un dossier qui a des mouvements, puis « Envoyer par email » | Le mail porte deux pièces jointes, `<dossier> inventaire <date>.csv` et `<dossier> journal <date>.csv`, qui s'ouvrent dans le tableur | à essayer |
| R8 | 1.14 | Relire un numéro déjà dans le dossier (« Reprendre le scan ») ; dans Comparer, lire un numéro déjà validé, puis un numéro hors liste | Rien : ni bip, ni vibration | à essayer |
| R9 | 1.13 | Toucher une ligne d'un dossier et taper un nom | La fenêtre « Attribuer un nom » s'ouvre avec le clavier ; les noms déjà saisis sont proposés ; le nom s'affiche en gras au-dessus du numéro | à essayer |
| R10 | 1.13 | « Importer des noms » avec un fichier réellement rempli dans Excel | Le sélecteur de fichiers du téléphone s'ouvre ; le résumé annonce les noms ajoutés ; ils apparaissent sur les lignes | à essayer |
| R11 | 1.13 | Regarder le texte des boutons (« Reprendre le scan », « Consulter », « Tout voir ») | Un trait demi-gras, plus le trait très fin de la 1.12 | à essayer |
| R12 | 1.12 | Au pied de l'onglet Nouveau scan, « Rechercher une mise à jour » | Une réponse à chaque appui ; à la première installation, Android demande d'autoriser SuivieMAT à installer des applications | à essayer |
| R13 | 1.8 | En OCR, tourner le téléphone pour lire une étiquette en long | Le numéro se lit quand même | à essayer |
| R14 | 1.8 | Refuser la caméra, puis « Ouvrir les réglages », l'autoriser et revenir | L'écran de scan retrouve la caméra | à essayer |
| R15 | 1.8 | Activer les icônes à thème sur l'écran d'accueil | L'icône de SuivieMAT prend la couleur du thème et reste lisible | remplacé par R24 (nouveau logo, 1.18) |
| R16 | phase 10 | Scanner dix étiquettes réelles dans chacun des modes utilisés (OCR, QR Code, code-barres, NFC/RFID) | Dix lignes, un bip à chacune, aucun numéro faux ; une étiquette n'est prise qu'après un court instant de visée (3 lectures identiques, 5 en OCR) | à essayer |
| R17 | 1.15 | Installer la 1.15, ouvrir un dossier, « Reprendre le scan » | La caméra s'ouvre tout de suite, sans écran de choix, dans le mode du dossier : OCR pour un dossier de cartes, NFC/RFID pour un dossier de puces. Les dossiers et le journal sont toujours là | à essayer |
| R18 | 1.15 | Dans un dossier lu en OCR : « Modifier », taper une formule sans l'enregistrer, scanner, quitter, revenir par « Reprendre le scan » | La formule est encore là ; un autre dossier garde la sienne | à essayer |
| R19 | 1.15 | Sur l'écran de scan, toucher la pastille du mode (« OCR ») et choisir un autre mode, puis revenir à l'OCR | Le menu montre les quatre modes, le mode en cours coché ; la caméra repart dans le mode choisi, l'image est vivante et l'écran ne se met pas en veille ; de retour en OCR, la formule est toujours là | à essayer |
| R20 | 1.15 | Suivi › Perception : donner un nom, puis changer de mode par la pastille | Le nom en cours reste affiché, il n'est pas redemandé | à essayer |
| R21 | 1.15 | Comparer : « Lancer le scan » sur une comparaison faite d'un dossier, puis sur une comparaison faite d'un fichier .csv | Dossier : caméra directe, dans son mode et avec sa formule. Fichier : le choix du mode la première fois, plus ensuite | à essayer |
| R22 | 1.16 | **À la prochaine version publiée** : ouvrir l'application sans rien toucher ; puis « Plus tard », passer à une autre application et revenir | La fenêtre « Mise à jour disponible » est là dès l'ouverture, sans passer par « Rechercher une mise à jour » ; après « Plus tard », elle revient au retour dans l'application ; jamais pendant un scan | à essayer |
| R23 | 1.17 | Dans un dossier OCR, écrire `\b(M)\s*(\d{4})\b`, laisser « Groupe capturé » sur « Tout », puis scanner une étiquette où la lettre est séparée des chiffres et une où ils sont collés | Les deux s'enregistrent sans espace, lettre et chiffres collés ; relue dans l'autre forme, la même étiquette ne fait pas de seconde ligne ; ce qui était déjà enregistré avec un espace reste tel quel | à essayer |
| R24 | 1.18 | Installer la 1.18 par la mise à jour proposée, puis regarder l'écran d'accueil ; activer les icônes à thème si tu t'en sers | Le nouveau logo : trois lignes bleues, deux ronds verts cochés et un rond vide, sur fond clair ; rien de rogné. En icône à thème, le même dessin aux couleurs du thème, coches lisibles | à essayer |
| R25 | 1.19 | Dossiers : l'icône en haut à droite › « Fichier .csv » › un export d'un dossier (ou une simple liste) | Le résumé « Importer un fichier » (numéros, noms, nom du dossier) ; « Importer » crée le dossier, qui s'ouvre avec ses noms ; son Suivi les montre perçus | à essayer |
| R26 | 1.19 | Sur la fiche d'un dossier, « Importer / exporter » | La feuille à trois choix ; « Exporter en .csv » et « Importer des noms » marchent comme avant | à essayer |
| R27 | 1.19 | **Deux téléphones en 1.19.** Sur l'un : « Importer / exporter » › « Envoyer à un téléphone ». Sur l'autre : Dossiers › icône › « Autre téléphone », viser le code | La première fois, Android demande « Appareils à proximité » sur chacun ; le code se lit, les deux se relient, « Envoyé », puis le résumé ; « Importer » : le dossier arrive avec ses noms et son Historique. Regarder aussi le viseur : ses coins blancs se perdaient sur un fond blanc à l'émulateur (rien changé sans aperçu) | à essayer |
| R28 | 1.19 | Renvoyer le même dossier au même téléphone, après une perception faite sur le premier | « « Batteries » existe déjà », rien de coché ; « Fusionner » : l'article perçu change de main, rien n'est doublé ; « Nouveau dossier » : « Batteries (2) » | à essayer |
| R29 | 1.19 | Depuis une comparaison, l'icône « Exporter » › « Envoyer à un téléphone » ; puis, pendant un envoi, éloigner les téléphones ou couper le Bluetooth | La comparaison arrive avec ses verts (ou, fusionnée, les verts s'additionnent) ; une coupure affiche « La liaison s'est coupée… », rien n'est écrit | à essayer |
| R30 | 1.20 | Scanner une quinzaine d'étiquettes à la suite dans le même dossier | Les deux derniers numéros scannés sont toujours ceux qu'on voit sous la caméra, le plus récent en haut | à essayer |
| R31 | 1.20 | Avec plus de dix captures : « Tout voir », descendre dans la liste, « Replier » | « Replier » reste visible sous l'en-tête bleu ; une fois replié, les deux derniers numéros sont là | à essayer |

## 7. Journal des évolutions

| Date | Évolution | Fichiers de consignes impactés |
|---|---|---|
| 2026-12-24 | **Les deux derniers numéros scannés restent visibles (1.20, décision 48).** *Entrée écrite par Claude (session cloud).* **Cause** : `LazyColumn` reste accrochée, par sa clé, à la ligne qu'elle montrait ; une lecture posée en tête arrivait donc au-dessus, hors de vue. Le défaut n'apparaît qu'une fois la liste plus haute que l'écran (une dizaine de lignes). `ScanDrawer` reçoit la dernière lecture (`newest`) et demande la tête de liste (`requestScrollToItem(0)`) quand elle change et quand le tiroir se déplie ou se replie ; hors du chemin critique du scan. **Second défaut, trouvé par le test** : `BottomSheetScaffold` (Material 3 1.3.0) n'applique son `modifier` qu'au contenu, pas au tiroir ; déplié sur une longue liste, celui-ci passait sous l'en-tête avec « Replier » et les dernières lignes. La marge est désormais sur un cadre autour. **Vérifié** : deux tests neufs dans `FolderCapturesTest` (captures, suivi), qui échouent tous deux sans le correctif ; captures d'écran relues. Rien d'essayé sur téléphone (R30, R31). | contexte, workflow, outils, CLAUDE.md |
| 2026-12-05 | **Version 1.19 vérifiée sur émulateur, publiée, puis contrôlée après publication.** *Entrée écrite par Claude (session cloud).* **Avant publication** (`verif-suivi.yml`, exécutions n° 14 à 17 : la 1.18 publiée installée avec ses données, la 1.19 par-dessus). N° 14 arrêtée par une fenêtre « Pixel Launcher isn't responding » que `uiautomator` ne voyait pas (l'appui tombait dessus) : le script la fait taire (`hide_error_dialogs`, piège ajouté à `outils.md` § 6 bis). N° 15 : tout l'ancien parcours passe, mais celui du partage partait de l'écran de scan resté ouvert : l'application est relancée avant. N° 16 réussie, **mais l'écran d'envoi affichait le refus d'autorisation** alors que les autorisations « Appareils à proximité » étaient accordées : les services Google demandent aussi l'état du Wi-Fi, déclaré jusque-là pour Android 12L et avant seulement ; déclaré pour tous les Android (`ca371a8`), et le code d'erreur rendu par la liaison est désormais écrit dans le journal du téléphone. **N° 17 réussie** : import d'un fichier comme dossier (résumé, puis fiche « 2 perçus »), feuille « Importer / exporter », écran d'envoi « En attente de l'autre téléphone… » avec son QR code pendant que la radio annonce (journal des services Google), écran de réception caméra ouverte et veille interdite, plus tout l'ancien parcours. Vu sur la capture : les coins blancs du viseur se perdent sur un fond blanc (le haut de la scène simulée) — rien changé sans aperçu, ajouté à R27. **Publication** : la compilation n° 25 est rouge, 108 tests Robolectric refusés par Maven Central (429) au téléchargement de leur Android simulé, avant leur première ligne ; le workflow le garde désormais en cache et le prend au miroir de Google (`710d372`, étape rejouée en session avant l'envoi). N° 26 (partie au push) : tests verts, APK déposé dans `release/` (`b0cfa8e`), **release `v1.19` publiée** avec `SuivieMAT-1.19-arm64-v8a.apk` (21,5 Mo). Relu par le lien public : même SHA-256 (`c109b518…`) que le fichier de `release/` et que l'annonce de l'API ; `aapt2` lit `versionCode` 20, `versionName` 1.19 et les permissions de la liaison. **Mise à jour intégrée vérifiée sur la release réelle** (`verif-mise-a-jour.yml`, exécution n° 15) : une « version 0.1 » se voit proposer la 1.19 à l'ouverture, au retour et à la réouverture, la télécharge, Android l'installe, version installée 1.19. **`verif-noms`** : n° 4, la nouvelle fiche passe (« Importer / exporter » puis « Importer des noms »), mais le contrôle de l'export attendait encore l'export simple de la 1.13 — périmé depuis la 1.14, où un dossier nommé s'exporte en inventaire et journal ; corrigé (`02effb8`), n° 5 réussie (inventaire et six mouvements relus, Comparer inchangé). **Reste à faire par l'utilisateur** : installer la 1.19 par la mise à jour proposée, puis la recette R25 à R29 — la liaison réelle demande deux téléphones. | `outils.md`, `workflow.md` |
| 2026-12-05 | **Import dans Dossiers et partage par QR code entre deux téléphones : codé (1.19).** *Entrée écrite par Claude (session cloud).* **Sa réponse** au dernier tour : « Q16 oui, Q17 go » (décision 47). **Ce qui est construit** (§ 4 quater) : `FolderCsv` et l'import d'un fichier comme dossier ; le format d'échange (`ShareCodec`, `ShareFrames`, `ShareInvites`) ; la fusion (`FolderMerge`, `ComparisonMerge`) ; `ShareDao` et `ShareRepository` (tout d'un seul tenant, journal en ajout seul) ; la liaison (`share/PhoneLink`, Nearby Connections 19.3.0 — la 19.5.1 est compilée pour Kotlin 2.4, refusée par le compilateur du projet) et le QR code (ZXing 3.5.4) ; les écrans validés : icône d'import des onglets et sa feuille, bouton « Importer / exporter » de la fiche, icône « Exporter » à deux choix de la comparaison, écran qui envoie, écran qui reçoit, fenêtres d'arrivée, écrans d'échec. Permissions selon la documentation des services Google (vérifiée en ligne le jour même) ; base inchangée (version 4). **Écarts avec les aperçus, faute d'aperçu** (choix du développeur, décision 47) : texte d'échec côté envoi, fenêtre « Comparaison reçue » calquée sur « Dossier reçu ». **Vérifications** : 504 tests, 0 échec, sans avertissement du compilateur (47 nouveaux : format, morceaux, QR code relu par le décodeur de ZXing, fusion, lecture des .csv, base en mémoire, deux téléphones simulés avec leurs vrais ViewModels et deux bases, dix-huit écrans rendus) ; **cinq règles faussées exprès**, chacune refusée par au moins un test (une sixième, l'empreinte non vérifiée, n'était d'abord pas vue : un test ajouté la refuse) ; `assembleOptimise` réussi, `aapt2` lit 1.19 (`versionCode` 20) et les permissions attendues ; rendu réel à côté de l'aperçu validé, `docs/previews/partage/valide-et-reel.png` — un défaut vu et corrigé (le sous-titre de l'onglet Dossiers passait sur deux lignes). `verif-suivi` et `verif-noms` mis à jour pour la nouvelle fiche et l'icône de Comparer (le premier rejoué ci-dessous, le second non) ; `verif-suivi` part désormais de la 1.18 et joue en plus l'import d'un fichier et les écrans du partage. Contrôle « dépôt public » fait avant le commit. **Non vérifié** : la liaison réelle entre deux téléphones (recette R27 à R29) ; la caméra lisant le code. **Prochaine étape** : vérification sur émulateur, puis publication par la CI. | `contexte.md`, `workflow.md`, `outils.md`, `CLAUDE.md` |
| 2026-12-05 | **Import et partage : deuxième tour répondu, plan arrêté, feu vert demandé.** *Entrée écrite par Claude (session cloud).* **Sa réponse** au deuxième tour, recopiée dans la décision 46 : « Q12 B, Q13 A, Q14 A, Q15 oui » — la fiche reçoit un bouton « Importer / exporter » qui ouvre une feuille, l'icône « Exporter » de la comparaison ouvre deux choix, la liaison passe par les services Google « Appareils à proximité ». Plan du § 4 quater arrêté : douze tâches, une seule livraison (1.19). Bibliothèques repérées, non ajoutées : `play-services-nearby` 19.5.1, ZXing `core` 3.5.4. **Troisième tour** sur la même page (version 3) : Q16, les quatre écrans d'échec que les aperçus ne montraient pas encore (images `docs/previews/partage/img/q16-…`, même disposition que l'écran « caméra refusée »), et Q17, le feu vert. Contrôle « dépôt public » fait avant le commit. **Prochaine étape** : sa réponse ; sur son feu vert, T1. | `contexte.md`, `workflow.md` |
| 2026-12-05 | **Import et partage : premier tour de la disposition répondu, deuxième tour posé, aucun code.** *Entrée écrite par Claude (session cloud).* **Sa réponse** au premier tour (Q8 à Q11), recopiée dans la décision 45 : Q8 C (icône dans l'en-tête), Q9 A avec la précision « Fusionner Import/export en 1 bouton qui se développe en choix », Q10 « Ni A, Ni B, le QR Code est un système de liaison, les fichiers ne sont pas écrite dans le QR code », Q11 oui. La précision de Q10 change l'architecture prévue : un seul QR code, qui relie, et une liaison entre les téléphones — ce qui touche aussi la règle « le réseau ne sert qu'à la mise à jour » (décision 34), à réécrire avec lui selon Q14. **Deuxième tour** sur la même page (version 2, même adresse) : Q12 forme du bouton « Importer / exporter » de la fiche, Q13 une icône ou deux sur la comparaison, Q14 la liaison (services Google « Appareils à proximité », Wi-Fi créé par le téléphone, Wi-Fi du magasin, ou Internet), Q15 le partage pas à pas avec un seul code ; images `docs/previews/partage/img/q12-…` à `q15-…`, sans texte coupé, page vérifiée à 400, 720 et 1 280 px. Plan du § 4 quater revu en conséquence (T3 et T6). Contrôle « dépôt public » fait avant le commit. **Prochaine étape** : ses réponses à Q12 à Q15, puis son feu vert sur le plan. | `contexte.md`, `workflow.md` |
| 2026-12-05 | **Import dans Dossiers et partage par QR code : fonctionnement décidé, disposition des écrans en questions, aucun code.** *Entrée écrite par Claude (session cloud).* Demandé par l'utilisateur : « Permet l'import de dossier depuis "Dossiers" en plus de "Comparer". Permet un partage rapide entre 2 téléphone ayant l'application. Par QR code toute procédure via l'application ». **Ses réponses Q1 à Q7** (outil de questions, en deux fois, la seconde née de ses réponses « Choix » et « Si partage depuis "Comparer" ») : décision 44. **Aperçus** : les écrans d'aujourd'hui rendus par Robolectric (test temporaire, retiré avant le commit : `docs/previews/partage/actuel-*.png`), les propositions dessinées par-dessus à la vraie largeur (384 dp, police 115 %), aucun texte coupé (contrôle automatique) ; quatre planches `docs/previews/partage/q8-importer-recevoir.png` à `q11-recevoir.png`, envoyées en image. L'outil de questions a été interrompu par un redémarrage de la session ; l'utilisateur a demandé ensuite : « Refait moi la présentation visuel avec question sur HTML comme les consignes dans https://github.com/JRRocks/Library ». Fait selon `cadrage` § 2 (Library au commit `1eed783`, le même que la copie installée) : page privée à cocher <https://claude.ai/artifact/4itiZWSid7uTQN8tFyoxxT>, recommandation cochée d'avance, une image par choix, une précision libre par question, « Tout recommandé », texte à copier ; source dans `docs/previews/partage/page-a-cocher.html`. Vérifiée à 400, 720 et 1 280 px : aucun débordement, aucune erreur de script, le texte suit les choix. Contrôle « dépôt public » fait avant le commit (données inventées seulement). **En attente** : ses réponses à Q8 à Q11 (§ 6, ligne 21). **Prochaine étape** : ses réponses, puis son feu vert sur le plan du § 4 quater (onze tâches ; la première, T1, lire un .csv comme un dossier). | `contexte.md`, `workflow.md` |
| 2026-12-05 | **Version 1.18 publiée, puis contrôlée après publication.** *Entrée écrite par Claude (session cloud).* CI, exécution n° 24 (commit `26dda4a`, partie d'elle-même au push) : tests unitaires, APK optimisé déposé dans `release/` (`64bc39b`), **release `v1.18` publiée** avec `SuivieMAT-1.18-arm64-v8a.apk` (21,4 Mo). Relu depuis la session par le lien public : même taille et même SHA-256 (`99b0f6cd…`) que le fichier de `release/` et que l'annonce de l'API ; `aapt2` lit `versionCode` 19, `versionName` 1.18, et une icône adaptative à calques vectoriels sur fond `#E6EAF4`. **Mise à jour intégrée vérifiée sur la release réelle** (`verif-mise-a-jour.yml`, exécution n° 14, émulateur Android 14) : une « version 0.1 » se voit proposer la 1.18 à l'ouverture, au retour et à la réouverture, la télécharge, Android l'installe, version installée 1.18. Première tentative morte à la compilation, avant tout essai : le dépôt de dépendances n'a pas servi le plugin KSP à cette machine (piège connu, `outils.md` § 6 bis) ; relancée une fois, elle réussit. **Reste à faire par l'utilisateur, sur le Galaxy S25** : installer la 1.18 par la mise à jour proposée et regarder le logo sur l'écran d'accueil (R24). | `outils.md`, `workflow.md` |
| 2026-12-05 | **Nouveau logo : la liste qui passe au vert, en vectoriel (décision 43, 1.18).** *Entrée écrite par Claude (session cloud).* **Sa réponse** aux trois questions, par l'outil de questions : Q1 « E » (Liste au vert ; la recommandation était B), Q2 « Fond clair, dessin bleu » (la recommandation était le fond bleu), Q3 « Oui, version 1.18 ». Décision 43 (`contexte.md` § 5). **Ce qui est construit** : le logo en calques vectoriels Android, mêmes tracés en couleurs et en monochrome (`drawable/ic_launcher_foreground.xml`, `drawable/ic_launcher_monochrome.xml`), fond `ic_launcher_background` passé de `#E8E9EE` à `#E6EAF4` ; les deux images PNG de l'ancien logo retirées (elles restent dans l'historique de git, encore présentes au commit `3523c86`) ; le logo seul en SVG, `docs/logo/suiviemat.svg`, dans la forme du S25. Les coches sont de vrais trous, pour le calque monochrome que le lanceur teinte d'une seule couleur. **Fidèle à l'aperçu** : rendus par Chromium et comparés pixel à pixel à l'aperçu validé, le SVG et les calques Android n'en diffèrent que sur des bords lissés (masque échantillonné autrement, anneau tracé en surface plutôt qu'en trait). **Rendu réel par Android** (`capture/LauncherIconTest`, Robolectric en graphismes natifs), placé à côté de l'aperçu validé : `docs/previews/logo/valide-et-reel.png` — forme du S25, rond, icône à thème, aucun écart visible. Le masque d'Android sous Robolectric est le carré à petits coins d'AOSP : les deux formes sont posées par le test (piège noté dans `outils.md` § 6 quater). **Tests** : **457, 0 échec**, sans avertissement du compilateur — 4 nouveaux (calques vectoriels et fond ; dessin dans la zone sûre ; coches évidées ; capture). **Trois logos faussés exprès, tous refusés** : le fond d'avant, une barre sortie de la zone sûre, une coche peinte au lieu d'évidée ; une coche seulement privée de la règle pair-impair reste un trou (tracée en sens inverse du rond) : ce n'était pas un défaut. `assembleOptimise` réussi ; `versionName` 1.18 (`versionCode` 19). **Non vérifié sur le téléphone** : l'écran d'accueil du S25 et l'icône à thème de One UI (recette R24, qui remplace R15). | `contexte.md`, `workflow.md`, `outils.md`, `CLAUDE.md` |
| 2026-12-05 | **Nouveau logo : cinq dessins proposés, trois questions posées, aucun code.** *Entrée écrite par Claude (session cloud).* Demandé par l'utilisateur : « Refait moi mon logo app. Quelque chose de simple en svg ». **État réel** : le logo est une image PNG de 432 px fournie par l'utilisateur (`drawable-nodpi/ic_launcher_foreground.png` : rayonnage, trois cartons, presse-papiers), sur fond `#E8E9EE`, avec le calque monochrome de la phase 9 ; aucun écran de l'appli ne l'affiche, seuls le lanceur et l'écran de démarrage d'Android. **Aperçu** (`docs/previews/logo/`, une image par question, 400 px de large, rendue par Chromium sans fenêtre) : Q1 le dessin — A « Rayonnage » (le logo actuel redessiné simple), **B « Caisse dans le viseur »** (recommandé : dit « scanner » et « inventaire » en deux formes), C « Coche dans le viseur », D « Étiquette » à code-barres, E « Liste au vert » ; chacun dans la forme du S25 (carré arrondi, approché par une superellipse) et en rond, puis à peu près à la vraie taille sur un écran d'accueil sombre. Q2 les couleurs — **fond bleu de l'en-tête (`#22386F`), dessin blanc** (recommandé), ou fond clair (`#E6EAF4`), dessin bleu ; vert de la barre d'avancement pour la coche ; les cinq dessins sur écran d'accueil sombre et clair, et en icône à thème. Q3 le mettre dans l'appli (version 1.18, recommandé) ou seulement le fichier SVG. Tous les dessins tiennent dans la zone sûre des icônes adaptatives (cercle de 66 dp sur 108) et n'ont qu'une couleur de dessin, pour le calque monochrome. Q1 a cinq choix : l'outil de questions n'en porte que quatre, E passe par « Autre ». **Prochaine étape** : sa réponse, puis le dessin retenu en `VectorDrawable` (premier plan et monochrome), le fichier SVG dans le dépôt, version 1.18. | `workflow.md` |
| 2026-12-05 | **Regex Auto : plusieurs exemples — diagnostic, trois questions posées, aucun code.** *Entrée écrite par Claude (session cloud).* Demandé par l'utilisateur : « corrige Regex Auto et dit moi comment lui donner 2 variables voir plusieurs méthode qu'il doit pouvoir matché sous la même formule ». **État réel** : les exemples se donnent déjà dans le même champ, séparés par une virgule (ou un point-virgule, ou un retour à la ligne : `RegexSuggester.EXAMPLE_DELIMITERS`), ce que dit le texte sous le champ ; mais `merge` exige que tous les exemples aient exactement les mêmes blocs, séparateurs compris — « M 2456, M3896 » (l'espace sur l'un seulement) et deux formats différents sont donc refusés (« Ces exemples n'ont pas le même format »), vérifié en rendant la vraie fenêtre. **Trois questions posées** sur l'aperçu `docs/previews/regex-auto/q1-q3-regex-auto.png` (vraie fenêtre pour aujourd'hui, pièces de l'application pour les propositions, ce qu'enregistre chaque formule calculé par le vrai moteur, numéros inventés) : Q1, avec et sans espace, ce que garde la formule — A sans l'espace, toujours (`\b([A-Z])[ ]?(\d{4})\b`, recommandé, cohérent avec la décision 42) ou B tel que lu ; Q2, des formats vraiment différents — A une formule qui accepte chacun (`(?:…|…)`, recommandé) ou B garder le refus ; Q3, une ligne nouvelle « Enregistre : … » sous la formule cochée. | `workflow.md` |
| 2026-12-04 | **Version 1.17 publiée, puis contrôlée après publication.** *Entrée écrite par Claude (session cloud).* CI, exécution n° 23 (commit `def6aef`, partie d'elle-même au push) : tests unitaires, APK optimisé déposé dans `release/` (`abf20f8`), **release `v1.17` publiée** avec `SuivieMAT-1.17-arm64-v8a.apk` (21,4 Mo). Relu depuis la session par le lien public : même taille et même SHA-256 (`57f56b5e…`) que le fichier de `release/` et que l'annonce de l'API ; `aapt2` lit `versionCode` 18, `versionName` 1.17, `arm64-v8a`, non debuggable ; `apksigner` montre le même certificat que la 1.16 publiée (`46b93786…`), donc une installation par-dessus. **Mise à jour intégrée vérifiée sur émulateur après la publication** (`verif-mise-a-jour.yml`, exécution n° 13) : la release `v1.17` réelle proposée à l'ouverture, au retour et à la réouverture, puis installée par Android ; version installée 1.17. **Reste à faire, hors session cloud** : le miroir Drive et la copie de l'APK dans `APK release/`, depuis le PC. | `workflow.md`, `outils.md` |
| 2026-12-04 | **Une formule OCR garde ce qui est entre parenthèses, mis bout à bout (décision 42, 1.17).** *Entrée écrite par Claude (session cloud).* **Sa réponse** à Q1, par l'outil de questions : **« A · Bout à bout »**, la recommandation. Écrite dans la décision 42 (`contexte.md` § 5), avec les variantes écartées et le revers accepté. **Ce qui est construit** : dans `RegexRuleEngine.extract`, « Tout » (groupe 0) garde, quand la formule a des parenthèses, les groupes mis bout à bout (`outerGroups`) — seuls les plus extérieurs, un groupe qui n'a rien capturé sauté, et une lecture qui ne laisse rien à garder ne donne rien ; sans parenthèses, la correspondance complète ; « 1 », « 2 »… inchangés. Rien ne change à l'écran ni dans la base : `groupIndex` garde ses valeurs, seul le sens de 0 change pour une formule à parenthèses. Le filtre des codes (`conforms`) n'est pas touché, le banc OCR non plus (ses formules n'ont pas de parenthèses). Sur le chemin critique, rien qui suspende : un `StringBuilder` par correspondance. **Tests** : **453, 0 échec**, sans avertissement du compilateur — 10 nouveaux dans `RegexRuleEngineTest`, un de bout en bout dans `ScanMemoryViewModelTest` (le vrai écran de scan en OCR, de la lecture à la base : « M 4821 » puis « M7305 » donnent M4821 et M7305, et la première relue collée ne fait pas de seconde ligne), un rendu dans `FolderCapturesTest` (`35-fiche-formule-a-parentheses`). **Sept règles faussées exprès, toutes refusées** : « Tout » qui garde toute la correspondance comme avant, les parenthèses comptées sans parenthèses, un groupe choisi mis bout à bout avec les autres, les groupes imbriqués recopiés, un groupe vide qui arrête tout, une lecture vide qui rend la correspondance, les morceaux dans le mauvais ordre. **Un test instable trouvé et réparé** : « un dossier qui n a rien retenu repart de la derniere formule enregistree » échouait une fois sur trois — il ouvrait le dossier avant que la note « dernière formule utilisée » soit écrite dans les réglages (écriture sur le fil des entrées-sorties, réglages partagés d'un test à l'autre) ; il attend maintenant l'écriture, huit passages sur huit. Ce n'est pas un défaut de l'application : personne ne rouvre un dossier dans la milliseconde. **Rendu réel à côté de l'aperçu validé** (`docs/previews/formule-groupes/valide-et-reel.png`) : rien ne change à l'écran, comme prévu ; la fiche du dossier montre M4821 et M7305, enregistrés par le vrai écran de scan. **Vérifié sur émulateur, avant publication** (`verif-suivi.yml`, exécution n° 13, Android 14 x86_64, APK optimisé R8, caméra simulée) : la 1.16 publiée installée avec ses données, la 1.17 par-dessus, base en version 4 des deux côtés, rien de perdu ; tout le parcours du suivi, des modes, des formules retenues et de Comparer ; onze constats sans écart sur la caméra et la veille. La lecture d'une étiquette elle-même ne s'y exerce pas : la caméra simulée ne rend aucun texte, d'où les tests de bout en bout ci-dessus. **Une erreur de méthode de ma part** : le contrôle « rien de privé » était lancé suivi d'un filtre qui avalait son code de sortie ; un point signalé n'a donc pas arrêté le commit `cec3353`. Relu ensuite : faux signal, un motif de clé d'API reconnu au milieu des données d'une image intégrée à l'aperçu, rien de privé n'est parti. Le code de sortie est désormais vérifié avant chaque commit. **Non vérifié** : la lecture réelle de ses étiquettes sur le S25 — l'émulateur ne rend aucun texte lisible ; recette R23 (§ 6 bis). | `contexte.md`, `workflow.md`, `outils.md`, `CLAUDE.md` |
| 2026-12-04 | **Formule OCR : les parenthèses n'isolent pas — diagnostic, une question posée, aucun code.** *Entrée écrite par Claude (session cloud).* Signalé par l'utilisateur, capture de l'écran de scan à l'appui (dossier OCR, formule `\b(M)\s+(\d{4})\b`, une capture enregistrée avec un espace entre la lettre et les chiffres), et la photo d'une seconde étiquette où lettre et chiffres sont collés : « les () n'isole pas le résultat » ; la seconde étiquette n'est pas lue, alors que `\bM\d{4}\b` la lit mais ne lit pas la première ; « Soit le problème vient de l'application, soit de ma formule regex. » **Diagnostic, fait avec le vrai moteur** (`RegexRuleEngine.extract`, groupe par groupe, sur ses deux lectures puis sur deux numéros inventés) : **les deux**. La formule : `\s+` exige au moins un espace, d'où l'étiquette collée jamais lue ; `\s*` lit les deux. L'application : sous la formule, « Groupe capturé » garde la correspondance entière (« Tout », choisi d'office) ou un seul groupe, jamais plusieurs mis bout à bout ; et aucune formule ne peut sauter l'espace du milieu, une correspondance étant toujours d'un seul tenant. Aucune formule ne donne donc aujourd'hui le numéro sans espace. **Vu au passage, non corrigé** : « Regex Auto », à qui l'on donne les deux formes (avec et sans espace), répond « incompatible ». **Question posée** (Q1, aperçu `docs/previews/formule-groupes/q1-parentheses.png`, fenêtres dessinées par l'application elle-même sous Robolectric, valeurs calculées par le moteur ou par un prototype) : A « Tout » garde ce qui est entre parenthèses, mis bout à bout (recommandé : rien ne change à l'écran ; revers, des parenthèses posées pour un « ou » ne garderaient que leur contenu) ; B un choix « 1+2 » de plus (à 384 dp et police à 115 %, il dépasse à droite et la rangée défile) ; C un interrupteur « Retirer les espaces » ; D ne rien changer, `\bM\s*\d{4}\b` gardant l'espace. **Outil** : la fenêtre de formule (un `ModalBottomSheet` à champ de texte) se dessine sous Robolectric si l'horloge de Compose est pilotée à la main et le champ n'a pas le focus — contrairement à la fenêtre du nom, qui l'a. | `workflow.md` |
| 2026-12-02 | **Version 1.16 publiée, puis contrôlée après publication.** *Entrée écrite par Claude (session cloud).* CI, exécution n° 22 (commit `8085f94`, partie d'elle-même au push) : tests unitaires, APK optimisé déposé dans `release/` (`de35c7b`), **release `v1.16` publiée** avec `SuivieMAT-1.16-arm64-v8a.apk` (21,4 Mo). Relu depuis la session par le lien public : même taille et même SHA-256 (`59aa2996…`) que le fichier de `release/` et que l'annonce de l'API ; `aapt2` lit `versionCode` 17, `versionName` 1.16, `arm64-v8a`, non debuggable ; `apksigner` montre le même certificat que la 1.15 publiée (`46b93786…`), donc une installation par-dessus. **Mise à jour intégrée vérifiée sur émulateur après la publication** (`verif-mise-a-jour.yml`, exécution n° 12) : la release `v1.16` réelle est proposée à une « version 0.1 » à l'ouverture, au retour depuis l'écran d'accueil et à la réouverture, puis téléchargée et installée par Android ; la 1.16 installée ne propose plus rien et répond « à jour ». Le quota de l'API de GitHub est passé de 51 à 45 pendant le parcours : six ouvertures ou recherches, six requêtes — une par ouverture, comme prévu. **Pour le téléphone de l'utilisateur** : sa version actuelle garde l'ancienne règle des six heures ; la 1.16 s'obtient en touchant « Rechercher une mise à jour », et c'est à partir d'elle que la recherche se fait à chaque ouverture. **Reste à faire, hors session cloud** : le miroir Drive et la copie de l'APK dans `APK release/`, depuis le PC. | `workflow.md`, `outils.md` |
| 2026-12-02 | **La mise à jour se cherche à chaque ouverture (décision 41, 1.16).** *Entrée écrite par Claude (session cloud).* Demandé par l'utilisateur, juste après la publication de la 1.15 : « Met en place un check de mise à jour auto selon le dernier release sur Github ». **État réel du code, relu avant de répondre** : ce contrôle existait depuis la 1.12 (décision 34), mais il ne partait qu'au lancement de l'application et au plus une fois toutes les six heures (`UpdatePolicy`), et revenir dans l'application restée en mémoire ne cherchait rien. **Une erreur de ma part** : le message de livraison de la 1.15 lui annonçait « L'application te la propose à l'ouverture ». C'était inexact — trois versions avaient été publiées le même jour, la sienne avait pu chercher moins de six heures plus tôt. Je le lui ai dit dans la question. **Deux questions, par l'outil de questions, la recommandation en premier** : Q1, quand chercher — **« À chaque ouverture »** (la recommandation), contre « garder les six heures » ou « même application fermée », avec notification ; Q2, après « Plus tard » — **« À chaque ouverture »**, contre « six heures après » (la recommandation) ou « plus pour cette version ». Décision 41 (`contexte.md` § 5). **Pas d'aperçu** : rien de ce qui se voit ne change, ni la fenêtre ni ses textes ; seul le moment où elle apparaît change, et c'est lui qui l'a choisi. **Ce qui est construit** : `UpdateHost` écoute le moment où l'Activity redevient visible (`ON_START`) et appelle `UpdateViewModel.onAppOpened()` — le lancement passe par le même chemin ; plus aucune cadence (`UpdatePolicy` supprimé, la date de la dernière recherche n'est plus retenue dans `SettingsDataStore`) ; « Plus tard » ne retient rien ; aucune recherche ne part tant qu'une fenêtre de mise à jour est en cours ni tant qu'une autre recherche est partie ; `UpdateRepository` passe derrière l'interface `UpdateSource`, pour que le vrai ViewModel et sa vraie fenêtre se testent devant un GitHub de test. Détail au § 3 quater. **Tests** : **441, 0 échec**, sans avertissement du compilateur — 17 nouveaux (`UpdateViewModelTest`, ce que fait une ouverture ; `UpdateHostTest`, l'ouverture et le retour vus depuis une vraie activité quittée puis retrouvée), 4 retirés avec la cadence de six heures qu'ils gardaient. **Neuf règles faussées exprès, toutes refusées** par au moins un test : un délai de six heures qui revient, le retour qui n'est plus branché, plus rien de branché, « Plus tard » qui retient la version, une recherche pendant qu'une fenêtre est en cours, deux recherches en même temps, l'ouverture qui parle hors connexion, l'ouverture qui dit « à jour », la fenêtre hors des trois onglets. **Vérifié sur émulateur, avant publication** (Android 14 x86_64, APK optimisé R8). `verif-mise-a-jour.yml`, exécution n° 10 : une « version 0.1 » du nouveau code voit la release `v1.15` — proposée à l'ouverture ; après « Plus tard », rien ne revient tant qu'on reste dans l'application ; proposée de nouveau au retour depuis l'écran d'accueil, puis à la réouverture après un arrêt complet ; recherche à la demande, téléchargement, installation par Android, version installée 1.15, « à jour ». Exécution n° 11, **le même parcours rejoué sur le code de la 1.15** (entrée `app_ref`, ajoutée à ce workflow) : elle échoue comme attendu à « la mise à jour n'est pas proposée au retour dans l'application », quota de l'API intact. `verif-suivi.yml`, exécution n° 12 : la 1.15 publiée installée avec ses données, la 1.16 par-dessus, base en version 4 des deux côtés, tout le parcours du suivi, des modes et de Comparer, onze constats sans écart. **Deux échecs de mon outil avant cela, compris puis réparés** : à l'exécution n° 8, la mise à jour était bien proposée à l'ouverture, mais la ligne suivante lisait l'écran une seule fois et n'a vu que la fenêtre « Pixel Launcher isn't responding » du système — la lecture partagée (`verif-maj/ui.py`) ferme maintenant cette fenêtre puis relit, échec rejoué hors ligne ; à l'exécution n° 7 (code de la 1.15), l'application avait été ouverte six secondes après le démarrage de l'émulateur, avant qu'il ait du réseau, et sa recherche était tombée dans le vide — le script attend maintenant qu'Android tienne son réseau pour validé, et écrit le quota de l'API de GitHub pour qu'une recherche qui n'est pas partie se distingue d'un quota épuisé. **Deux compilations rouges sans rapport avec le code** (`verif-suivi` n° 11, `verif-mise-a-jour` n° 9) : le dépôt de dépendances n'a pas servi le plugin KSP à ces machines-là, alors que les exécutions voisines compilaient ; relancées une fois chacune (pièges notés dans `outils.md` § 6 bis). **Limite connue** : une requête à l'API de GitHub par ouverture, soixante par heure et par adresse sans compte ; au-delà la recherche se tait. Noté dans `plan-suivimat.md` § 0, avec une parade. **Non vérifié sur le téléphone** : tout. Et le nouveau comportement ne s'y verra qu'à la version suivante — une application en 1.15 ou avant garde ses six heures, il faut y toucher « Rechercher une mise à jour » pour recevoir la 1.16. Recette R22 (§ 6 bis). | `contexte.md`, `workflow.md`, `outils.md`, `plan-suivimat.md`, `CLAUDE.md` |
| 2026-12-02 | **Version 1.15 publiée, puis contrôlée après publication.** *Entrée écrite par Claude (session cloud).* CI, exécution n° 21 (commit `ef6d3ca`, partie d'elle-même au push) : tests unitaires, APK optimisé déposé dans `release/` (`ab11d47`), **release `v1.15` publiée** avec `SuivieMAT-1.15-arm64-v8a.apk` (21,4 Mo). Relu depuis la session par le lien public : même taille et même SHA-256 (`9703e2ca…`) que le fichier de `release/` et que l'annonce de l'API ; `aapt2` lit `versionCode` 16, `versionName` 1.15, `arm64-v8a`, non debuggable ; `apksigner` montre le même certificat que la 1.14 publiée (`46b93786…`), donc une installation par-dessus. **Mise à jour intégrée vérifiée sur émulateur** (`verif-mise-a-jour.yml`, exécution n° 6, lancée par l'API après la publication) : la release `v1.15` réelle est proposée à une « version 0.1 » (« La version 1.15 est disponible (20 Mo) »), téléchargée, installée par Android ; version installée 1.15. **Suivi rejoué sur le code publié** (`verif-suivi.yml`, exécution n° 10) : même parcours que la n° 8, onze constats sans écart sur la caméra et la veille. **Une précision sur l'entrée précédente** : le diagnostic ajouté depuis montre où le rapport de la caméra nomme encore l'application une fois la caméra fermée — dans la fiche de la caméra (« Camera device 1 dynamic info », ligne « Client package »), l'application tournant toujours (vingt secondes au moins à l'exécution n° 7) ; après un arrêt de l'application, la ligne a disparu. Ce n'est donc pas « la trace des sessions passées » en général, comme je l'avais écrit, mais cette fiche-là ; la conclusion ne change pas : seule la liste des clients ouverts se lit. **Reste à faire, hors session cloud** : le miroir Drive et la copie de l'APK dans `APK release/`, depuis le PC. | `workflow.md`, `outils.md` |
| 2026-12-02 | **Mode et formule retenus par dossier : construits, un défaut trouvé avant la livraison et corrigé, vérifiés sur émulateur avant publication (décision 40, 1.15).** *Entrée écrite par Claude (session cloud).* **Ses quatre réponses**, données par l'outil de questions sur les aperçus de `docs/previews/mode-par-dossier/` : Q1 « Oui, c'est ça », Q2 « A · Petit menu », Q3 « B · Pastille » (ce n'était pas la recommandation), Q4 « A · Comme les dossiers ». Elles sont écrites dans la décision 40 (`contexte.md` § 5), avec les variantes écartées. **Ce qui est construit** : base en version 4 (`MIGRATION_3_4`, sept colonnes ajoutées, rien de retiré) ; `domain/scan/ScanMemoryResolver`, les règles sans Android ; l'écran de scan retrouve sa formule à l'ouverture et la retient à chaque changement valide (`ScanViewModel`) ; « Reprendre le scan », Perception, Réintégration et « Lancer le scan » ouvrent la caméra sans écran de choix (`ScanListNavHost`, `FolderResumeModeScreen` et `TrackingModeScreen` supprimés) ; la pastille du mode et son menu (`ui/scan/ModeChip.kt`), le changement de mode par `Routes.scanAgain` ; détail au § 4 ter. **Choix de développeur, à connaître** : *une formule par mode* et non une par dossier — le premier modèle, une seule formule liée au dernier mode, perdait une formule tapée dès qu'on passait par un autre mode ; il a été refait avant toute livraison ; une formule fausse en cours de frappe ne se retient pas ; une comparaison a son propre mode et sa formule OCR, et se sert de ceux de son dossier tant qu'elle n'a pas les siens ; en suivi et en comparaison les codes se lisent sans filtre, comme avant ; sous « Nouveau scan », l'en-tête ne change pas avant la première capture ; au changement de mode, le nom en cours d'une perception est gardé, la liste « Mouvements » de l'écran repart de zéro et la torche repart éteinte. **Un défaut trouvé en relisant le code, avant toute livraison.** Changer de mode remplace un écran de scan par un autre, et Navigation Compose compose le nouvel écran *avant* de retirer l'ancien (ordre constaté par test : « entre OCR, entre QR_CODE, sort OCR »). Ce que l'ancien défaisait en partant tombait donc sur le nouveau : il retirait le drapeau qui interdit la veille, et déliait toute la caméra (`unbindAll()`). **Reproduit avant d'être corrigé** : deux des quatre tests de `ScanScreenReplacementTest` échouaient sur le code d'origine ; et sur émulateur, exécution n° 7 de `verif-suivi.yml` (code d'avant le correctif, caméra simulée) : veille revenue après chacun des quatre changements de mode, et **aperçu noir**, caméra sans aucun client, après le passage de l'OCR au code-barres puis du code-barres à l'OCR (ouverture et fermeture dans la même seconde au journal du service) — capture à l'appui. **Correctif** : la veille interdite compte ses porteurs (`ScreenAwake`), et l'aperçu ne délie en sortant que ses propres cas d'usage (`CameraPreview`). Aucune version publiée n'était touchée : la 1.14 ne permet pas de changer de mode depuis l'écran de scan. **Une erreur de mon outil, corrigée elle aussi** : à l'exécution n° 7, la sonde de la caméra a rendu trois verdicts faux (« ouverte » alors que la liste des clients, écrite à côté, était vide) : elle cherchait aussi le nom de l'application dans le reste du rapport, qui garde la trace des sessions passées. Elle ne lit plus que la liste des clients ouverts (piège noté dans `outils.md` § 6 bis). Les quatre écarts de veille, eux, étaient justes. **Vérifié sur émulateur, avant publication** (Android 14 x86_64, APK optimisé R8, 1.14 publiée installée d'abord) : exécution n° 6, sans caméra — base de la 1.14 passée de la version 3 à la version 4 sans rien perdre, mémoire du dossier lue dans la base à chaque étape (`NFC`, puis `OCR`, puis `OCR` avec `M[0-9]{4}`, puis `NFC` avec la formule gardée), caméra sans écran de choix, pastille, menu des quatre modes, nom de la perception gardé au changement de mode. Exécution n° 8, **code corrigé**, caméra simulée — le même parcours, plus Comparer : **aucun écart sur onze constats** ; après chaque changement de mode la caméra a l'application pour client et la veille reste interdite, en NFC la caméra est fermée ; la comparaison d'un dossier s'ouvre dans le mode de ce dossier, y trouve sa formule en passant à l'OCR et retient son propre mode sans toucher à celui du dossier (lu dans la base) ; la comparaison d'un fichier `.csv`, choisi dans le sélecteur d'Android, demande le mode la première fois seulement, et le retour mène à la liste. Exécution n° 9, **le même parcours rejoué sur le code d'avant le correctif** (entrée `app_ref` du workflow, sonde réparée) : elle échoue, comme attendu, sur sept écarts — la veille rendue après chacun des cinq changements de mode, la caméra fermée après les deux passages d'un mode à caméra à un autre. L'avant et l'après du même écran : `docs/previews/mode-par-dossier/camera-avant-apres-correctif.png`. **Tests** : **428, 0 échec**, sans avertissement du compilateur (43 de plus qu'en 1.14 : règles de la mémoire, vrai ViewModel de l'écran de scan ouvert puis rouvert dans les quatre modes, migration 3 → 4, routes, remplacement d'un écran de scan, rendus d'écran). Six règles faussées exprès font chacune échouer au moins un test : la formule d'un mode servie à tous les modes, une formule fausse retenue, un dossier neuf né sans formule, une formule venue d'ailleurs non retenue à l'ouverture, le mode non retenu à l'ouverture, le filtre du dossier appliqué en cachette en suivi ; une migration 3 → 4 faussée est refusée. **Deux pièges de Robolectric** rencontrés et notés (`outils.md` § 6 quater) : ML Kit n'y est pas initialisé (l'analyseur se crée désormais au premier besoin), et une écriture DataStore lancée du fil principal bloquait les suivantes entre deux tests (les écritures des réglages partent sur le fil des entrées-sorties). **Rendu réel à côté des aperçus validés** (`docs/previews/mode-par-dossier/valide-et-reel.png`, captures de l'émulateur) : la pastille est conforme (Q3 · B) ; le menu est celui de Material — plus étroit que le croquis, la coche à droite du mot, il descend de la pastille ; les en-têtes du Suivi et de Comparer, non dessinés dans la variante B, en sont dérivés (le dossier, puis la pastille). **Vu au passage, hors de la demande, non corrigé** : à la taille du téléphone de référence, le texte d'attente de la pastille de formule est coupé (« aucune, touche pou… » en OCR, « aucun, tous les codes s… » pour les codes) ; cela date d'avant la 1.15 et se décide avec l'utilisateur. **Non vérifié** : la lecture réelle d'une étiquette dans chaque mode, la caméra du S25 après un changement de mode (vue sur émulateur seulement), le clavier de One UI — recette R17 à R21 (§ 6 bis). | `contexte.md`, `workflow.md`, `outils.md`, `plan-suivimat.md`, `CLAUDE.md` |
| 2026-12-02 | **Mode et formule par dossier — cadrage ouvert, aucun code.** *Entrée écrite par Claude (session cloud).* Demandé par l'utilisateur, capture de l'en-tête de l'écran de scan à l'appui : « Par dossier, garde la formule regex utiliser à la dernière utilisation du dossier, et garde le mode de scan utilisé en derniers pour le dit dossier. » ; « Un dossier déjà créé de puce NFC sélectionne donc automatiquement RFID. Et un dossier de carte papier, sélectionne OCR avec formule » ; « Seulement pendant "Nouveau scan" on garde la selection de choix. » ; « Laisse toutefois la possibilité se changer le mode en cliquant sur "OCR" et "Modifier" dans l'image d'exemple. » **État réel du code, relu avant de demander** : le dossier retient déjà son dernier mode (`folders.defaultScanMode`, écrit à chaque ouverture d'un scan, Suivi compris), mais ne s'en sert que pour mettre une carte en avant dans l'écran de choix ; la formule n'est pas retenue par dossier — en OCR, c'est la dernière formule **enregistrée** utilisée, toutes listes confondues (`LAST_REGEX_RULE_ID`), une formule tapée sans être enregistrée est perdue à la sortie, et le filtre des codes repart vide à chaque ouverture ; trois écrans de choix du mode précèdent la caméra hors de « Nouveau scan » (`FolderResumeModeScreen`, `TrackingModeScreen`, `CompareScanModeScreen`) ; « Modifier » ouvre déjà la formule. **Lu dans ses mots, sans question** : le mode et la formule se retiennent par dossier, formule tapée sans être enregistrée comprise, filtre des codes compris ; « Nouveau scan » garde son écran de choix ; un dossier déjà créé connaît son mode, sa formule se retient à partir de sa prochaine utilisation. **Quatre questions posées sur aperçus à la taille de son téléphone** (`docs/previews/mode-par-dossier/`, planches statiques et PNG, textes mesurés dans la police de l'application, aucun coupé ; les cartes de l'écran de choix viennent d'une capture de l'émulateur, le reste est redessiné d'après le code), la recommandation en gras : **Q1** l'enchaînement — **« Reprendre le scan », Perception et Réintégration ouvrent la caméra directement**, ou le Suivi garde son écran de choix, ou à corriger ; **Q2** ce qui s'ouvre quand on touche le mode — **un petit menu sous le mot**, une feuille en bas où l'on coche puis « Appliquer », ou l'écran de choix aux quatre étiquettes ; **Q3** le repère sur le mot — **une petite flèche**, une pastille (l'en-tête prend 9 px de plus, mesuré), ou rien ; **Q4** Comparer, « Lancer le scan » — **comme les dossiers** (comparaison d'un dossier : son mode et sa formule ; fichier `.csv` : mode demandé la première fois, puis retenu), ou inchangé. **Pistes techniques, non engagées** : la formule et son groupe sur la ligne du dossier, base en version 4 par une migration écrite et testée (la migration de l'étape S5 de `plan-suivimat.md` deviendrait 4 → 5) ; la formule d'un dossier ne vaut que pour le mode avec lequel elle a été retenue ; un changement de mode rouvre l'écran de scan dans le nouveau mode, le nom en cours d'une perception étant gardé. Cette demande **révise** un point accepté le matin même dans la décision 38 (« le choix du mode précède la caméra ») : elle s'écrira en décision 40, par ajout. **Prochaine étape** : ses réponses, puis le plan, puis le code ; `versionName` 1.15 à la livraison. | `workflow.md` |
| 2026-12-02 | **Vérification du suivi rejouée après publication : un échec sur l'outil, réparé.** *Entrée écrite par Claude (session cloud).* Pour savoir si un workflow absent de la branche par défaut se lance à la main, `verif-suivi.yml` a été lancé par l'API sur le dernier commit : il part (réponse 204). **Cette exécution n° 4 a échoué** dès le premier appui : « Dossiers » n'apparaît pas, alors que l'écran au moment de l'échec ne montrait que « Pixel Launcher isn't responding », la fenêtre que l'émulateur pose par-dessus l'application. **Cause, dans l'outil et non dans l'application** : les aides écrites ce jour lisaient l'écran une seule fois, et `tap` cherchait son bouton sur une lecture pour le toucher d'après la suivante ; la fenêtre a surgi entre les deux. `ui.wait_for` la ferme depuis la 1.13, pas les lectures uniques. **Réparation** (`verif-suivi/verifier.py`) : toute lecture passe par `screen()`, qui ferme la fenêtre puis relit ; un appui se fait d'après la lecture qui a trouvé sa cible ; une capture n'est prise qu'une fois la fenêtre écartée. **Panne rejouée hors émulateur**, l'écran étant simulé : avec l'ancien outil, la fenêtre apparue à la deuxième lecture fait échouer le script ; avec l'outil réparé, l'appui est fait qu'elle apparaisse à la première, à la deuxième ou à la troisième lecture. **Exécution n° 5 réussie** (commit `302fb40`), même parcours qu'à la n° 3, sur le code publié ; la fenêtre ne s'y est pas montrée dans le journal : sa fermeture en situation réelle n'a donc été vue que par la simulation. **Limites qui restent** : une fenêtre qui surgit entre une lecture et l'appui fait encore perdre cet appui ; `verif-noms` et les lectures uniques de l'outil commun (`ui.texts`, `ui.find`) n'ont pas été touchés. Piège noté dans `outils.md` § 6 bis. | `workflow.md`, `outils.md` |
| 2026-12-02 | **Version 1.14 publiée, puis contrôlée après publication.** *Entrée écrite par Claude (session cloud).* CI, exécution n° 20 (commit `23bfaa8`, partie d'elle-même au push) : tests unitaires, APK optimisé déposé dans `release/` (`82a0734`), **release `v1.14` publiée** avec `SuivieMAT-1.14-arm64-v8a.apk` (21,4 Mo). Relu depuis la session par le lien public : même taille et même SHA-256 (`9b0967ec…`) que le fichier de `release/` et que l'annonce de l'API ; `aapt2` lit `versionCode` 15, `versionName` 1.14, `arm64-v8a`, non debuggable ; `apksigner` montre le même certificat que la 1.13 publiée (`46b93786…`), donc une installation par-dessus. **Mise à jour intégrée vérifiée sur la release réelle** (`verif-mise-a-jour.yml`, exécution n° 5, émulateur Android 14) : une « version 0.1 » se voit proposer la 1.14 (« 20 Mo »), la télécharge, Android l'installe, le pied de l'onglet affiche « SuivieMAT 1.14 » et la recherche à la demande répond. Elle est partie d'un changement de son dossier (son mode d'emploi). **Erreur de cette session, corrigée dans le commit suivant** : ce changement (`34a9c45`) écrivait que le lancement à la main ne marche pas pour un workflow absent de la branche par défaut, sans l'avoir essayé ; l'essai, fait ensuite, dit le contraire — l'API répond 204 et l'exécution part, dès lors que le workflow a déjà tourné une fois. Seul un workflow neuf, que GitHub ne connaît pas encore, répond 404. Les quatre modes d'emploi (`verif-maj/`, `verif-noms/`, `verif-suivi/`, `ocrbench/`) et `outils.md` § 6 bis disent maintenant ce qui a été vérifié ; le bouton *Run workflow* de l'onglet *Actions*, lui, n'a pas été essayé. **Reste à faire par l'utilisateur, sur le Galaxy S25** : les points R1 à R8 de la recette (§ 6 bis) — en tête, installer la 1.14 par la mise à jour proposée et retrouver ses dossiers, percevoir trois articles à la suite, exporter un dossier suivi et ouvrir les deux fichiers. **Miroir Drive** : à refaire au retour sur le PC (impossible depuis une session cloud). | `workflow.md`, `outils.md` |
| 2026-12-02 | **Suivi terminé et vérifié sur émulateur avant publication ; plus de vibration sur une lecture sans effet (décisions 38 et 39, 1.14).** *Entrée écrite par Claude (session cloud).* **Ses trois dernières réponses** : Q12 « Ajouter puis percevoir », Q14 « Les retirer aussi », Q15 « Oui, c'est ça ». Q13 (bandeau gris ou rien sur un refus) a été retirée avant sa réponse : le bandeau de dernière lecture est à durée 0, il n'y avait rien à choisir. Les quinze points sont écrits dans la décision 38, le silence des lectures sans effet dans la décision 39 (`contexte.md` § 5). **Ce qui est construit** : base en version 3, table `movements` en ajout seul, migration 2 → 3 écrite et testée ; l'état du stock n'a pas de table, c'est le nom porté par le numéro, écrit dans la même transaction que sa ligne de journal (`MovementDao.move`) ; le scan du suivi est une troisième destination du même chemin critique (`StockEngine` tranche en mémoire, l'écriture suit) ; écran Suivi, écran Historique, fenêtre du nom, fenêtre « Ajouter ce numéro ? », export en deux fichiers. Architecture : § 4 bis ; formats : § 5. **Décision 39 dans le code** : `ScanFeedback.duplicate()` et `outOfList()` supprimés, il ne reste que `success()` ; `ScanFeedbackSilenceTest` relève la vibration sur le vibreur simulé, avec un test témoin par cas (la même mesure doit voir la vibration d'un scan réussi). Essai fait à la main : un signal remis exprès sur les trois lectures sans effet fait échouer trois tests ; code rétabli. **Vérifications** : **385 tests, 0 échec** (78 de plus qu'en 1.13), `assembleOptimise` sans avertissement ; écrans rendus par Robolectric conformes aux aperçus validés (`docs/previews/suivi/reel-*.png`) ; **émulateur de GitHub** (`verif-suivi.yml`, Android 14) : la 1.13 publiée reçoit un dossier de cinq numéros dont deux nommés, la 1.14 s'installe par-dessus — base en version 3, rien de perdu, « Suivi — 2 perçus » —, puis le parcours est joué en lisant l'écran : stock, nom posé à la main (perception au journal), nom retiré (réintégration), historique le plus récent en haut, choix du mode, fenêtre du nom avec le clavier et « Scanner » éteint tant que le champ est vide, nom rappelé dans l'en-tête avec « Changer », « Annuler » sans nom qui referme l'écran, réintégration sans nom, export en deux fichiers relus ligne à ligne, fenêtre de suppression qui annonce le journal, dossier sans mouvement exporté comme avant. Exécution n° 1 annulée par la suivante (deux pushs coup sur coup) ; **n° 2 en échec à tort** : le script lisait l'état « éteint » sur le texte du bouton, que Compose porte sur son conteneur — script corrigé, pas l'application (piège noté dans `outils.md` § 6 bis) ; **n° 3 réussie** (commit `eb9dcbf`, qui porte le code de la décision 39), huit de ses douze captures relues (fiche avant et après, état du stock, historique, fenêtre du nom, scan en perception, export, suppression). **Façon de faire** : le code poussé avec la balise qui fait sauter la CI, puis le seul dossier de vérification dans un push séparé ; la publication suit, par le commit de cette entrée. **Ce que l'émulateur ne montre pas** : la lecture d'une étiquette (ni caméra utile, ni puce NFC) — un mouvement posé par un scan, l'ajout d'un numéro absent et la tenue des lectures répétées ne sont couverts que par `ScanTrackingViewModelTest`. **Liste de recette créée** (§ 6 bis) : seize points attendent le téléphone, dont huit pour la 1.14 (R1 à R8). **Vus au passage, hors de la demande, non touchés** : sur la fiche d'un dossier, un numéro de 21 caractères sans nom passe sur deux lignes à côté de l'heure (déjà le cas en 1.13, capture de l'émulateur à l'appui) ; et la ligne « Créé le … · NFC/RFID » d'un dossier en mode NFC passe sur deux lignes, ce qui décale le compteur de l'en-tête (en-tête non modifié par cette version). **Document de travail supprimé** : `consignes/plan-suivi.md`. | `contexte.md`, `workflow.md`, `outils.md`, `plan-suivimat.md`, `CLAUDE.md` |
| 2026-12-02 | **Suivi : ses onze réponses, quatre points à confirmer, code commencé.** *Entrée écrite par Claude (session cloud).* Réponses de l'utilisateur : « Q1 A, Q2 A, Q3 A, Q4 B (Avec un onglet de confirmation pour l'ajout comme un ajout classique), Q5 A, Q6 B (Avec la couleur de "reprendre le scan", et reprendre le scan prend la couleurs des autre bouton), Q7 B, Q8 A, Q9 A, Q10 B (Sans "_" pour un espace simple et change "etat" pour "inventaire"), Q11 A », et sur les points proposés sans variante : « ne lecture refusée ne fait que vibrer. A retirer, un refus ne fait rien ». Tout est repris dans `consignes/plan-suivi.md` (décisions, onze tâches, ce qui attend). **Quatre points lui sont reposés**, parce que trois réponses se lisent de deux façons et que son mélange de couleurs change l'allure de la fiche : **Q12** ce que fait « Ajouter » dans la fenêtre de confirmation d'un numéro absent (perçu aussitôt, ou seulement ajouté) ; **Q13** une lecture refusée — bandeau gris seul, ou rien du tout ; **Q14** les vibrations qui existent déjà dans Scanner et Comparer — inchangées, ou retirées aussi ; **Q15** la fiche avec son mélange (`docs/previews/suivi/q15-fiche.png`). Planches `q12`, `q13`, `q15` ajoutées, page « Choix du Suivi » mise à jour à la même adresse. **Le code de tout le reste est commencé** : ce qui dépend de ces quatre réponses attend (tâches T6 et T8 du plan). | `workflow.md`, `plan-suivi.md` |
| 2026-12-02 | **Suivi : perception et réintégration — cadrage ouvert, aucun code.** *Entrée écrite par Claude (session cloud).* Demandé par l'utilisateur, capture de la fiche d'un dossier (1.13) à l'appui : « Ajoute moi un système de perception/réintégration », « indépendant des simple listing de numéro », lancé par un bouton sur la fiche d'un dossier « en plus de pouvoir reprendre un scan » ; « le nom deviens obligatoire, la date est automatique au moment du scan » ; perception : « l'article est attribué à quelqu'un » ; réintégration : « uniquement sur les articles perçu, au scan est remis en stock » ; un « Journal » qui « garde en historique tout mouvement », « récupérable depuis l'export .csv » avec « l'état des comptes », des « nom simple pour les fichiers .csv » ; « un petit bouton pour le visuel de l'historique », « onglet indépendant de celui de l'état du stock » ; « un petit code couleur entre les article en stock et perçu ». **Aperçus avant le code** : dix planches à la taille de son téléphone (`docs/previews/suivi/`, `q1` à `q10`, pages statiques et PNG), dessinées d'après le code des écrans actuels ; chaque texte proposé a été mesuré dans la police de l'application, aucun n'est coupé. **Onze choix lui sont soumis** sur une page privée à cocher (« Choix du Suivi », à retrouver dans la liste des pages publiées ; son adresse n'est pas versionnée), la recommandation en gras : **Q1** noms déjà saisis et Suivi — **une seule chose** (le nom est celui qui a perçu, un nom posé à la main s'écrit au journal) ou deux choses séparées ; **Q2** perception — **le nom d'abord, puis les scans à la chaîne** ou le scan d'abord et le nom à chaque article ; **Q3** article déjà perçu lu en perception — **refusé et signalé** ou transféré ; **Q4** numéro absent du dossier — **ignoré et signalé** ou ajouté puis perçu ; **Q5** lectures avant de compter un mouvement — **3 identiques, 5 en OCR, comme en scan de dossier** ou une seule (la décision 19 interdit d'étendre le consensus sans son accord) ; **Q6** place du bouton — **sous « Reprendre le scan »**, au même endroit avec le compte des perçus, ou en dernier ; **Q7** historique — **deux onglets, Stock et Historique** ou un bouton dans l'en-tête ; **Q8** forme du code couleur — **bande sur le bord de la ligne**, pastille, ou ligne teintée ; **Q9** couleurs — **vert / orange**, vert / rouge, gris / bleu ; **Q10** noms des fichiers — `Dossier_etat.csv` et `Dossier_journal.csv`, ou **les mêmes avec la date du jour** ; **Q11** libellé — **« Suivi »** ou « Suivie ». **Proposé sans variante**, à confirmer avec ses réponses : le journal ne s'efface pas (une erreur se corrige par le mouvement inverse) ; un bip veut toujours dire « pris en compte » (décision 33) ; l'onglet Stock garde l'ordre de Consulter ; supprimer un dossier supprime son journal, et la fenêtre de confirmation le dit ; le choix du mode précède la caméra, comme pour « Reprendre le scan » ; un dossier sans mouvement s'exporte comme aujourd'hui. **Pistes techniques, non engagées** : une table des mouvements en ajout seul (dossier, valeur, sens, nom, date, origine), base en version 3 par une migration écrite et testée ; verdict rendu en mémoire comme `CompareEngine`, écriture sur `viewModelScope` (chemin critique inchangé) ; fichiers `etat` (`valeur;etat;nom;date`) et `journal` (`date;mouvement;valeur;nom`) envoyés ensemble. **Ce n'est pas le registre comptable de `plan-suivimat.md`** (étape S5 : séquence, chaîne de hash) : rien de ce plan n'est modifié. Contrôle « dépôt public » fait avant le commit : noms et numéros des planches inventés, capture de l'utilisateur non versionnée. **Prochaine étape** : ses réponses, puis le plan écrit ici (tâches et critères qu'il peut observer), puis le code ; `versionName` 1.14 à la livraison. | `workflow.md`, `plan-suivimat.md` |
| 2026-12-02 | **Version 1.13 publiée, puis contrôlée après publication.** *Entrée écrite par Claude (session cloud).* CI, exécution n° 19 (commit `8abaf89`, lancée à la main) : tests unitaires, APK optimisé déposé dans `release/` (`b0f9adc`), **release `v1.13` publiée** avec `SuivieMAT-1.13-arm64-v8a.apk` (21,4 Mo). Le push n'avait rien déclenché : le message du commit citait la balise qui fait sauter la CI, pour dire qu'il ne la portait pas (piège noté dans `outils.md` § 6 bis). Relu depuis la session par le lien public : même taille et même SHA-256 (`16d131f6…`) que le fichier de `release/` et que l'annonce de l'API ; `aapt2` lit `versionCode` 14, `versionName` 1.13. **Mise à jour intégrée vérifiée sur la release réelle** (`verif-mise-a-jour.yml`, exécution n° 4, émulateur Android 14) : une « version 0.1 » se voit proposer la 1.13, la télécharge, Android l'installe, le pied de l'onglet affiche « SuivieMAT 1.13 » et la recherche répond « à jour ». L'exécution n° 3 avait échoué sur l'outillage seul, comme la première de `verif-noms` : la fenêtre « Pixel Launcher isn't responding » de l'émulateur masquait l'application ; sa fermeture est passée dans l'outil commun aux deux scripts (`verif-maj/ui.py`). `verif-noms.yml` a été rejouée sur le dernier commit (exécution n° 3) : sa première tentative est morte à la compilation, Gradle n'ayant pas pu télécharger le greffon KSP — panne de dépôt de dépendances, la même révision compilait au même moment dans l'autre workflow ; relancée une fois, elle réussit de bout en bout, réseau de l'émulateur coupé. **Reste à faire par l'utilisateur, sur le Galaxy S25** : installer la 1.13 par la mise à jour proposée, vérifier que son dossier est intact, donner un nom à un numéro au clavier, faire un vrai aller-retour par Excel, regarder le texte des boutons. | `outils.md`, `workflow.md` |
| 2026-12-02 | **Version 1.13 vérifiée de bout en bout sur émulateur, avant sa publication.** *Entrée écrite par Claude (session cloud).* Workflow `verif-noms.yml`, exécution n° 2 : émulateur Android 14 x86_64, APK optimisé (R8), écran réglé comme le téléphone de référence. La **version 1.12 telle que publiée** (APK de sa release) est installée, crée sa base (version 1, `intruder_entries` présente) et reçoit un dossier de trois numéros par `sqlite3` ; la 1.13 s'installe par-dessus : **base en version 2, `intruder_entries` partie, les trois numéros intacts**, chacun avec « Ajouter un nom ». Parcours lu à l'écran : toucher une ligne ouvre « Attribuer un nom », **clavier ouvert d'office** ; un nom tapé se pose ; le nom déjà saisi est proposé en pastille et attribué d'un appui ; champ vidé puis « Valider » le retire ; « Importer des noms » sur un fichier en Windows-1252 choisi dans le sélecteur de fichiers d'Android : résumé « 1 nom à ajouter, 1 nom à remplacer par celui du fichier, 1 numéro absent du dossier : ignoré », puis noms accentués justes sur la fiche et dans Consulter ; fichier exporté relu sur l'émulateur, colonne `nom` remplie ; comparaison lancée depuis le dossier : les numéros seuls, sans les noms. **Défaut de police reproduit sur un Android réel** : la capture de la 1.12 montre le texte des boutons en trait très fin, celle de la 1.13 en demi-gras (`docs/previews/noms/resultat-3-boutons.png`). Captures de l'émulateur placées à côté des aperçus validés (`resultat-1-fiche-et-nom.png`, `resultat-2-import-et-consulter.png`) : conformes ; deux écarts, le texte des boutons et des pastilles en demi-gras (voulu, décision 37) et un nom long coupé avant le prénom composé plutôt qu'au trait d'union. L'exécution n° 1 avait échoué sur l'outillage seul : la fenêtre « Pixel Launcher isn't responding » de l'émulateur masquait l'application, le script la ferme désormais. Façon de vérifier avant de publier : `outils.md` § 6 bis. **Reste non vérifié** : le Galaxy S25 — clavier et sélecteur de fichiers de One UI, fichier réellement passé par Excel, rendu des boutons. | `outils.md`, `workflow.md` |
| 2026-12-02 | **Noms attribués aux numéros, « qui a quoi », et texte des boutons en demi-gras (décisions 36 et 37, 1.13).** *Entrée écrite par Claude (session cloud).* Demandé par l'utilisateur sur capture de la fiche d'un dossier. **Aperçus avant le code** : cinq planches à la taille de son téléphone (`docs/previews/noms/`, pages statiques et PNG), l'écran actuel reconstruit d'après le code puis contrôlé contre sa capture ; cinq choix, tous tranchés par lui en A. La capture a servi d'étalon : son écran fait **384 dp de large, police à 115 %**, thème sombre (`outils.md` § 1 bis) — un numéro de 21 caractères ne tenait pas à côté de l'heure dans la première version de la variante A, vue et corrigée avant de lui être montrée. **Données** : `scan_items.assignedName`, base en version 2, migration écrite à la main (`MIGRATION_1_2`), `intruder_entries` retirée (décision 15) ; `ScanListDatabase.open` devient le seul chemin d'ouverture. **Domaine** (`domain/names`, pur) : `AssignedName` (mise en forme, 60 caractères), `NameImport` (rapprochement et plan d'import), `NameSuggestions` (noms proposés). **Fichiers** (`data/csv`) : `CsvText` (encodage d'Excel, classeur reconnu et refusé), `NameCsv` (colonnes par en-tête) ; `ScanCsvBuilder` exporte `valeur;nom;mode;symbologie;date_scan`. **Interface** : `AssignedNames.kt` (invitation « Ajouter un nom », fenêtre « Attribuer un nom », résumé d'import), lignes de la fiche et de Consulter, bouton « Importer des noms », `NameImportViewModel`. **Défaut de police** (décision 37) : sur le téléphone, le demi-gras de Source Sans 3 sortait en trait très fin. Cause lue dans le code de Compose (ui-text 1.7.2) et d'Android 14, puis **reproduite par un test** (`FontWeightsTest`, échec sur l'ancien chargeur : demi-gras mesuré plus étroit que le normal) ; correctif : un chargeur de polices propre à l'application (`VariableFontLoader`), détail dans `outils.md` § 4. **Outillage** : Robolectric entre dans les tests unitaires (`outils.md` § 6 quater) — test de migration (`DatabaseMigrationTest`, qui rejette une migration faussée exprès), import de bout en bout (`NameImportViewModelTest`), rendu des écrans en PNG (`capture/FolderCapturesTest`, écrans conformes aux aperçus validés). Trouvé par ce rendu avant toute livraison : la fenêtre du nom plantait à l'ouverture (focus demandé avant que le champ existe), corrigé. Nouveau dossier `verif-noms/` et son workflow, pour la mise à jour par-dessus la 1.12 et le parcours complet sur émulateur. `versionName` 1.13 (`versionCode` 14). **307 tests, 0 échec** (68 nouveaux), aucun avertissement. Contrôle « dépôt public » fait avant le commit : noms et numéros des aperçus et des tests inventés, capture de l'utilisateur non versionnée. **Non vérifié sur téléphone** : la saisie au clavier de One UI, le sélecteur de fichiers de Samsung, un fichier réellement passé par Excel, le rendu des boutons en demi-gras. **Limites connues** : un tableur abîme sans retour possible un numéro de plus de 15 chiffres ou qui ressemble à une date (il est alors signalé absent) ; l'import de référence de Comparer reste en UTF-8 seul (C2). | `contexte.md`, `outils.md`, `workflow.md`, `plan-suivimat.md`, `CLAUDE.md` |
| 2026-11-09 | **Moteur OCR : comparé à un moteur en Rust sur émulateur, conservé (décision 35).** Demandé par l'utilisateur (« serait-il plus performant en Rust ? »). La reconnaissance est déjà native (ML Kit, C++) ; seul le tri du texte est en Kotlin. Nouveau dossier `ocrbench/`, hors de l'application : générateur de 32 étiquettes dessinées à valeur connue (Python, polices du dépôt, quatre niveaux de difficulté, trois résolutions), bibliothèque Rust (`postprocess.rs`, portage ligne à ligne de `RegexRuleEngine.extract`, `ScanConsensus` et `ScanDebouncer`, 8 tests ; `engine.rs`, moteur `ocrs` 0.14), pont JNI, test instrumenté `OcrBenchmark` branché sur `:app` par un script d'initialisation Gradle. Pas d'émulateur en session cloud (pas de KVM) : **le banc tourne sur un émulateur accéléré de GitHub Actions** (workflow `ocr-bench.yml`), premier usage d'un émulateur depuis une session cloud. Quatre exécutions : Pillow sans paquet pour Python 3.14 ; sources du banc absentes de l'APK de test (`kotlin.srcDir` ignoré depuis un script d'initialisation, corrigé par `java.srcDir`) ; premier passage complet, **trompeur** (ML Kit mesuré en premier sur un émulateur encore chargé paraissait plus lent) ; passage équitable, moteurs alternés sur chaque image après retour au calme. **Résultat** : ML Kit 355 ms par image contre 589 ms pour `ocrs` (plus lent sur les 32 images, médiane ×1,64), 25 contre 26 lectures justes, 0 contre 1 lecture fausse, 12 contre 18 Mo ; traitement Kotlin 18,9 µs contre 1,41 µs en Rust par JNI, soit 0,005 % du temps d'une image ; 720p meilleur compromis que 540p et 1080p. **Rien n'est changé dans l'application.** Trouvé en chemin : le seuil de détection d'origine d'`ocrs` (0,2) tombe sur le niveau du fond avec les modèles publiés et ne lit rien — confirmé avec ONNX Runtime — relevé à 0,5 en sa faveur. Limites : émulateur x86_64, étiquettes dessinées. | `contexte.md`, `outils.md`, `workflow.md`, `CLAUDE.md` |
| 2026-11-09 | **Mise à jour intégrée par les releases GitHub (décision 34, 1.12).** Demandé par l'utilisateur. **CI** : `build-debug-apk.yml` publie, après le dépôt dans `release/`, une release `v<versionName>` portant `SuivieMAT-<version>-arm64-v8a.apk` (version lue dans l'APK par `aapt2`, texte tiré de `.github/release-notes.md`) ; une version déjà publiée n'est pas remplacée (avertissement), et seule la branche de travail publie. **Application** : `domain/update` (pur) — `AppVersion` compare les versions numériquement (`1.10` > `1.9`), `ReleaseParser` lit la réponse de `releases/latest` et écarte tout APK hors de la page de releases du dépôt, `UpdateResolver` décide s'il y a lieu de proposer et quel APK prendre selon l'architecture, `UpdatePolicy` fixe la cadence (six heures) ; `update/UpdateRepository` interroge GitHub et télécharge par `HttpURLConnection` (aucune dépendance ajoutée à l'APK), contrôle la taille, l'empreinte SHA-256 annoncée, puis l'identifiant, le `versionCode` et la signature de l'APK reçu, et prépare l'intention d'installation (`FileProvider`, nouveau chemin `cache/updates/`) ; `ui/update` porte la fenêtre (`UpdateHost`, à la racine de la navigation, muette hors des trois onglets) et le pied de l'onglet Nouveau scan (`AppVersionFooter` : version installée, « Rechercher une mise à jour »). Fenêtres sans animation (décision 32). Manifeste : `INTERNET` et `REQUEST_INSTALL_PACKAGES`. **Constat** : l'APK 1.11 déclarait déjà `INTERNET` et `ACCESS_NETWORK_STATE`, apportées par ML Kit — les consignes disaient le contraire (`outils.md` § 5, `plan-suivimat.md` C8). **31 tests ajoutés** (`AppVersionTest`, `ReleaseParserTest`, `UpdateResolverTest`) ; `org.json:json` en dépendance de test seulement. Outillage de vérification sur émulateur : `verif-maj/`. `versionName` 1.12 (`versionCode` 13). **237 tests, 0 échec**, aucun avertissement, APK debug et optimisé compilés. **Vérifié de bout en bout le jour même** : la CI a publié la release `v1.12` (exécution n° 18), puis le workflow `verif-mise-a-jour.yml` (exécution n° 2, émulateur Android 14) a installé une « version 0.1 » de l'application compilée en optimisé (R8) et déroulé le parcours en lisant l'écran — fenêtre « Mise à jour disponible » au lancement (« La version 1.12 est disponible (20 Mo). Tu utilises la 0.1. »), « Plus tard », pied de l'onglet, recherche à la demande, téléchargement (fenêtre relevée à 68 %), confirmation d'Android (« Do you want to update this app? »), version installée **1.12**, puis « SuivieMAT est à jour (version 1.12). ». La première exécution avait échoué sur l'outillage seul (le faux numéro de version n'était pas appliqué). La réponse réelle de GitHub est versionnée comme jeu d'essai (`app/src/test/resources/github-release-latest.json`, 2 tests de plus : **239 tests**). **Non vérifié** : le Galaxy S25 et l'habillage One UI de l'installateur, l'écran d'autorisation « installer des applications inconnues » (accordée d'avance sur l'émulateur), une coupure réseau en cours de téléchargement. | `contexte.md`, `outils.md`, `workflow.md`, `plan-suivimat.md`, `CLAUDE.md` |
| 2026-11-09 | **Le son est réservé aux scans réussis (décision 33).** Demandé par l'utilisateur. `ScanFeedback.duplicate()` et `outOfList()` ne jouent plus de son : seul `success()` garde son bip (valeur enregistrée, référence passée au vert). Les trois vibrations sont conservées, avec leurs signatures distinctes, ainsi que les bandeaux — choix du développeur, signalé à l'utilisateur. Aucun test ne couvre `ScanFeedback` (classe Android, son et vibration) : à l'oreille sur le téléphone. | `contexte.md`, `workflow.md`, `CLAUDE.md` |
| 2026-11-09 | **Dépôt public : consignes nettoyées.** Demandé par l'utilisateur. L'adresse de l'identité git n'est plus citée (`outils.md`) et les chemins du poste s'écrivent `C:\Users\<utilisateur>\…` (`CLAUDE.md`, `outils.md`). Règle pour ce dépôt public : ni adresse e-mail, ni nom d'utilisateur du poste dans un fichier ou un message de commit ; les commits portent une identité `noreply`. Aucun changement de code, aucun nouvel APK. | `outils.md`, `workflow.md`, `CLAUDE.md` |
| 2026-10-28 | **Interface instantanée (décision 32).** Demandé par l'utilisateur. `ScanListNavHost` : `EnterTransition.None` / `ExitTransition.None` (le fondu par défaut de 700 ms disparaît, retour compris). `ScanScreens` : bandeau affiché par un simple `if` au lieu d'`AnimatedVisibility` ; tiroir déplié / replié dans un contexte `MotionDurationScale` à 0 (`InstantMotion`). `FormulaSheetParts` : `sheetCloser` remplacé par `InstantModalSheet`, une `ModalBottomSheet` dont l'état naît `Expanded` et dont la fenêtre de dialogue reçoit `setWindowAnimations(0)` ; les quatre feuilles (formule, formules enregistrées, aide, Regex Auto) l'utilisent et se ferment par appel direct à `onDismiss`. `themes.xml` : `android:windowAnimationStyle` à `@null`. Vérifié sur l'AVD (display 2) par captures 100 à 200 ms après l'appui : onglets, écran de scan, tiroir et feuille de formule déjà à leur état final, sans mélange ni transparence (avant : feuille encore en fondu à 250 ms). Build et tests unitaires verts, aucun avertissement. Non vérifié sur le S25. | `contexte.md` |
| 2026-10-28 | **Performance : APK de test optimisé (1.10).** Mesure sur l'AVD `SuivieMAT_Test` (démarrage à froid, `dumpsys gfxinfo` sur un parcours d'usage, puis avec 205 dossiers, 2 000 captures et une comparaison de 1 500 lignes injectés) : le code de l'application tient la charge (listes ≤ 5 % d'images en retard, même en debug) ; le frein est l'APK **debuggable**. Nouveau type de build `optimise` (R8 + suppression des ressources, non debuggable, même `applicationId` et même clé de debug, donc installable par-dessus sans perte de données) : démarrage 1,8 s → 0,4 s, frames « Slow UI thread » divisées par 3. **La CI dépose désormais cet APK** dans `release/SuivieMAT-debug.apk` (nom inchangé pour garder le lien). Vérifié écran par écran en optimisé, sans plantage ni règle R8 supplémentaire. Écran de scan : l'avancement du consensus est lu au dessin du réticule (plus de recomposition de tout l'écran à chaque lecture), filtres rouge / vert mémorisés — gain non mesurable sur émulateur, qui ne lit aucun code. Pipeline de scan inchangé : le débit d'analyse (~10 images/s sur émulateur) ne dépend pas de la charge de l'UI. À noter : les écouteurs ML Kit tournent en fait sur le thread principal, et non sur le thread d'analyse comme le disent les commentaires — laissé tel quel, faute de gain mesuré. `versionName` 1.10 (`versionCode` 11). 206 tests, 0 échec. **Non vérifié sur téléphone.** | `outils.md`, `workflow.md`, `plan-suivimat.md`, `CLAUDE.md` |
| 2026-10-28 | **Chemins locaux et `main`.** Le même défaut d'ouverture a été trouvé en parallèle sur émulateur (session locale). Le correctif ci-dessous (`new-scan`) a été retenu. En plus : `CLAUDE.md` et `outils.md` pointaient vers `Desktop\Claude Code\ScanList`, qui contient l'application ScanList indépendante ; ils pointent maintenant vers `Desktop\Claude Code\SuivieMat\repo`, et le miroir Drive part de `SuivieMat`. `main`, restée à l'état ScanList du 2026-09-22, intègre désormais cette branche. Les autres points du rapport de test du 2026-10-27 (casse en Comparer, consensus, double retour, suppression sans annulation, etc.) attendent une décision. | `workflow.md`, `outils.md`, `CLAUDE.md` |
| 2026-10-28 | **Correctif 1.9 : l'application s'ouvrait sur un scan Code 2D sans retour possible.** Signalé par l'utilisateur sur le S25, capture à l'appui (« Nouveau dossier · Code 2D », aucune navigation, même après effacement des données). Cause, vérifiée dans le bytecode de Navigation 2.8.2 : `NavGraph.findNode(route)` retient le **premier** écran dont la route est égale *ou dont le modèle correspond* ; la route d'ouverture `scan/new` (étape 2, décision 28) correspondait au modèle `scan/{mode}?…` de l'écran de scan, ouvert alors avec `mode = "new"`, inconnu, donc repli sur Code 2D. Premier écran de la pile : ni flèche de retour utile, ni barre du bas. Présent depuis l'APK 1.2. Correctif : `Routes.NEW_SCAN_MODE` = `new-scan` ; nouveau `RoutesTest` (2 tests) qui interdit qu'une route en avale une autre — vérifié en échec avec l'ancienne valeur. **Polices** : la capture montrait aussi tous les titres en trait fin. Les fichiers Source Sans 3 et Source Code Pro sont variables ; `Font(res, weight)` ne réglait pas l'axe `wght` et Android dessinait l'instance par défaut (ExtraLight). Chaque graisse passe désormais par `FontVariation.Settings(FontVariation.weight(...))` (API marquée expérimentale en Compose 1.7, `@OptIn`). Aucun émulateur ne tournant en session cloud, ces deux défauts n'avaient été vus sur aucun écran réel avant ce retour. `versionName` 1.9 (`versionCode` 10). **206 tests, 0 échec**, aucun avertissement. | `workflow.md`, `outils.md`, `CLAUDE.md` |
| 2026-10-27 | **Phase 9 : finitions.** Revue des six points du tableau ; trois étaient déjà en place et le restent : **torche** (bouton de l'en-tête de l'écran de scan, masqué en NFC, réappliquée à chaque réouverture de la caméra), **écran allumé** (`FLAG_KEEP_SCREEN_ON` posé par l'écran de scan seul), **gestion mémoire** côté caméra (`STRATEGY_KEEP_ONLY_LATEST`, chaque `ImageProxy` refermé, clients ML Kit fermés dans `onCleared`, caméra déliée à la sortie, exports de plus de 24 h purgés du cache, lecteur NFC armé et désarmé sur `ON_RESUME` / `ON_PAUSE`). Corrigé : **énergie** — en OCR, la reconnaissance de texte tournait sur chaque image même capture désarmée, pour un résultat aussitôt jeté (plus d'aperçu depuis la décision 26) ; `OcrAnalyzer` reçoit `isActive` et referme l'image sans la lire tant que la capture n'est pas armée (moins de chauffe pendant la saisie de la formule ou les déplacements). **Permissions** — après deux refus, Android n'affiche plus sa boîte et « Autoriser la caméra » ne faisait rien : `CameraPermissionGate` détecte ce cas (`shouldShowRequestPermissionRationale` faux après un refus) et propose « Ouvrir les réglages » (fiche de l'application) ; la permission est relue au retour (`LifecycleResumeEffect`), sans quoi l'écran restait bloqué ; pictogramme teinté de la couleur du texte, lisible sur le noir de la caméra. **Rotation** — l'écran reste verrouillé en portrait, mais l'analyse suit désormais la position physique du téléphone (`OrientationEventListener` → `ImageAnalysis.targetRotation`, seuils à 45° de CameraX, extraits dans `scanner/AnalysisRotation.kt`, **5 tests**) : une étiquette lue téléphone couché arrive à l'OCR dans le sens de lecture. **Icône** — le logo fourni par l'utilisateur est inchangé ; son calque `monochrome` (icônes à thème d'Android 13+, One UI) réutilisait l'image couleur, que le lanceur réduit à une silhouette pleine : nouveau `drawable-nodpi/ic_launcher_monochrome.png`, les traits sombres du logo en opaque et les aplats clairs en transparent (dessin au trait). `versionName` 1.8 (`versionCode` 9). **204 tests, 0 échec**, aucun avertissement. **Non vérifié sur téléphone** : rotation à l'OCR, retour des réglages, icône à thème. | `outils.md`, `workflow.md`, `CLAUDE.md` |
| 2026-10-27 | **Refonte de l'interface, étape 7 (dernière) : fenêtres de formules « on coche, puis un bouton » (décision 31).** Cinq présentations sur le canevas (page « 7 · Export et formules ») ; l'utilisateur retient **A pour l'export** (écran et préférences inchangés) et **C pour les formules**. Nouveau fichier `ui/scan/FormulaSheetParts.kt` : `SheetHeader` (titre et croix de fermeture en haut), `SheetActionBar` (bouton fixe au bas de la feuille), `ChoiceList` (carte, groupe sélectionnable pour le lecteur d'écran), `ChoiceRow` (ligne entière cochable, fond teinté une fois cochée), `sheetCloser` (fermeture animée). `RegexGeneratorSheet` : mode d'emploi masqué dès la première frappe, propositions à cocher (la plus stricte d'office, remise en tête à chaque nouvelle saisie), explication et exemple vert / rouge sous la seule proposition cochée, « Utiliser cette formule » en bas. `RegexLibrarySheet` : formule active cochée d'office et repérée « Active » (liseré), « Appliquer » grisé tant que la formule cochée est celle en service, suppression dans le menu ⋮ de la ligne (`RuleMenu`), « Enregistrer la formule actuelle » ouvre `SaveRuleDialog` (formule rappelée, nom) ; aide ouverte par l'icône « ? » de l'en-tête. `RegexHelpSheet` : même en-tête, plus de « Fermer » en bas ; `RegexHelpButton` supprimé. **Défaut corrigé** : l'objet et le message par défaut de l'export portaient encore l'ancien nom (« Export ScanList », « Liste exportee depuis ScanList. », sans accent) ; ils viennent désormais de `strings.xml` (`export_default_subject` / `_body` : « Export SuivieMAT », « Liste exportée depuis SuivieMAT. »), et `SettingsDataStore` traite l'ancien défaut enregistré tel quel comme absent. `versionName` 1.7 (`versionCode` 8). **199 tests, 0 échec**, aucun avertissement. Dépôt passé en **public** le 2026-10-27 : le push relance la CI, qui compile et dépose l'APK dans `release/`. **Non vérifié sur téléphone.** | `contexte.md`, `outils.md`, `workflow.md`, `CLAUDE.md` |
| 2026-10-27 | **Refonte de l'interface, étape 6 : onglet Comparer par date, avec l'avancement des comparaisons (décision 30).** Cinq présentations sur le canevas (page « 6 · Comparer »), puis cinq mélanges de B et C à la demande de l'utilisateur (page « 6 bis ») ; **G retenue**. Constat en préparant les maquettes : une session quittée ne se rouvrait plus (`observeSessions` n'était lu nulle part). Nouvelle requête `ComparisonDao.observeSessionProgress` : une ligne par session, comptes et dernière validation calculés en SQL (`LEFT JOIN` + `GROUP BY`, vérifiée sur une base SQLite d'essai), relue à chaque validation. Nouvelle classe pure `domain/compare/CompareOverview.kt` (`SessionProgress`, `CompareEntry`) : fusionne dossiers et sessions en une liste par date ; un dossier porte sa **dernière** session et remonte à la date de sa dernière validation ; un import `.csv`, ou la session d'un dossier supprimé depuis, devient une ligne à part. **9 tests** (`CompareOverviewTest`). Onglet (`CompareHomeScreen` + `CompareHomeViewModel`, qui remplacent `CompareSourceScreen` et la route `COMPARE_PICK_FOLDER`) : « Importer un fichier .csv », puis les périodes de `FolderTimeline` ; sous une ligne comparée, `SessionProgressStrip` (reste à valider ou « Complète », compte, « Reprendre » / « Ouvrir », barre) ; un appui sur un dossier déjà comparé ouvre « Comparaison déjà commencée » (Reprendre / Nouvelle comparaison). Lignes partagées avec l'onglet Dossiers dans `ui/common/TimelineRows.kt` (`TimelineRow`, `momentLabel`, `FolderPeriod.label`). Session (`CompareSessionScreen`) : `CompareProgressHeader` (reste à valider en grand, barre) dans l'en-tête, sélecteur « À valider / Validés » teint de la couleur des lignes qu'il montre, `compareRows` (lignes d'un seul état), « Lancer le scan » dans le nouvel emplacement `bottomBar` de `ScanListScaffold` (les messages s'affichent au-dessus) ; Enregistrer et Exporter en icônes d'en-tête, « Supprimer la comparaison » au menu (`CompareRepository.deleteSession`, les dossiers ne sont pas touchés). Barres d'avancement sans point ni espace de fin (`gapSize = 0`, `drawStopIndicator` vide). Chaînes `compare_source*` retirées. `versionName` 1.6 (`versionCode` 7). **199 tests, 0 échec**, aucun avertissement ; APK déposé dans `release/`. **Non vérifié sur téléphone.** | `contexte.md`, `outils.md`, `workflow.md`, `CLAUDE.md` |
| 2026-10-27 | **Refonte de l'interface, étape 5 : dossiers rangés par date, fiche centrée sur « Reprendre le scan ».** Cinq organisations présentées sur le canevas (page « 5 · Dossiers », liste et fiche) ; **B retenue** par l'utilisateur. Nouvelle classe pure `domain/folders/FolderTimeline.kt` : `periodOf` range un dossier selon sa dernière activité (`updatedAt`, mis à jour à chaque capture) en **Aujourd'hui / Cette semaine / Plus ancien** — semaine **du lundi**, comme au calendrier français, et non fenêtre glissante qui rangerait le jeudi précédent dans « Cette semaine » le lundi matin ; date future (horloge recalée) gardée en tête ; jour jugé dans le fuseau du téléphone. `momentOf` dit le moment de la façon la plus courte : heure, « hier », jour de la semaine, date, date avec année. `group` conserve l'ordre de la base dans chaque période et omet les périodes vides. **10 tests** (`FolderTimelineTest`). `FolderListScreen` : intitulé de période, puis lignes compactes formant une carte par période (pictogramme du mode — ou de la comparaison —, nom, « mode · moment », nombre d'éléments à droite, annoncé « 47 éléments » au lecteur d'écran). Pictogrammes par mode dans `ui/common/ScanModeIcons.kt`, dont un code-barres dessiné (Material Icons n'en a pas). Fiche (`FolderActionsScreen`) : « Reprendre le scan » en bouton principal, « Consulter » et « Exporter en .csv » côte à côte, puis les cinq dernières valeurs et « Tout voir » (vers Consulter) ; les trois entrées de la spécification restent, seule leur présentation change. Chaînes `folder_action_*_desc`, `folder_item_count`, `folder_kind_comparison` retirées. `versionName` 1.5 (`versionCode` 6). **190 tests, 0 échec**, aucun avertissement ; APK déposé dans `release/`. **Non vérifié sur téléphone.** | `outils.md`, `workflow.md`, `CLAUDE.md` |
| 2026-10-27 | **Refonte de l'interface, étape 4 : écran de scan à caméra pleine hauteur et tiroir (décision 29).** Cinq dispositions présentées sur le canevas (page « 4 · Écran de scan », chacune en Code 2D et en OCR) ; **B retenue** par l'utilisateur. `ScanScreen` : la `Column` caméra / panneau / liste devient un `BottomSheetScaffold` ; la caméra (ou la surface NFC) occupe toute la hauteur jusqu'au bord du tiroir replié, qui montre sa poignée, un en-tête et les deux dernières lignes (`DRAWER_PEEK` 208 dp + barre système) et descend sous la barre de navigation système. L'en-tête du tiroir le déplie ou le replie **d'un appui** (« Tout voir » / « Replier ») : le glisser n'est pas le seul geste, on scanne parfois ganté. Tiroir jamais plus court que sa hauteur repliée (sinon le fond noir apparaît dessous), message « Vise une étiquette… » quand il est vide ; en comparaison, il porte la liste de référence rouge / verte. `OcrControlPanel` et `BarcodeFilterPanel` remplacés par trois pièces (`OcrPanel.kt`) : `PatternPill`, pastille translucide en haut de l'image (formule, « aucun filtre », ou « invalide ») ; `PatternEditorSheet`, feuille d'édition ouverte d'un appui sur la pastille, qui garde le champ, les trois outils dessous (décision 26) et le groupe capturé, clavier ouvert d'office seulement si la formule est vide ; `CaptureToggleButton`, bouton flottant au bas de l'image en OCR, qui ouvre l'édition au lieu de rester grisé tant que la formule n'est pas valide (un bouton grisé ne se lit pas sur l'image sombre). Commandes sur l'image en couleurs fixes (fond sombre translucide, texte clair), quel que soit le thème. Le bandeau de dernière lecture reste à durée 0, comme décidé. `versionName` 1.4 (`versionCode` 5). 180 tests, 0 échec, aucun avertissement ; APK déposé dans `release/`. **Non vérifié sur téléphone** : position du réticule, geste du tiroir, clavier dans la feuille, thème sombre. | `contexte.md`, `outils.md`, `workflow.md`, `CLAUDE.md` |
| 2026-10-27 | **Refonte de l'interface, étape 3 : choix du mode par échantillon d'étiquette.** Cinq présentations du sélecteur de mode sur le canevas (page « 3 · Choix du mode ») ; **E retenue** par l'utilisateur. `ScanModePicker` quitte `Components.kt` pour `ui/common/ScanModePicker.kt` : chaque carte montre, dans une vignette de 96 × 72 dp, un petit dessin de ce que le mode lit — numéro imprimé (OCR), QR Code stylisé sur 25 modules (Code 2D), une rangée de barres (Code-barres), tag sans contact avec antenne et puce (NFC/RFID) — dessinés en `Canvas`, en blanc et encre fixes (une étiquette reste blanche en thème sombre). Le choix explicite du mode, exigence anti-erreur, est inchangé : le dessin le rend seulement plus sûr. Descriptions réécrites en « ce que l'on voit » (`mode_*_desc`) ; pour le Code 2D, « un carré à motif (QR Code, Data Matrix, Aztec) ou un PDF417 », et non « un code en plusieurs étages » qu'utilisait la maquette : c'est le mot de l'utilisateur pour les codes empilés que l'application **ne sait pas** lire (décision 21). Sous-titre de Nouveau scan : « Quelle étiquette lis-tu ? ». Les mêmes cartes servent à Reprendre le scan (dernier mode teint en bleu, vignette éclaircie) et à Lancer le scan d'une comparaison. `versionName` 1.3 (`versionCode` 4). 180 tests, 0 échec, aucun avertissement ; APK déposé dans `release/`. **Non vérifié sur téléphone** : netteté des dessins, thème sombre. | `outils.md`, `workflow.md`, `CLAUDE.md` |
| 2026-10-27 | **Refonte de l'interface, étape 2 : barre de navigation (décision 28).** Cinq organisations du menu principal présentées sur le canevas (page « 2 · Menu principal ») ; **E retenue** par l'utilisateur, qui modifie la hiérarchie imposée (§ 4 de `contexte.md`, note ajoutée). `MainMenuScreen` et la route `MENU` supprimés. Nouveau fichier `ui/navigation/MainNavigationBar.kt` : `TopLevelDestination` (Dossiers · Comparer · Nouveau scan, route, libellé, icône) et la `NavigationBar` Material aux couleurs du style (indicateur `primaryContainer`). `ScanListNavHost` : une `Column` avec le graphe (extrait dans `ScanListGraph`, inchangé) et la barre, **affichée sur les trois écrans racines seulement** ; démarrage sur `NEW_SCAN_MODE` ; navigation entre onglets standard (`popUpTo` du départ avec `saveState`, `launchSingleTop`, `restoreState`) ; quand la barre est là, `consumeWindowInsets(navigationBars)` évite que l'écran compte une seconde fois la barre système. Écrans racines sans flèche de retour, donc titre en grand : `NewScanModeScreen` et `CompareSourceScreen` perdent `onBack` ; `FolderListScreen` le rend optionnel et reçoit un sous-titre (racine : « Consulter, exporter ou reprendre un scan » ; choix de la liste de référence : « Utiliser une liste déjà scannée »). Chaînes `menu_title`, `menu_compare_subtitle`, `menu_new_scan_subtitle` retirées. `versionName` 1.2 (`versionCode` 3). 180 tests, 0 échec, aucun avertissement ; APK déposé dans `release/`. **Non vérifié sur téléphone** : retour système depuis un onglet, barre masquée sur l'écran de scan. | `contexte.md`, `outils.md`, `workflow.md`, `CLAUDE.md` |
| 2026-10-26 | **Refonte de l'interface, étape 1 : style « Bleu de travail » (décision 27).** Demandé par l'utilisateur : revoir toute l'interface avec les guides *impeccable* (`github.com/pbakaus/impeccable`, références `android.md`, `craft-floor.md`, mode « Operate »), style uniforme, cinq variantes à chaque changement, choix par notification. Cinq directions présentées sur un canevas de maquettes (menu, scan Code 2D, comparaison) ; **C retenue**. `Theme.kt` réécrit : palettes claire et sombre, `ShellColors` (bleu de l'en-tête, hors du schéma Material car il reste foncé en thème nuit), `CompareColors.progress` (vert franc de la barre posée sur le bleu), échelle typographique agrandie (`bodySmall` 12 → 14 sp), formes 14/16/20 dp, polices variables **embarquées** `res/font/source_sans_3.ttf` et `source_code_pro.ttf` (licence OFL dans `assets/licences/`, +0,85 Mo). `ScanListScaffold` remplace la `TopAppBar` par un en-tête bleu maison : ligne d'icônes, grand titre, sous-titre, emplacement `headerTrailing` (compteur) et `headerBottom` (compteurs de comparaison) ; barre d'état toujours en icônes claires. Nouveaux composants communs `HeaderCounter`, `PrimaryButton`, `SecondaryButton`, `SectionTitle` ; `MenuCard` gagne `emphasized` (carte teinte du bleu), qui remplace la puce « • » du dernier mode utilisé. Compteurs déplacés dans l'en-tête : captures (scan de dossier), éléments (fiche, détail et reprise d'un dossier), avancement (session et scan de comparaison) ; `CaptureHeader` supprimé. Titres d'écran et consignes (« Choisir le mode de scan », source de la liste…) passés en sous-titre de l'en-tête. Toutes les chasses fixes passent par `ValueFontFamily`. Chaînes : `scan_capture_label` et `folder_item_label` (pluriels), `scan_new_folder_title`, `scan_subtitle_new_folder`, `folder_header_details` ajoutées ; `scan_title`, `scan_captured`, `scan_new_folder`, `folder_created_at`, `folder_last_mode`, `wip_notice` (et `PhaseNotice`, inutilisé) retirées. `versionName` 1.0 → **1.1** (`versionCode` 2). 180 tests, 0 échec, aucun avertissement ; APK compilé en session cloud et déposé dans `release/`. **Écrans non vérifiés sur émulateur ni sur téléphone** (session cloud sans KVM) : à contrôler sur le Galaxy S25, en particulier la hauteur de l'en-tête sur l'écran de scan et le libellé « Regex Auto » (passé en `labelMedium` pour ne pas être tronqué). | `contexte.md`, `outils.md`, `workflow.md`, `CLAUDE.md` |
| 2026-10-26 | **Panneau de formule épuré (décision 26).** Demandé par l'utilisateur sur capture d'écran. `OcrControlPanel` : retrait de l'aperçu en direct, des correspondances et du texte lu ; le champ prend toute la largeur. Nouvelle rangée privée `RegexToolsRow` sous le champ, partagée avec `BarcodeFilterPanel` : trois `FilledTonalButton` de poids égal, icône + libellé (« Info », « Regex Auto », « Enregistré »), marges internes réduites à 4 dp pour que « Regex Auto » tienne sur un S25 (environ 112 dp par bouton). L'ancien bouton rond « ? » ne subsiste que dans l'en-tête de la bibliothèque ; `RegexGeneratorButton` (icône seule) supprimé. `ScanViewModel` : `OcrPreview` et son `StateFlow` supprimés, `onTextRecognized` sort immédiatement tant que la capture est désarmée. `ScanScreens` : le panneau OCR n'a plus de poids (40 % auparavant), il prend la hauteur de son contenu ; caméra et liste reprennent les poids du mode code-barres. Six chaînes devenues inutiles retirées. 180 tests, 0 échec, aucun avertissement. **Écran non vérifié sur émulateur** (session cloud sans KVM). | `contexte.md`, `workflow.md` |
| 2026-10-26 | **Générateur de formules regex à partir d'exemples, sans IA (décision 25).** Demandé par l'utilisateur, après étude d'une IA locale écartée (S25 absent de la liste Gemini Nano, modèle embarqué de plusieurs centaines de Mo et peu fiable sur les regex). Nouvelle classe pure `domain/regex/RegexSuggester.kt` : découpage de l'exemple en blocs (chiffres, majuscules, minuscules, caractères fixes), fusion de plusieurs exemples (longueurs en plage, casse mélangée → `[A-Za-z]`, structures différentes → `Incompatible`), puis cinq variantes dans l'ordre : `STRICT` (`\b\d[A-Z]{2}\d{3}\b` pour `1GH546`), `ANY_CASE`, `SEPARATORS` (`[ -]?` entre les blocs, plus tout séparateur `/ . _` vu dans l'exemple), `FIXED_PREFIX` (tout fixe sauf le dernier bloc, seulement si commun à tous les exemples), `FLEXIBLE` (`+`). `\b` posé uniquement du côté où le format commence ou finit par un chiffre ou une lettre (`\b#` ne reconnaîtrait plus `#123`). Garde-fous : toute proposition qui ne reconnaît pas chaque exemple est écartée, les doublons aussi, et les valeurs d'illustration (« Accepte aussi » / « Refuse ») ne sont montrées que si le moteur confirme ce qu'elles illustrent. Aucun texte dans le moteur : titres, commentaires et description du format (pluriels) sont dans `strings.xml`. Interface : `ui/scan/RegexGeneratorSheet.kt`, ouvert par un bouton (icône baguette) à côté du champ de formule dans `OcrControlPanel` et `BarcodeFilterPanel` ; un appui sur une proposition appelle `setPattern`, comme une saisie manuelle. 27 tests (`RegexSuggesterTest`), 180 au total, 0 échec, aucun avertissement. **Écran non vérifié sur émulateur** : session cloud sans KVM — à contrôler sur le Galaxy S25. | `contexte.md`, `outils.md`, `workflow.md` |
| 2026-10-10 | **Nettoyage automatique du stockage GitHub Actions.** Demandé par l'utilisateur, le compte JRRocks ayant atteint 100 % de ses 0,5 Go de stockage Actions (quota commun à tous ses dépôts, facturé à l'heure). Nouveau workflow `nettoyage-actions.yml` (purge des artefacts plus vieux que N heures, run en cours épargné), appelé après chaque compilation et planifié chaque nuit — la planification ne s'active qu'une fois le fichier sur `main`. L'APK n'est plus publié en artefact quand il est déposé dans `release/` (doublon de ~40 Mo par run pendant 7 jours), rétention des artefacts restants ramenée à 1 jour. Ce dépôt ne portait aucun artefact ce jour-là : le quota est consommé par d'autres dépôts du compte. Script vérifié en local contre un `gh` simulé, workflows validés par `actionlint`. Aucun code de l'application modifié. | `outils.md`, `workflow.md` |
| 2026-09-25 | **SuivieMAT devient une application distincte de ScanList (décision 23).** L'utilisateur a précisé que ScanList est une application indépendante qu'il garde en l'état : sous l'`applicationId` et le nom hérités du projet d'origine, les deux se seraient superposées sur un même téléphone. `applicationId` → `com.suiviemat.app`, nom affiché → « SuivieMAT » (`app_name`), nom du projet Gradle → « SuivieMAT » (cosmétique). Le *namespace* Kotlin du code source reste `com.scanlist.app` : seul l'`applicationId` détermine l'identité Android, le renommer n'aurait rien apporté pour un chantier mécanique sur tout le code. Conséquence assumée : à l'installation, c'est une **application neuve** pour Android, sans lien avec un test antérieur fait sous l'ancien identifiant. 220 tests, 0 échec, `aapt2 dump badging` vérifié (`package='com.suiviemat.app'`, `application-label:'SuivieMAT'`). | `contexte.md`, `outils.md`, `plan-suivimat.md` |
| 2026-09-25 | **APK de test compilé sur GitHub et déposé dans `release/`.** Demandé par l'utilisateur, sans ordinateur sous la main. Le push ne déclenche pas le workflow sur ce dépôt, mais le lancement manuel fonctionne (y compris depuis une session cloud). Le workflow dépose désormais l'APK dans `release/SuivieMAT-debug.apk` de la branche, avec commit source, date et SHA-256 (`release/SuivieMAT-debug.txt`), en arm64 seul (`-Papk.phoneOnly`) pour limiter le poids de l'historique. **Clé de debug versionnée** (`app/debug.keystore`) : sans elle, chaque runner signait avec une clé jetable et chaque APK de test aurait imposé une désinstallation, donc la perte des dossiers du téléphone. Passage unique : l'application installée avant depuis Android Studio doit être désinstallée une fois. Mode d'emploi : `release/LISEZMOI.md`. 205 tests, 0 échec, en local avant le push. | `outils.md`, `plan-suivimat.md` |
| 2026-09-24 à 25 | **Écran « Test du badge » : construit, testé, puis retiré (décisions 22 puis 24).** Demandé par l'utilisateur pour éprouver physiquement une identification par certificat et défi-réponse sur le badge des magasiniers, sans jamais envoyer de code PIN. Le test physique a montré que ce badge est une **carte CIMS** (ministère des Armées), dont l'authenticité ne peut pas être vérifiée par cette application. **Décision du 2026-09-25 : identification arrêtée au niveau 1** (lecture d'UID par le mode NFC déjà existant), **écran et logique associée retirés du code** (`domain/card/`, `ui/cardtest/`, `scanner/CardTestReader.kt` supprimés avec leurs tests). Détail dans `plan-suivimat.md` § 10 ter. | `contexte.md`, `outils.md`, `workflow.md`, `plan-suivimat.md` |
| 2026-09-24 | **Étude de faisabilité SuivieMAT** (suivi de matériel sous contraintes comptables : journal, horodatage, audit ; comptable sur Excel 2016 en intranet restreint). Le plan vit dans un fichier dédié, `consignes/plan-suivimat.md`. Recommandation : **option 1 améliorée** — `.csv` par mail vers une boîte fonctionnelle, format d'échange traité comme un contrat, aucune permission réseau ajoutée. Cinq constats de sécurité sur le code actuel, dont l'**absence de neutralisation de l'injection de formule CSV** (`CsvCodec.escapeField`) et un **import décodé uniquement en UTF-8** (un CSV enregistré par Excel 2016 est en Windows-1252). **Aucune décision du § 5 de `contexte.md` modifiée, aucun code modifié** : douze propositions attendent la validation de l'utilisateur, neuf questions la DSI. | `plan-suivimat.md` (nouveau), `workflow.md` |
| 2026-09-22 | **Formules regex par défaut (HK416, ARVA).** Demandé par l'utilisateur : la bibliothèque « Formules enregistrées » ne doit plus démarrer vide. `RegexRuleRepository.seedDefaults()` insère `HK416` (`\b\d{2}-\d{6}\b`, numéro de série d'arme) et `ARVA` (`\b\d{5}\b`, identifiant d'appareil de recherche de victimes d'avalanche). Insertion idempotente par nom (index unique sur `regex_rules.name`), mais ce n'est **pas** ce qui empêche une réapparition après suppression : c'est `ScanListApplication.onCreate()` qui ne déclenche l'appel qu'une seule fois, jamais deux, via un indicateur booléen persistant dans `SettingsDataStore` (`regex_defaults_seeded`) — supprimer les deux formules ne les fait donc pas revenir au lancement suivant. Fonctionne aussi bien sur une installation neuve que sur l'installation existante du Galaxy S25 (sa bibliothèque était vide, l'indicateur y est encore à `false`). 3 tests avec un faux DAO en mémoire, premier test du genre dans ce dépôt (jusque-là uniquement des tests de logique pure) : le décodage n'étant pas en cause ici, la logique se prête entièrement au test JVM. | `workflow.md` |
| 2026-09-15 | **Mode Code 2D : le scan des codes empilés (décision 21).** Déclencheur : une étiquette de terrain portant un code-barres « en plusieurs étages » que l'application ignorait. Analyse préalable : le symbole photographié a **4 rangées séparées par des barres horizontales dans un cadre complet**, signature de Codablock F / Code 16K / Code 49 — et **non** de PDF417 dont les rangées sont contiguës ; tentative de décodage avec ZXing (PDF417, Data Matrix, Aztec, tout le 1D) restée sans résultat. **Ce code précis restera donc illisible** (voir la limite technique du § 8), l'OCR étant le contournement immédiat puisque l'étiquette porte son numéro en clair. Ce qui a été implémenté, choisi par l'utilisateur entre trois options : **élargir le mode « QR Code » en « Code 2D »** (QR + PDF417 + Data Matrix + Aztec) plutôt que créer un cinquième mode, **« Code-barres » restant strictement 1D** — la frontière 1D/2D est ce qui empêche une étiquette portant les deux d'ouvrir deux lignes pour un objet. `ScanMode.QR_CODE` **garde son nom de constante** (persisté en base par `Converters` : le renommer imposerait une migration aux dossiers existants), seul son libellé change. La table des formats quitte `BarcodeAnalyzer` pour `scanner/BarcodeFormats.kt`, pur et testable en JVM — **8 tests** y verrouillent les masques et surtout leur **disjonction**, seul filet possible puisque le décodage réel n'est exerçable ni sur émulateur ni en CI. Résolution d'analyse portée à **1080p pour ce seul mode** (un PDF417 tombe sous ~2 px/module en 720p) ; le 1D garde 720p et sa cadence. Garde d'ambiguïté toujours désactivée sur ce mode : les quatre formats portent une correction Reed-Solomon. Le workflow CI lance désormais `testDebugUnitTest` avant `assembleDebug`. **Non vérifié sur matériel réel** : à confirmer sur le Galaxy S25 avec un vrai PDF417 et un vrai Data Matrix (phase 10). | `contexte.md`, `outils.md`, `workflow.md` |
| 2026-08-24 | **Correctif visuel — champ `BarcodeFilterPanel` illisible.** Signalé par l'utilisateur : contrairement au champ de formule OCR, le texte saisi dans le filtre regex de QR Code / code-barres ne s'affichait pas correctement. Cause : `ScanScreen` (`ScanScreens.kt`) donnait au panneau un `Modifier.weight(0.12f)` dans la `Column` de l'écran, ce qui impose une hauteur exacte trop faible pour que l'`OutlinedTextField` (label + texte + texte d'aide, ~80-90dp) se rende sans être comprimé. Le panneau OCR ne subit pas ce défaut car son `weight(0.40f)` est généreux et sa `Column` interne est scrollable. Correctif : suppression du `weight` forcé, le panneau se dimensionne désormais à sa hauteur naturelle, comme `CaptureHeader` le fait déjà dans le même `Column` — Compose redistribue l'espace restant entre caméra et liste sans effet de bord. `assembleDebug` sans avertissement. **Non vérifié sur émulateur** à la demande de l'utilisateur — à confirmer visuellement à la prochaine session sur cet écran. | `workflow.md` |
| 2026-08-24 | **Vérification par consensus contre les erreurs optiques (OCR et code-barres).** Demandé par l'utilisateur : angle, reflet et étiquette abîmée font se tromper l'optique. Nouvelle classe pure `scanner/ScanConsensus.kt`, synchrone sur le thread d'analyse comme `ScanDebouncer` : une valeur n'est retenue qu'apres avoir ete lue identique **3 fois** (QR/code-barres) ou **5 fois** (OCR), avec verrouillage + purge du compteur des validation. Une frame sans decodage ne casse pas un compteur en cours (une main qui tremble ne doit pas repousser indefiniment la validation) ; un compteur abandonne expire au bout de 800 ms. **Garde d'ambiguite** (discutee et validee avec l'utilisateur, qui a d'abord questionne sa necessite face au filtre regex) : deux valeurs a un caractere pres qui n'ont **jamais coexiste dans la meme image** repartent toutes les deux a zero — protege contre les confusions *intra-classe* (`8`↔`6`, `C`↔`G`…) qu'aucun format regex ne peut detecter, sans jamais annuler deux numeros de serie sequentiels lus ensemble. Desactivee en QR Code (correction Reed-Solomon). `ScanDebouncer` (1,5 s) change de role : il n'est plus le pre-filtre anti-rafale mais un verrou anti-rebond pose **apres** la validation par consensus, sans quoi il aurait ecarte les lectures 2 et 3 avant que le consensus ne les compte. **Portee limitee au scan de dossier** (OCR, QR Code, code-barres) sur decision explicite de l'utilisateur : la fonction Comparer garde son verdict sur une seule lecture, le mode NFC n'est pas concerne. Le filtre regex, jusque-la reserve a l'OCR, est etendu au QR Code et au code-barres comme filtre de conformite optionnel (`RegexRuleEngine.conforms`, correspondance totale — pas d'extraction, pas de groupe capturant) via un nouveau panneau compact `BarcodeFilterPanel`, necessaire car `CODE_39` sans cle et `ITF` n'ont aucun checksum ML Kit contrairement a EAN/UPC/Code 128. Le reticule de `CameraPreview` se remplit progressivement avec l'avancement du consensus (`Viewfinder(progress)`), sans aucun son avant le seuil atteint — a 0 (Comparer, NFC, rien en cours), l'apparence est identique a avant cet ajout. 18 tests ajoutes (141 au total, 0 echec), `assembleDebug` sans avertissement. **Non verifiable sur emulateur** (memes limites materielles que le decodage lui-meme) : seuils et TTL a confirmer sur le Galaxy S25 en phase 10. | `contexte.md`, `outils.md`, `workflow.md` |
| 2026-08-21 | **Ajout hors-plan : quatrième mode de scan NFC/RFID.** Demandé par l'utilisateur apres la phase 8. `ScanMode.NFC` rejoint OCR/QR/Code-barres dans les trois sous-menus qui les proposaient deja (`ScanModePicker` etant partage, un seul ajout suffit). Lecture pilotee par `NfcAdapter.enableReaderMode`, armee/desarmee sur le cycle de vie de l'ecran (`NfcScanSurface`) ; valeur retenue = contenu NDEF texte si present, sinon UID materiel en hexadecimal (`NfcValue`, pur Kotlin, teste independamment d'Android). `ScanViewModel.analyzer` devient nullable — null en NFC, ou l'ecran affiche `NfcScanSurface` a la place de la camera. Meme chemin de capture ensuite : debounce, dossier ou moteur de comparaison, feedback partage. 10 tests ajoutes (123 au total, 0 echec). **Verifie sur emulateur** : la carte NFC/RFID apparait dans le selecteur, l'ecran affiche correctement "Cet appareil ne dispose pas de puce NFC" (l'AVD n'a pas de materiel NFC — c'est le chemin de repli qui etait a verifier), aucun crash, aucune trace en logcat, torche masquee en mode NFC. Le decodage reel d'un tag reste a valider sur le Galaxy S25. | `contexte.md`, `outils.md`, `workflow.md` |
| 2026-08-21 | **Phase 8 — Comparer.** Le scan est branché sur le moteur de comparaison (`ScanViewModel.isCompare`), la liste de référence part **entièrement en rouge** et passe au vert à la lecture, avec deux compteurs colorés et une barre d'avancement partagés entre l'écran de scan et l'écran de session (`CompareSections.kt`). Enregistrement en dossier unique, export `.csv` à colonne `etat` (`CompareCsvBuilder`), `ExportManager` refactorisé pour recevoir un CSV déjà sérialisé. **Précision utilisateur en cours de phase** : seule la liste de base change de couleur, un numéro inconnu n'est pas du tout pris en compte → l'état « intrus » est supprimé du modèle (décisions 14-16). Défaut corrigé au passage : les valeurs de référence n'étaient pas normalisées à l'insertion, aucun passage au vert n'aurait été persisté. 113 tests, 0 échec. **Vérifié sur émulateur de bout en bout** : liste tout en rouge à la création, état mixte rouge/vert, écran de scan comparatif, enregistrement en dossier (3 lignes validées, `intruder_entries` vide), `.csv` produit et relu octet par octet. | `contexte.md`, `outils.md`, `workflow.md` |
| 2026-08-20 | Initialisation : cadrage validé, 8 décisions arrêtées, stack choisie, architecture définie | `contexte.md`, `outils.md`, `workflow.md` |
| 2026-08-20 | **Phases 1 à 3.** Projet Gradle complet, couche Room + DataStore + repositories, moteurs `CsvCodec` / `RegexRuleEngine` / `CompareEngine` avec 42 tests unitaires (0 échec), navigation Compose reproduisant la hiérarchie de menus. APK debug compilé (39 Mo, arm64). Décisions ajoutées : entités = modèles, comparaison insensible à la casse, filtre ABI arm64. | `contexte.md`, `outils.md`, `workflow.md` |
| 2026-08-20 | **Phase 7.** Export CSV et envoi : `ScanCsvBuilder` (colonnes, ordre chronologique), `ExportFileName` (assainissement + nom proposé horodaté), `ExportManager` (écriture en cache, `FileProvider`, Intent `ACTION_SEND`, purge à 24 h), écran d'export complet. 97 tests, 0 échec. **Vérifié sur émulateur jusqu'au fichier produit** : BOM UTF-8, séparateur `;`, CRLF, dates ISO, accents préservés dans le nom, sélecteur d'application ouvert avec la pièce jointe. | `contexte.md`, `outils.md`, `workflow.md` |
| 2026-08-20 | **Phase 6.** Dossiers finalisés : recherche insensible casse/accents (`FolderSearch`), métadonnées du dossier, états vides distincts, suppression de ligne **annulable**, copie d'une valeur, renommage et suppression de dossier avec confirmation. 75 tests, 0 échec. **Validé sur émulateur avec données réelles** injectées en base. Deux régressions visuelles corrigées : `bodyLarge` en chasse fixe contaminait tous les champs de saisie, et les couleurs inverses du thème n'étaient pas définies (snackbar violet hors charte). | `contexte.md`, `outils.md`, `workflow.md` |
| 2026-08-20 | **Phase 5.** OCR complet : `OcrAnalyzer`, éditeur de formule regex à la volée avec validation live, aperçu des correspondances, texte brut consultable, sélecteur de groupe capturant, bibliothèque de formules persistée, rechargement de la dernière formule, capture armée explicitement. 66 tests, 0 échec. **Validé sur émulateur.** Deux défauts de finition française corrigés : messages `PatternSyntaxException` traduits, et accents rétablis dans tout `strings.xml`. | `contexte.md`, `outils.md`, `workflow.md` |
| 2026-08-20 | **Phase 4.** Pipeline caméra complet : `BarcodeAnalyzer` (filtrage au décodeur), `ScanDebouncer` (11 tests), `ScanFeedback`, `CameraPreview` CameraX, `CameraPermissionGate`, `ScanViewModel`, écran de scan à deux zones. 53 tests, 0 échec. **Validé sur émulateur** : lancement, navigation, caméra liée, analyseur actif, aucune erreur. Bug de débordement de `PreviewView` détecté et corrigé (`clipToBounds`). ABI debug élargi à x86_64 pour permettre le test émulateur. | `contexte.md`, `outils.md`, `workflow.md` |

## 8. État du code au terme de la phase 8 (+ ajout NFC/RFID + vérification par consensus)

Ce qui est **réellement fonctionnel** dès maintenant :

- **Scan à la chaîne dans les quatre modes** (OCR, QR Code, code-barres, NFC/RFID) :
  décodage filtré par mode, multi-codes par image (un seul tag par lecture en NFC),
  déduplication par dossier, création paresseuse du dossier à la première capture, retour
  haptique et sonore, torche (masquée en NFC, sans objet hors caméra), écran maintenu
  allumé, suppression de ligne.
- **Vérification par consensus** *(2026-08-24, décision 19)*, en scan de dossier (OCR, QR
  Code, code-barres — pas la fonction Comparer, pas le NFC) : une valeur n'est enregistrée
  qu'après avoir été lue identique **3 fois** (QR/code-barres) ou **5 fois** (OCR).
  `ScanConsensus` tourne en synchrone sur le thread d'analyse, purge son compteur dès la
  validation, expire un compteur abandonné après 800 ms, et réinitialise deux compteurs
  quand deux valeurs à un caractère près n'ont jamais coexisté dans une même image (garde
  d'ambiguïté, désactivée en QR Code). `ScanDebouncer` (1,5 s) devient un verrou anti-rebond
  posé **après** cette validation, plutôt qu'un pré-filtre. Le réticule de `CameraPreview`
  se remplit progressivement avec l'avancement du consensus, sans aucun son avant le seuil.
- **Filtre de conformité regex étendu au QR Code et au code-barres** *(2026-08-24, décision
  20)* : même bibliothèque de formules que l'OCR, mais correspondance totale de la valeur
  (`BarcodeFilterPanel`), pas d'extraction de fragment. Optionnel — formule vide accepte
  tout, comme avant cet ajout.
- **Mode OCR** : formule regex écrite à la volée avec validation à chaque frappe, choix du
  groupe capturant, bibliothèque de formules nommées, rechargement automatique de la
  dernière formule utilisée. La capture est **armée explicitement** — voir ci-dessous.
  L'aperçu en direct et le texte brut lu ont été **retirés le 2026-10-26** (décision 26) ;
  sous le champ, trois boutons « Info », « Regex Auto », « Enregistré », communs avec le
  filtre de conformité.
- **Générateur de formules** *(2026-10-26, décision 25)* : à partir d'un ou plusieurs
  exemples de valeur, jusqu'à cinq formules commentées et vérifiées, sans IA
  (`RegexSuggester` + `RegexGeneratorSheet`), en OCR comme dans le filtre de conformité.
- **Mode NFC/RFID** : lecture évènementielle via `NfcAdapter.enableReaderMode`, armée et
  désarmée sur le cycle de vie de l'écran, contenu NDEF texte préféré à l'UID matériel
  quand il existe, message de repli si l'appareil n'a pas de puce NFC ou si elle est
  désactivée (avec raccourci vers les réglages).
- Navigation complète des trois branches de menus, du menu principal aux écrans terminaux.
- **Dossiers** : liste filtrable (recherche insensible casse/accents), métadonnées,
  consultation ligne à ligne, copie d'une valeur, suppression de ligne **annulable**,
  renommage et suppression de dossier avec confirmation, reprise de scan avec le mode
  précédent mis en avant.
- **Comparer, de bout en bout** : référence chargée depuis un dossier local ou un `.csv`
  importé (Storage Access Framework), liste affichée **entièrement en rouge**, scan dans
  les quatre modes confronté au moteur en mémoire, passage au vert immédiat avec
  compteurs et barre d'avancement, reprise de la session à l'aller-retour scan ⇄ résultat,
  enregistrement dans un dossier unique, export `.csv` à colonne `etat`.
- **Export .csv** : nom de fichier proposé puis modifiable, assainissement montré en
  direct, génération dans le cache, envoi par Intent avec pièce jointe et destinataire
  pré-rempli, purge automatique des exports de plus de 24 h.
- Écran de préférences d'envoi (destinataire, objet, message) persisté en DataStore.
- `CsvCodec`, `RegexRuleEngine`, `RegexSuggester`, `CompareEngine`, `CompareCsvBuilder`,
  `ScanCsvBuilder`, `ScanDebouncer`, `ScanConsensus`, `FolderSearch`, `ExportFileName` :
  **180 tests unitaires, 0 échec** (2026-10-26), `assembleDebug` sans avertissement.

> **Plus aucune coquille dans l'application.** Tous les écrans de la hiérarchie imposée
> sont fonctionnels.

### Limite technique connue — les codes empilés que ML Kit ne sait pas lire

Le mode **Code 2D** (décision 21) couvre QR Code, **PDF417**, Data Matrix et Aztec.
**PDF417 est le seul code empilé multi-rangées que ML Kit sache décoder.**

Les autres familles empilées restent **hors de portée, et le resteront** tant que
l'application s'appuie sur ML Kit :

| Famille | Aspect | Lisible par |
|---|---|---|
| **PDF417** | rangées contiguës, **sans** séparateur horizontal | ✅ ML Kit |
| **Codablock F** | Code 128 empilé, rangées **séparées par une barre horizontale** | ❌ ni ML Kit ni ZXing |
| **Code 16K** | idem, base Code 128, cadre complet | ❌ ni ML Kit ni ZXing |
| **Code 49** | idem, tables propres | ❌ ni ML Kit ni ZXing |
| **MicroPDF417** | PDF417 compact | ❌ ML Kit |

**Comment les distinguer d'un coup d'œil :** des **lignes noires horizontales pleines
qui séparent les rangées** ⇒ ce n'est pas du PDF417, donc ce n'est pas lisible. Un
PDF417 a ses rangées collées les unes aux autres.

L'étiquette qui a motivé la décision 21 (boîtier `BJ-568A/00090`, photo du 2026-09-15)
est précisément dans ce cas : **4 rangées séparées par des barres horizontales, dans un
cadre complet** — Codablock F, Code 16K ou Code 49. Vérifié en essayant de la décoder
avec ZXing (qui couvre PDF417, Data Matrix, Aztec et tout le 1D) : aucun résultat.

**Contournement pour ces étiquettes-là :** le **mode OCR**, qui lit le texte humainement
lisible imprimé au-dessus du code. Une formule du type `[A-Z]{2}-\d{3}[A-Z]/\d{5}`
capture `BJ-568A/00090` sans rien développer de plus.

Y répondre autrement supposerait soit un SDK commercial sous licence (incompatible avec
une application hors-ligne sans abonnement), soit l'écriture d'un décodeur maison
— localisation, redressement, segmentation des rangées puis décodage — ce qui est un
projet en soi, et fragile sur le terrain. **À ne pas entreprendre sans validation
explicite de l'utilisateur.**

### Limite fonctionnelle connue — reprise d'une comparaison interrompue

Une session de comparaison **n'est joignable que depuis sa création**. Si l'application
est fermée en cours de contrôle, la session reste en base avec son état, mais aucune
entrée de menu ne permet d'y revenir : « Comparer » recrée systématiquement une session
neuve. `CompareEngine.restoreFound` et `CompareRepository.loadEngine` couvrent l'aller-
retour entre l'écran de scan et l'écran de résultat, pas la fermeture de l'application.

Ce n'est pas un écart à la spécification — la hiérarchie de menus imposée ne prévoit pas
de liste des sessions — mais c'est une gêne réelle sur le terrain (contrôle de 60 racks
interrompu par une mise en veille). Deux pistes, **à arbitrer par l'utilisateur** :
1. reprendre automatiquement la session non enregistrée de la même source, au lieu d'en
   créer une nouvelle (aucune modification des menus) ;
2. accepter la perte et repartir de zéro (comportement actuel).

### Pourquoi la capture OCR est armée explicitement

En QR et code-barres, un code décodé est forcément un code : la capture démarre armée.
En OCR non — une formule en cours de frappe (`\d` par exemple) enregistrerait des dizaines
de valeurs parasites avant même d'être terminée. L'écran OCR reste donc en **réglage** :
rien n'est écrit, et le bouton « Démarrer la capture » n'est actif que sur une formule
valide. Toute modification de la formule **désarme** la capture. Depuis le retrait de
l'aperçu (décision 26), aucune extraction n'est faite tant que la capture est désarmée.

### Vérification sur émulateur — méthode

AVD `Medium_Phone_API_36.1`.

> ⚠️ **Le display de l'application change d'un démarrage à l'autre.** Cet émulateur expose
> deux écrans (`EMU_display_0` et un display virtuel), et l'app se retrouve tantôt sur
> `displayId=0`, tantôt sur `displayId=2`. Les identifiants SurfaceFlinger changent aussi
> à chaque boot. **Toujours les redécouvrir**, ne jamais les coder en dur :

```bash
adb shell dumpsys activity activities | grep -A1 "com.scanlist.app/.MainActivity" | grep -oE "displayId=[0-9]+"
adb shell dumpsys SurfaceFlinger --display-id
adb shell input -d <displayId> tap X Y
adb shell screencap -d <idSurfaceFlinger> -p /sdcard/v.png
```

Un tap envoyé sur le mauvais display est silencieusement ignoré — symptôme : « rien ne se
passe » alors que l'application fonctionne parfaitement.

Résultat phases 4 à 6 : lancement sans crash, navigation, caméra liée par CameraX,
analyseur actif, validation de formule en direct, bibliothèque opérationnelle, écrans
Dossiers vérifiés avec de vraies données, aucune erreur en logcat.

Le **décodage réel d'un code ou d'une étiquette reste à valider sur le Galaxy S25.**
La scène virtuelle de l'émulateur ne contient ni code ni texte lisible, et les tentatives
d'y injecter une image ont échoué : `-virtualscene-poster wall=…` / `table=…` place bien
l'affiche, mais hors du champ de la caméra à sa pose initiale, et rien ne permet de faire
pivoter cette caméra en ligne de commande (`adb emu physics` ne sait qu'enregistrer, pas
imposer une pose).

> **La même limite s'applique aux seuils du consensus (3/5, TTL 800 ms).** Sans code ni
> texte réel devant la caméra de l'émulateur, `ScanConsensus` n'a été vérifié qu'en test
> unitaire (temps simulés, valeurs synthétiques) — la logique de comptage, l'expiration et
> la garde d'ambiguïté sont couvertes, mais **pas le temps de tenue caméra réel ni le bruit
> optique effectif du S25.** Les seuils sont donc à confirmer, et au besoin ajuster, lors
> du test terrain de la phase 10, avant toute mise en service.

### Injecter des données de test dans la base

`sqlite3.exe` est fourni avec `platform-tools`. L'application étant *debuggable*,
`run-as` donne accès à son bac à sable :

```bash
adb shell am force-stop com.scanlist.app
adb exec-out run-as com.scanlist.app cat databases/scanlist.db > scanlist.db
sqlite3 scanlist.db < seed.sql          # terminer par PRAGMA wal_checkpoint(TRUNCATE);
adb push scanlist.db /data/local/tmp/scanlist.db
adb shell run-as com.scanlist.app cp /data/local/tmp/scanlist.db databases/scanlist.db
adb shell run-as com.scanlist.app rm -f databases/scanlist.db-wal
adb shell run-as com.scanlist.app rm -f databases/scanlist.db-shm
```

> `adb exec-out` et non `adb shell` : le second corrompt les binaires.
> Supprimer `-wal` et `-shm` après la copie, sinon Room rejoue l'ancien journal.

### Limite connue de l'émulateur

L'IME ne s'attache pas au display secondaire : `adb shell input text` n'atteint aucun
champ quand l'application tourne sur `displayId=2`. Les taps, eux, fonctionnent. La
logique de saisie doit donc être couverte par des tests unitaires — c'est la raison
d'être de `FolderSearch`, extrait du ViewModel pour rester testable sans Android.

## 9. Protocole de reprise après `/clear`

1. Lire `consignes/contexte.md` → périmètre et décisions validées.
2. Lire `consignes/outils.md` → stack et commandes de build.
3. Lire ce fichier → architecture + tableau § 6 pour identifier la prochaine phase ⬜.
4. Vérifier l'état réel du code (`ls app/src/main/java/com/scanlist/app`) avant de conclure.
5. **Ne jamais** changer une décision du § 5 de `contexte.md` sans validation explicite
   de l'utilisateur.
