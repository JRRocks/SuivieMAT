# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Application Android native de **scan à la chaîne** (QR, code-barres, OCR, NFC/RFID) pour
l'inventaire et le contrôle de matériel. Kotlin + Jetpack Compose, 100 % hors-ligne,
interface en **français uniquement**.

> **Identité de l'application** : `applicationId` = `com.suiviemat.app`, nom affiché
> « SuivieMAT ». **ScanList est une application indépendante**, sans rapport avec ce
> dépôt — le *namespace* Kotlin du code source, lui, reste `com.scanlist.app`
> (héritage du projet d'origine, sans effet sur l'identité Android). Voir décision 23
> de `consignes/contexte.md`.

---

## Règle absolue du projet

> Le dossier **`consignes/`** est la mémoire longue durée de ce projet. Il doit être
> **mis à jour à chaque évolution majeure**, et systématiquement avant et après un `/clear`.

| Fichier | Contenu | Quand le mettre à jour |
|---|---|---|
| `consignes/contexte.md` | But de l'application, périmètre, hiérarchie de menus imposée, **décisions validées** | dès qu'une décision fonctionnelle change |
| `consignes/workflow.md` | Architecture, modèle de données, tableau d'avancement (§ 6), journal (§ 7) | à chaque phase terminée |
| `consignes/outils.md` | Stack, versions figées, permissions, commandes, état de la chaîne de build | à chaque ajout ou montée de version d'une dépendance |
| `consignes/plan-suivimat.md` | Évolution SuivieMAT (suivi matériel sous contraintes comptables) : faisabilité, questions ouvertes, décisions **à valider**, feuille de route S0–S9 | à chaque réponse, décision tranchée ou étape terminée |

**Ne jamais modifier une décision du § 5 de `contexte.md` sans validation explicite de
l'utilisateur.** Ces décisions viennent de lui ; certaines ont déjà été révisées par lui
(la n° 3 par la n° 14), ce qui se fait en ajoutant une ligne, pas en réécrivant l'histoire.

### Reprise après `/clear`

1. `consignes/contexte.md` → périmètre et décisions.
2. `consignes/outils.md` → stack et commandes de build.
3. `consignes/workflow.md` → architecture + tableau § 6 pour la prochaine phase ⬜.
4. `consignes/plan-suivimat.md` → évolution SuivieMAT en cours d'étude (§ 11 à § 14).
5. Vérifier l'état **réel** du code avant de conclure quoi que ce soit.

---

## Environnement de build

Le développement principal se fait **localement sur Windows** (Android Studio, JDK fourni
par l'IDE). Voir `consignes/outils.md` § 1 pour le détail vérifié sur ce poste.

Dans une **session cloud (claude.ai/code, web ou mobile)**, il n'y a ni SDK Android ni
`ANDROID_HOME`, et `gradlew` n'a pas le bit exécutable après un clone frais
(`chmod +x gradlew` avant tout `./gradlew`). Un build complet (`assembleDebug`,
`testDebugUnitTest`) n'y est donc **pas exécutable d'emblée** — vérifier l'environnement
avant de promettre un résultat de build, et le dire explicitement si ce n'est pas possible
plutôt que de simuler un résultat. Si la politique réseau le permet, le SDK s'installe
dans le scratchpad et Maven Central se contourne par un miroir en cas de `429` : méthode
vérifiée le 2026-09-24 dans `consignes/outils.md` § 6 ter.

**L'utilisateur n'a pas toujours d'ordinateur** : l'APK de test se produit alors sur
GitHub. Le push déclenche le workflow depuis le 2026-10-10 (il ne le faisait pas
avant) ; s'il ne part pas, le lancer à la main (`actions_run_trigger`, `run_workflow`,
`ref` = la branche). Le 2026-10-26, GitHub avait refusé les exécutions faute de
minutes ; le dépôt est **public depuis le 2026-10-27** et la CI compile de nouveau
(exécution n° 13 réussie, voir `outils.md` § 6 bis). Il dépose l'APK dans
`release/` de la branche, signé par la clé de debug versionnée — voir `outils.md` § 6 bis.
Depuis la 1.10 (2026-10-28), c'est l'APK **optimisé** (`assembleOptimise`, R8, non
debuggable), sous le même nom `SuivieMAT-debug.apk`.

**Depuis la 1.12 (2026-11-09), la même compilation publie une release GitHub**
`v<versionName>` portant cet APK, et l'application installée la propose d'elle-même
(mise à jour intégrée, décision 34) — **à chaque ouverture depuis la 1.16** (décision
41). Un téléphone resté en 1.15 ou avant ne cherche qu'à son lancement, au plus toutes
les six heures : ne pas lui promettre une version « à l'ouverture », lui dire de
toucher « Rechercher une mise à jour ». Une release n'est jamais remplacée : **monter
`versionCode` et `versionName` à chaque version livrée**, sinon la compilation n'arrive
pas sur les téléphones (le run l'écrit en avertissement). Seule la branche de travail
publie (`BRANCHE_DES_RELEASES` dans `build-debug-apk.yml`). Détail : `outils.md` § 6 bis.

**Règle de l'utilisateur (2026-10-28) : à la fin de chaque commit poussé, donner le lien
vers la page GitHub de l'APK** — la page du fichier, pas le lien de téléchargement direct :
<https://github.com/JRRocks/SuivieMAT/blob/claude/remove-scanlist-history-a5bqzh/release/SuivieMAT-debug.apk>
(adapter le nom de branche si le travail se fait ailleurs). Préciser si l'APK de cette page
correspond déjà au dernier commit ou si la CI est encore en train de le compiler.

### Miroir Google Drive (règles du dossier `2 - Jean/Claude Code/`)

Le Drive de l'utilisateur est une **seconde sauvegarde**, à sens unique : local → Drive,
jamais d'édition directe sur le Drive. Son propre `CLAUDE.md` (à la racine de
`2 - Jean/Claude Code/`) fait foi. Pour ce projet :

| Dossier Drive | Source locale |
|---|---|
| `2 - Jean/Claude Code/SuivieMAT/` | `C:\Users\<utilisateur>\Desktop\Claude Code\SuivieMat` (clone GitHub dans `repo\`) |

> ⚠️ `C:\Users\<utilisateur>\Desktop\Claude Code\ScanList` est l'application **ScanList
> indépendante** (`JRRocks/ScanList`) : ne jamais en faire la source de ce miroir, le
> `/MIR` écraserait SuivieMAT sur le Drive.

Resynchroniser **après chaque changement livré** (nouveau commit, nouvelle version), depuis
le poste Windows, Drive monté en `G:` (`Mon Drive` ou `My Drive` selon le PC :
`Test-Path "G:\My Drive"`) :

```powershell
robocopy "C:\Users\<utilisateur>\Desktop\Claude Code\SuivieMat" "G:\<Drive root>\2 - Jean\Claude Code\SuivieMAT" /MIR /XD .git .gradle .kotlin build .idea /XF local.properties *.apk *.log /R:1 /W:1
Copy-Item "app\build\outputs\apk\debug\app-debug.apk" "G:\<Drive root>\2 - Jean\Claude Code\APK release\SuivieMAT.<versionName>.apk"
```

`/MIR` supprime côté Drive ce qui n'existe plus en local : vérifier la destination.
Codes de sortie robocopy 0 à 7 = succès. **Monter `versionName`** à chaque APK livré,
pour qu'un APK n'en écrase jamais un autre dans `APK release/` (ni de copie dans le
dossier miroir : les APK vont dans `APK release/`).

**Depuis une session cloud**, ni robocopy ni montage `G:` : le connecteur Google Drive ne
sait ni envoyer un APK (≈ 40 Mo), ni remplacer un fichier existant. La session pousse
sur GitHub et dépose l'APK dans `release/` ; la copie vers le Drive se fait à la
prochaine session sur le PC.

### Commandes (poste local Windows avec Android Studio)

Compiler l'APK de debug :

```bash
cd "C:/Users/<utilisateur>/Desktop/Claude Code/SuivieMat/repo" && JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew assembleDebug
```

Lancer tous les tests unitaires :

```bash
cd "C:/Users/<utilisateur>/Desktop/Claude Code/SuivieMat/repo" && JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew testDebugUnitTest
```

Lancer une seule classe de test (ex. `ScanConsensusTest`) :

```bash
cd "C:/Users/<utilisateur>/Desktop/Claude Code/SuivieMat/repo" && JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew testDebugUnitTest --tests "com.scanlist.app.ScanConsensusTest"
```

Installer sur un appareil branché :

```bash
"$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe" install -r "C:/Users/<utilisateur>/Desktop/Claude Code/SuivieMat/repo/app/build/outputs/apk/debug/app-debug.apk"
```

Compiler l'APK optimisé (R8, non debuggable, même clé : remplace le debug sans perte de
données, ~4× plus rapide au démarrage — mesures dans `consignes/outils.md` § 7) :

```bash
cd "C:/Users/<utilisateur>/Desktop/Claude Code/SuivieMat/repo" && JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew assembleOptimise
```

> `java` n'est **pas** dans le PATH : sans `JAVA_HOME`, `gradlew` échoue immédiatement.

---

## Architecture en une page

**MVVM + Repository**, une seule `Activity`, navigation intégralement Compose.

```
ui/          Compose : un écran = un composable + un ViewModel Hilt
domain/      logique pure, testable sans Android (CompareEngine, RegexRuleEngine,
             RegexSuggester, ScanValue, FolderSearch, FolderTimeline, CompareOverview,
             NfcValue, AppVersion, ReleaseParser, UpdateResolver, AssignedName,
             NameImport, NameSuggestions, StockEngine, ScanMemoryResolver,
             ShareCodec, ShareFrames, ShareInvites, FolderMerge, ComparisonMerge) —
             c'est là que vivent les tests
data/        Room (entités = modèles métier), DataStore, CsvCodec, CsvText, NameCsv,
             FolderCsv, InventoryCsvBuilder, JournalCsvBuilder, ShareDao, repositories
scanner/     CameraX + ML Kit + NFC, aucune dépendance à l'UI
export/      écriture du .csv en cache + Intent de partage
update/      mise à jour par les releases GitHub : le seul code qui touche à Internet
share/       liaison entre deux téléphones (services Google « Appareils à proximité »)
             et dessin du QR code : la seule autre connexion, locale
```

Hors de l'application, à la racine du dépôt : `ocrbench/` (banc de mesure des moteurs
OCR), `verif-maj/` (vérification de la mise à jour sur émulateur), `verif-noms/` et
`verif-suivi/` (mise à jour par-dessus la version précédente, puis les noms, puis le
suivi, sur émulateur). Chacun a son `README.md` et son workflow ; aucun n'entre dans
l'APK. `docs/previews/` garde les
aperçus soumis à l'utilisateur avant le code.

Le détail complet (arbre des packages, schéma des tables, pipeline de scan) est dans
`consignes/workflow.md`. Ce fichier-ci ne le duplique pas.

---

## Ce qui compte vraiment dans ce code

### Le chemin critique du scan ne doit jamais être suspendu

C'est la raison d'être de l'application : relever dix marquages en quelques secondes sans
reposer la main sur l'écran. Concrètement :

- le filtrage par mode est fait dans les `BarcodeScannerOptions`, **pas** en
  post-traitement : un code du mauvais type n'est même pas décodé ;
- `ScanConsensus` puis `ScanDebouncer` tournent **en synchrone sur le thread d'analyse** —
  une coroutine par frame coûterait plus cher que le décodage ;
- l'écriture en base part sur `viewModelScope`, jamais depuis l'analyseur ;
- `CompareEngine` tranche **en mémoire**, sans requête SQL, pour la même raison.

Toute modification qui ajoute une suspension entre la détection et le retour à l'analyse
est une régression, même si les tests passent.

### Les règles métier sont appliquées par le moteur SQL, pas par du code

L'index unique `(folderId, value)` + `OnConflictStrategy.IGNORE` **est** la règle « pas de
doublon par dossier ». Ne pas la réimplémenter par un `select` préalable : deux frames
analysées coup sur coup produiraient une course.

### La normalisation est faite à l'écriture

`ScanValue.normalize` (trim + espaces internes réduits) s'applique **à l'insertion**, pour
`scan_items` comme pour `reference_entries`. `markReference` retrouve sa ligne par égalité
stricte : une valeur de référence non normalisée en base ne passerait jamais au vert.

### Le code couleur de « Comparer » est imposé par l'utilisateur

**Seule la liste de référence change de couleur.** Elle naît **entièrement en rouge**
(présence à valider) et chaque entrée passe au **vert** quand elle est lue. Une valeur lue
qui ne figure pas dans la liste **n'est pas prise en compte** : rien n'est enregistré, aucun
compteur ne bouge, aucune ligne n'apparaît. Elle ne se signale plus : le bip grave a été
retiré par la décision 33, la vibration longue par la décision 39, et son bandeau gris
est à durée 0.

Le gris n'est donc **pas un état** : il n'habille que des bandeaux neutres et transitoires.

### Un signal veut dire « pris en compte », et rien d'autre

Depuis la décision 33, **seul un scan réussi s'entend** ; depuis la décision 39, **lui
seul vibre aussi** (valeur enregistrée, référence passée au vert, article perçu ou
réintégré). Un doublon, une entrée déjà validée, une lecture hors liste ou un refus du
suivi ne font rien : ni son, ni vibration — `ScanFeedback` n'a plus que `success()`.
Règle de l'utilisateur : une lecture qui ne change rien ne fait rien. Ne remettre aucun
signal sur une lecture sans effet sans sa demande ; `ScanFeedbackSilenceTest` le garde.

### Le langage n'est pas le levier de l'OCR

La reconnaissance est déjà du code natif C++ (ML Kit) ; le Kotlin ne fait que trier le
texte rendu, en 19 microsecondes par image sur des centaines de millisecondes. Mesuré le
2026-11-09 (décision 35, `outils.md` § 2 bis) : un moteur OCR en Rust est 1,6 fois plus
lent que ML Kit à précision égale, et réécrire le tri en Rust ferait gagner 0,005 % du
temps d'une image. Ne pas rouvrir ce chantier sans une mesure nouvelle — sur le S25, par
le banc `ocrbench/`. Ce qui pèse vraiment, c'est la résolution d'analyse, et le 720p
actuel est le meilleur compromis mesuré.

### Un nom ne s'écrit jamais sans son mouvement

Depuis la décision 36, chaque numéro peut porter un nom (`scan_items.assignedName`,
« qui a quoi ») ; depuis la décision 38, ce nom est **celui qui détient l'article** :
nommé = perçu, sans nom = en stock. Il s'écrit par quatre chemins — le scan du suivi, la
main de l'utilisateur, un `.csv` importé, un dossier reçu d'un autre téléphone — et
**toujours avec sa ligne du journal**, dans la même transaction (`MovementDao.move`,
ou `ShareDao` pour un dossier créé d'un fichier, reçu ou fusionné). Ne jamais écrire
`assignedName` autrement.
Remplir un dossier et Comparer ne connaissent toujours que les numéros — limite posée
par l'utilisateur. Le nom est mis en forme à l'écriture (`AssignedName.normalize`),
comme les valeurs. Un import montre toujours son résumé avant d'écrire, et un numéro du
fichier absent du dossier n'y entre pas.

### Le suivi : le journal ne s'efface pas, un refus ne fait rien

Perception et réintégration (décision 38, `workflow.md` § 4 bis) sont une troisième
destination du scan, sur le même chemin critique : `StockEngine` tranche en mémoire,
l'écriture suit. Règles de l'utilisateur, à ne pas assouplir sans lui :

- **le journal (`movements`) ne se corrige pas et ne s'efface pas** — aucune requête de
  mise à jour ni de suppression ; une erreur se rattrape par le mouvement inverse ;
- **le nom est obligatoire en perception** : rien ne se lit tant qu'il n'est pas donné ;
- **un article déjà perçu ne change pas de main**, il doit d'abord rentrer ;
- **un refus ne fait rien** : ni son, ni vibration, ni bandeau ;
- **un numéro absent du dossier n'y entre que sur confirmation**, en perception seulement.

### Un dossier se rouvre dans son mode, avec sa formule

Depuis la décision 40, **l'écran de choix du mode ne reste que sous « Nouveau scan »**
(et la première fois d'une comparaison faite d'un fichier `.csv`). « Reprendre le
scan », Perception, Réintégration et « Lancer le scan » ouvrent la caméra dans le
dernier mode du dossier ou de la comparaison ; le mode s'affiche dans une pastille sous
le titre, qui ouvre le menu des quatre modes (`ui/scan/ModeChip.kt`). Règles, détaillées
dans `workflow.md` § 4 ter :

- **une formule par mode** et par dossier (`domain/scan/ScanMemoryResolver`) : changer
  de mode ne fait rien perdre, et la formule de l'OCR ne devient jamais un filtre de
  codes ;
- **pas de filtre caché** : là où l'écran ne montre pas de formule (`hasFormula` faux —
  NFC, codes en suivi ou en comparaison), rien ne s'applique et rien ne s'efface ;
- **changer de mode rouvre l'écran** (`Routes.scanAgain`), il ne change pas de mode à
  chaud : un analyseur neuf par mode, le chemin critique du scan n'est pas touché ;
- retenir la formule est une écriture à part, jamais sur le chemin d'une lecture.
- **deux écrans de scan coexistent un instant** : au changement de mode, le nouveau
  est composé avant le retrait de l'ancien. Ce qu'un écran de scan pose sur un objet
  partagé (la veille de la fenêtre, la caméra) doit survivre au départ d'un autre —
  `ScreenAwake` compte ses porteurs, `CameraPreview` ne délie en sortant que ses propres
  cas d'usage, jamais `unbindAll()`. Gardé par `ScanScreenReplacementTest` et par
  `verif-suivi/`.

Ne pas remettre d'écran de choix devant un dossier sans demande de l'utilisateur.

### La base ne se vide jamais pour une mise à jour

La base est en version 4 depuis la 1.15. Toute évolution du schéma passe par une
migration écrite dans `ScanListDatabase.MIGRATIONS`, sans repli destructif, et par
`DatabaseMigrationTest` : les dossiers du téléphone sont les seules copies.

### Internet ne sert qu'à la mise à jour

L'application reste utilisable hors-ligne de bout en bout. `update/UpdateRepository` est
le seul code qui ouvre une connexion à Internet, vers GitHub uniquement (décision 34) ; il
échoue en silence sans réseau. Depuis la décision 46, la seule autre connexion est la
liaison **locale** entre deux téléphones qui se partagent un dossier
(`share/PhoneLink`, services Google « Appareils à proximité » : Bluetooth puis Wi-Fi
direct), jamais Internet. Rien ne doit jamais s'afficher par-dessus la caméra : la fenêtre de
mise à jour n'apparaît que sur les trois onglets. Rien ne s'installe sans un appui, et
c'est Android qui installe.

Depuis la décision 41, **l'application cherche sa mise à jour à chaque ouverture et à
chaque retour dessus**, sans délai, et « Plus tard » ne vaut que jusqu'au retour
suivant — demandé par l'utilisateur après qu'une version publiée dans la journée ne lui
a pas été proposée. Ne remettre ni cadence ni mémoire de « Plus tard » sans lui ;
`UpdateViewModelTest` et `UpdateHostTest` le gardent. Limite connue : une requête à
l'API de GitHub par ouverture, soixante par heure et par adresse sans compte
(`plan-suivimat.md` § 0).

### Le partage : un QR code relie, rien ne s'écrit avant le résumé

Depuis les décisions 44 à 47 (1.19), un dossier, ou une comparaison depuis Comparer,
passe d'un téléphone à l'autre. Règles de l'utilisateur, détaillées dans
`workflow.md` § 4 quater :

- **le QR code ne porte pas le dossier** (« le QR Code est un système de liaison ») :
  un jeton tiré au hasard et le nom ; le dossier passe ensuite par la liaison ;
- **rien n'est écrit sur le téléphone qui reçoit avant « Importer » ou « Valider »** ;
  une liaison coupée ne laisse rien ;
- **un nom déjà pris fait choisir** : nouveau dossier à côté (« (2) ») ou fusion, rien
  de coché d'avance ; en fusion, le dernier mouvement gagne et le journal ne fait que
  s'allonger ; dans une comparaison, ce qui est vert d'un côté passe au vert ;
- deux versions qui ne se comprennent pas se le disent : changer le format, c'est
  monter `ShareInvites.VERSION` et `ShareCodec.FORMAT_VERSION`.

La liaison elle-même ne s'essaie que sur deux vrais téléphones : `ShareFlowTest`
simule les deux téléphones (vrais ViewModels, deux bases) avec un « air » à la place de
la radio, et des règles faussées exprès y échouent.

### Une formule OCR garde ce qui est entre parenthèses

Depuis la décision 42, « Tout » (le choix d'office de « Groupe capturé ») garde **ce qui
est entre parenthèses, mis bout à bout** : `\b(M)\s*(\d{4})\b` enregistre « M4821 » que
l'étiquette porte « M 4821 » ou « M4821 ». Sans parenthèses, toute la correspondance,
comme avant ; « 1 », « 2 »… gardent un seul groupe. Seules les parenthèses les plus
extérieures comptent, un groupe qui n'a rien capturé est sauté, et une lecture qui ne
laisse rien à garder ne donne rien. Revers accepté par l'utilisateur : un « ou » entre
parenthèses ne garde que son contenu, il s'écrit `(?:…)` pour ne pas compter. Tout vit
dans `RegexRuleEngine.extract`, sur le chemin critique : pas de suspension, pas
d'allocation au-delà d'un `StringBuilder` par correspondance. `RegexRuleEngineTest` et
`ScanMemoryViewModelTest` le gardent. Le filtre des codes (QR, code-barres) n'est pas
concerné : il valide la valeur entière.

### La vérification par consensus protège du bruit optique, pas la fonction Comparer

En scan de dossier (OCR, QR Code, code-barres), une valeur n'est enregistrée qu'après avoir
été lue identique **3 fois** (QR/code-barres) ou **5 fois** (OCR) — `ScanConsensus`. Depuis
la décision 38, le scan du suivi y passe aussi, avec l'accord de l'utilisateur. Cette
portée reste **volontairement limitée** : la fonction Comparer garde son verdict sur une seule
lecture, et le mode NFC n'est pas concerné (pas de bruit optique). Ne pas étendre ce
comportement sans validation explicite de l'utilisateur (décision 19 de `contexte.md`).

### Les cas d'erreur : ne rien faire

Décodage échoué, valeur vide, texte illisible → aucun message, aucun enregistrement, le
scan continue. Cette règle vient de l'utilisateur et remonte jusque dans le moteur
(`CompareOutcome.Ignored`, `ScanRecordResult.Ignored`).

---

## Conventions d'écriture

- **Interface intégralement en français, avec les accents**, et **toujours** via
  `strings.xml`. Un ViewModel porte un `@StringRes`, jamais un texte. Les messages de la
  JVM qui ne sont pas localisables (`PatternSyntaxException`) sont traduits à la main dans
  `RegexRuleEngine`.
- **Code et commentaires sans accents**, pour éviter tout aléa d'encodage entre les outils.
  L'accentuation est réservée aux ressources et aux fichiers `.md`.
- **Les commentaires expliquent le pourquoi**, jamais le quoi. Un commentaire qui
  paraphrase la ligne suivante est du bruit ; un commentaire qui dit « `clipToBounds`
  obligatoire, sinon `PreviewView` déborde par-dessus la liste » sauve une heure.
- **Les tests sont nommés en français**, en phrase, entre backticks — ils se lisent comme
  une spécification : ``fun `un element jamais lu reste rouge`()``.
- La logique testable est **extraite dans `domain/`**. C'est ce qui a motivé l'existence de
  `FolderSearch` et `NfcValue` : l'IME de l'émulateur ne permettant pas de tester la saisie,
  et l'émulateur n'ayant pas de puce NFC, cette logique est sortie du ViewModel / du SDK
  Android pour rester testable en JVM pur.

---

## Vérification : les tests ne suffisent pas

Chaque phase est validée **sur émulateur**, écran par écran, jusqu'au fichier produit
lorsqu'il y en a un. Plusieurs défauts réels n'ont été trouvés que comme ça : le
débordement de `PreviewView`, la chasse fixe qui contaminait tous les champs de saisie, le
snackbar en violet Material hors charte.

**Sans émulateur du tout, un écran se voit quand même** (depuis le 2026-12-02) : les
tests Robolectric le dessinent en PNG sous `app/build/captures/`
(`capture/FolderCapturesTest`), à la taille du téléphone de référence — 384 dp, police à
115 %, mesures dans `consignes/outils.md` § 1 bis, à reprendre pour tout aperçu. Limites
dans `outils.md` § 6 quater.

**Sans poste Windows, un émulateur existe quand même** (depuis le 2026-11-09) : les
machines de GitHub Actions donnent accès à KVM, ce qu'une session cloud n'a pas. Un
workflow y démarre un émulateur Android 14, y installe l'APK et pilote l'écran par
`adb` ; `uiautomator dump` rend les textes affichés, que la session relit dans le journal
du run. Quatre exemples à reprendre : `verif-maj/` (parcours d'écrans, voir `ui.py`),
`verif-noms/` (base de la version précédente, captures d'écran rendues dans le journal),
`verif-suivi/` (même principe, pour le suivi) et `ocrbench/` (test instrumenté). Méthode
et pièges : `consignes/outils.md` § 6 bis.

**Un écran de caméra ne se juge pas à ses textes** : un aperçu noir se lit comme un
aperçu vivant. `verif-suivi/` demande donc au téléphone lui-même (`dumpsys`) si
l'application tient la caméra ouverte et si la fenêtre interdit la veille, sur un
émulateur à caméra simulée ; c'est ainsi qu'un défaut du changement de mode a été vu
avant la livraison de la 1.15. Il sait aussi rejouer son parcours sur un code plus
ancien (entrée `app_ref`), pour montrer qu'un contrôle voit le défaut qu'il garde.

`consignes/workflow.md` § 8 donne la méthode complète sur le poste (découverte du display,
injection de données en base par `run-as` + `sqlite3`). Trois pièges à connaître :

| Piège | Symptôme | Remède |
|---|---|---|
| Display secondaire | les taps « ne font rien » | redécouvrir le `displayId` à chaque boot, `adb shell input -d <id> tap` |
| Git Bash réécrit les chemins distants | `secure_mkdirs() failed` sur `/data/local/tmp` | préfixer par `MSYS_NO_PATHCONV=1` |
| Journal WAL | la base rapatriée ne contient pas les écritures récentes | rapatrier aussi `-wal` et `-shm` |

**Le décodage réel d'un code, d'une étiquette ou d'un tag NFC n'a jamais pu être exercé** :
la scène virtuelle de l'émulateur ne contient ni code ni texte lisible, et les AVD
standards n'émulent pas de puce NFC — `NfcAdapter.getDefaultAdapter` y renvoie `null`, ce
qui n'exerce que le chemin de repli (`NfcScanSurface`), pas la lecture elle-même. De même,
les seuils du consensus (3/5, TTL 800 ms) ne sont couverts qu'en test unitaire (temps
simulés). Cette validation ne peut se faire que sur le Galaxy S25.

---

## État d'avancement

Phases 0 à 9 terminées : scan des quatre modes (OCR, QR Code, code-barres, NFC/RFID
ajouté après la phase 8), formules regex OCR à la volée (étendues au filtre de conformité
QR/code-barres, avec un générateur de formules à partir d'un exemple, sans IA — décision
25), vérification par consensus contre les erreurs optiques, dossiers, export `.csv` par
mail, fonction Comparer complète, finitions de la phase 9 (permission caméra bloquée,
rotation suivie par l'analyse, OCR au repos hors capture, icône à thème). Depuis la 1.12
(2026-11-09) : **son réservé aux scans réussis** (décision 33) et **mise à jour intégrée
par les releases GitHub** (décision 34, phase 12 de `workflow.md`) ; moteur OCR comparé
à un moteur en Rust sur émulateur et **conservé** (décision 35, phase 13). Depuis la
1.13 (2026-12-02) : **noms attribués aux numéros, « qui a quoi », avec import depuis un
.csv** (décision 36, phase 14) et texte des boutons en demi-gras (décision 37). Depuis
la 1.14 (2026-12-02) : **suivi d'un dossier, perception et réintégration, avec journal
des mouvements et export de l'inventaire et du journal** (décision 38, phase 15), et
**plus aucune vibration sur une lecture sans effet** (décision 39). Depuis la 1.15
(2026-12-02) : **chaque dossier retient son mode et sa formule, la caméra s'ouvre sans
écran de choix** (décision 40, phase 16). Depuis la 1.16 (2026-12-02) : **la mise à
jour se cherche à chaque ouverture** (décision 41, phase 17). Depuis la 1.17
(2026-12-04) : **une formule OCR garde ce qui est entre parenthèses, mis bout à bout**
(décision 42, phase 18). Depuis la 1.18 (2026-12-05) : **nouveau logo, la liste qui passe
au vert, en vectoriel** (décision 43, phase 20 ; source `docs/logo/suiviemat.svg`).
Depuis la 1.19 (2026-12-05) : **import d'un dossier depuis l'onglet Dossiers, et partage
d'un dossier ou d'une comparaison entre deux téléphones par QR code** (décisions 44 à
47, phase 21). Depuis la 1.20 (2026-12-24) : **les deux derniers numéros scannés
restent toujours visibles** (décision 48, phase 22). Nombre
de tests et état de la chaîne : tableau du § 8 de `consignes/outils.md`, qui fait foi. **Piège de navigation** : une route fixe ne doit
jamais correspondre au modèle d'une autre (`scan/new` ouvrait l'écran `scan/{mode}`,
correctif 1.9) — `RoutesTest` le vérifie. Aucune coquille ne subsiste dans l'application.

**Refonte de l'interface terminée** (décision 27, phase 11 de `workflow.md`, non vérifiée
sur téléphone) : style
« Bleu de travail » appliqué à tous les écrans (étape 1/7), puis le menu principal
remplacé par une **barre de navigation** en bas (Dossiers · Comparer · Nouveau scan),
l'application s'ouvrant sur Nouveau scan (étape 2/7, décision 28), et le choix du
mode présenté par échantillon d'étiquette dessiné (étape 3/7), et l'écran de scan à
caméra pleine hauteur avec tiroir des résultats et formule en pastille (étape 4/7,
décision 29), puis les dossiers rangés par date avec une fiche centrée sur « Reprendre
le scan » (étape 5/7), et l'onglet Comparer en liste par date portant l'avancement des
comparaisons, enfin reprenables (étape 6/7, décision 30), enfin les fenêtres de
formules où l'on coche avant de valider par un seul bouton (étape 7/7, décision 31).
Chaque étape a proposé cinq variantes à l'utilisateur sur le canevas de maquettes.
Conventions du
style : en-tête bleu via `ScanListScaffold` (jamais de `TopAppBar`), compteur dans
l'en-tête (`headerTrailing` / `headerBottom`), boutons via `PrimaryButton` /
`SecondaryButton`, valeurs en `ScanValueTextStyle`, formules en `PatternTextStyle`,
feuilles via `SheetHeader` / `SheetActionBar` / `ChoiceRow` (`ui/scan/FormulaSheetParts.kt`).

Reste la phase 10 (test terrain sur le S25) — voir le tableau § 6 de
`consignes/workflow.md`, qui fait foi. Ce que seul le téléphone peut montrer tient dans
une liste unique, la **recette** du § 6 bis du même fichier : tout point livré « non
vérifié sur téléphone » y entre, et n'en sort que sur le mot de l'utilisateur.

> **Avant toute distribution aux magasiniers**, dérouler la liste du § 0 de
> `consignes/plan-suivimat.md` — en tête : **créer la clé de signature de release**,
> reportée volontairement par l'utilisateur jusqu'à ce moment-là.
