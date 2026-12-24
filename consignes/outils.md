# Outils — ScanList

> **Fichier de mémoire longue durée.** Inventaire des technologies et librairies du projet.
> À mettre à jour **à chaque ajout, suppression ou montée de version d'une dépendance**.
>
> Dernière mise à jour : 2026-12-04 — *Parenthèses d'une formule OCR : tests et vérification
> sur émulateur (§ 8) ; mise à jour cherchée à chaque ouverture : tests,
> vérification sur émulateur et deux pièges (§ 6 bis, § 6 quater, § 8) ;
> vérification du suivi sur émulateur, caméra et
> veille lues sur le téléphone, rejeu sur un code plus ancien (§ 6 bis), tests du suivi,
> du silence des lectures sans effet, de la mémoire du scan et du remplacement d'un
> écran de scan, deux pièges de Robolectric (§ 6 quater), état de la chaîne en 1.15
> (§ 8)*

---

## 1. Environnement de développement (vérifié sur le poste)

| Élément | Valeur détectée | Chemin |
|---|---|---|
| OS | Windows 11 Home (10.0.26200) | — |
| IDE | Android Studio | `C:\Program Files\Android\Android Studio` |
| JDK | OpenJDK 21.0.8 (JetBrains Runtime) | `C:\Program Files\Android\Android Studio\jbr` |
| Android SDK | `platforms/android-36` | `%LOCALAPPDATA%\Android\Sdk` |
| Build-tools | 35.0.0 et 36.1.0 | idem |
| Émulateur | présent (`emulator`, `system-images`) | idem |
| Gradle | **absent du PATH** → utiliser le *Gradle Wrapper* (`gradlew.bat`) | généré par le projet |

> ⚠️ `java` n'est pas dans le PATH système. Les builds en ligne de commande doivent
> définir `JAVA_HOME` sur le JBR d'Android Studio, ou passer par `local.properties` /
> l'IDE. Voir `workflow.md` § Build.

## 1 bis. L'écran du téléphone de référence (mesuré le 2026-12-02)

Mesuré sur une capture d'écran du Galaxy S25 envoyée par l'utilisateur (1080 × 2340 px),
en confrontant la position des blocs et la hauteur des caractères aux valeurs du code :

| Réglage | Valeur | Ce que cela change |
|---|---|---|
| Largeur | **384 dp** (densité 2,8125, soit 450 dpi) | et non les 360 dp d'un téléphone « par défaut » |
| Taille de police | **115 %** | mise à l'échelle **non linéaire** d'Android 14 : 14 sp → 16,4 dp, 19 sp → 20,8 dp, 25 sp → 26 dp, 30 sp et plus inchangés |
| Thème | sombre | |
| Barre d'état | 32,4 dp | |

**Tout aperçu d'écran se dessine à ces mesures**, et tout texte nouveau s'y mesure : à
115 %, un numéro de 21 caractères en chasse fixe de 14 sp fait 207 dp, il ne tient pas à
côté d'une heure sur une ligne de 316 dp. Le rendu Robolectric (§ 6 quater) et la
vérification sur émulateur (`verif-noms/`) reprennent ces réglages.

## 2. Choix de stack — décision et justification

| Besoin | Techno retenue | Pourquoi ce choix |
|---|---|---|
| Langage | **Kotlin** | Standard Android, coroutines natives pour le pipeline caméra |
| UI | **Jetpack Compose + Material 3** | Écrans à état réactif ; l'aperçu regex en direct et le passage rouge → vert de la liste de référence se recomposent naturellement |
| Caméra | **CameraX** | Gère les spécificités constructeur (Samsung), `ImageAnalysis` avec back-pressure = indispensable au scan à la chaîne |
| Codes 1D/2D | **ML Kit Barcode Scanning** (modèle *bundled*) | Multi-codes par frame en une passe, filtrage strict par format = base du mode exclusif QR / Code-barres. Bundled ⇒ **fonctionne hors-ligne dès l'installation** |
| OCR | **ML Kit Text Recognition v2** (script latin, *bundled*) | Meilleur compromis vitesse/précision sur flux vidéo, hors-ligne |
| Base de données | **Room** (SQLite) | Contrainte d'unicité SQL `(folderId, value)` ⇒ la déduplication par dossier est garantie par le moteur, pas par du code applicatif. `Flow` pour l'affichage temps réel de la liste pendant le scan |
| Préférences | **DataStore (Preferences)** | Destinataire mail par défaut, objet, dernier mode de scan, dernière regex utilisée |
| Navigation | **Navigation Compose** | Traduction directe de la hiérarchie de menus imposée |
| Injection | **Hilt** | Câblage ViewModels / DAO / analyseurs caméra |
| Asynchrone | **Coroutines + Flow** | — |
| Partage de fichier | **FileProvider** + `Intent.ACTION_SEND` | Export mail sans stocker d'identifiants |
| CSV | **Implémentation interne** (`CsvCodec`) | Le besoin (RFC 4180 : guillemets, virgules, retours ligne, BOM UTF-8 pour Excel FR) est trop simple pour justifier une dépendance externe |

### Alternatives écartées

- **ZXing** au lieu de ML Kit → moins bon en basse lumière et pas d'OCR ; ML Kit couvre les deux besoins avec la même API caméra.
- **Flutter / React Native** → l'utilisateur demande explicitement du **natif**, et le pipeline `ImageAnalysis` temps réel est plus fiable en natif.
- **ML Kit *unbundled*** (via Google Play Services) → APK plus léger (~4 Mo gagnés) mais téléchargement du modèle au premier lancement : incompatible avec l'exigence hors-ligne.
- **DataStore seul, sans Room** → pas de contrainte d'unicité ni de requêtes ; rejeté.
- **Apache Commons CSV** → dépendance lourde pour un encodage trivial.
- **Moteur OCR en Rust (`ocrs`) ou traitement réécrit en Rust** → mesurés le 2026-11-09,
  plus lents ou sans gain perceptible : voir § 2 bis.

## 2 bis. Moteur de lecture OCR : faut-il le réécrire en Rust ? (mesuré le 2026-11-09)

Question de l'utilisateur : *le moteur de lecture OCR serait-il plus performant s'il était
codé en Rust, ou dans un autre langage ?* **Réponse mesurée : non. Rien n'est changé dans
l'application**, c'est la combinaison actuelle qui sort la plus efficiente.

**Ce qu'il faut savoir d'abord** : la reconnaissance n'est pas écrite en Kotlin. C'est
ML Kit, une bibliothèque native **C++** de Google (`libmlkit_google_ocr_pipeline.so`,
11 Mo, modèles quantifiés de 1 Mo). Le Kotlin de l'application ne fait que lui passer
l'image, puis trier le texte rendu (formule, consensus, anti-rebond). « Passer en Rust »
recouvre donc deux choses distinctes, mesurées toutes les deux par le banc `ocrbench/`
(workflow *Banc OCR sur emulateur*, exécution n° 4, émulateur Android 14 x86_64 à
4 cœurs, application non debuggable et compilée à l'avance, 32 étiquettes dessinées).

**1. Remplacer ML Kit par un moteur écrit en Rust** (`ocrs` 0.14, le moteur OCR
entièrement en Rust le plus abouti), les deux alternés passe après passe sur chaque
image en 720p :

| Moteur | Langage | Temps par image (médiane · p90) | Lectures justes | Fausses | Sans lecture | Poids dans l'APK arm64 |
|---|---|---|---|---|---|---|
| **ML Kit** (actuel) | C++ | **355 ms** · 439 ms | 25 / 32 | **0** | 7 | 12,0 Mo |
| ocrs | Rust | 589 ms · 676 ms | 26 / 32 | 1 | 5 | 18,3 Mo (bibliothèque 6,6 + modèles 11,7) |

Image par image, ocrs met de **1,23 à 1,98 fois** le temps de ML Kit (médiane ×1,64) :
il n'est plus rapide sur **aucune** des 32. La précision est la même à une étiquette
près, mais ocrs rend une lecture fausse (`14290` pour `14190`) là où ML Kit ne lit rien
— et une lecture fausse est pire qu'une absence de lecture. Il pèserait 6 Mo de plus, ne
connaît pas les lettres accentuées, et son seuil de détection d'origine ne lit rien avec
les modèles publiés (il a fallu le relever de 0,2 à 0,5, réglage fait en sa faveur).

**2. Réécrire en Rust le traitement Kotlin de l'application** (`RegexRuleEngine.extract`,
`ScanConsensus`, `ScanDebouncer`), porté ligne à ligne et appelé par JNI ; le banc
vérifie d'abord que les deux versions rendent les mêmes valeurs sur les 192 images :

| Variante | Temps par image | Part d'une lecture ML Kit (368 ms) |
|---|---|---|
| **Kotlin** (actuel) | 18,9 µs | 0,005 % |
| Rust, un appel JNI par image | 1,41 µs | 0,0004 % |
| Rust, calcul seul (borne basse) | 0,62 µs | 0,0002 % |

Le Rust est bien 13 fois plus rapide — sur une étape qui pèse **cinq cent-millièmes** du
temps d'une image. Gain réel : 17 microsecondes par image, soit une dizaine de
millisecondes par minute de scan à dix images par seconde. En échange : une chaîne de compilation Rust et un NDK dans le projet,
un pont JNI, et un second dialecte de regex (celui de Rust n'a ni référence arrière ni
assertion avant / arrière, que les formules de l'utilisateur ont le droit d'employer).

**3. Ce qui fait vraiment varier le temps : la taille de l'image**, pas le langage.
ML Kit aux trois résolutions, alternées :

| Résolution d'analyse | Temps par image (médiane) | Lectures justes | Fausses |
|---|---|---|---|
| 540p | 342 ms | 21 / 32 | 1 |
| **720p** (actuelle, `STANDARD_ANALYSIS_RESOLUTION`) | 372 ms | **25 / 32** | **0** |
| 1080p | 425 ms | 25 / 32 | 1 |

Descendre à 540p ferait gagner 8 % et perdre quatre lectures ; monter à 1080p coûterait
14 % sans rien lire de plus. **Le 720p actuel est le bon réglage.**

**Limites de cette mesure, à ne pas oublier** :

- **Un émulateur x86_64 n'est pas le Galaxy S25** (arm64). Les temps absolus ne se
  transposent pas ; les écarts donnent un ordre de grandeur. Le banc se relance tel quel
  sur le téléphone (`ocrbench/README.md`), c'est la mesure qui ferait foi.
- **Les étiquettes sont dessinées**, pas photographiées.
- **Mesurer deux moteurs l'un après l'autre est un piège** : au premier passage
  (exécution n° 3), ML Kit, mesuré en premier sur un émulateur tout juste démarré,
  sortait à 561 ms et paraissait plus lent qu'ocrs (492 ms). L'émulateur avait une charge
  moyenne de 16 au démarrage. Le banc attend désormais qu'elle retombe et alterne les
  moteurs sur chaque image : c'est cette version qui fait foi.
- Aucun autre moteur n'a été mesuré. Tesseract (C++) est connu pour être plus lent et
  moins robuste que ML Kit sur des photos ; il n'apporterait pas une autre conclusion.

**Ne pas rouvrir ce chantier sans une mesure nouvelle** (sur le S25, ou avec un moteur
qui n'existait pas le 2026-11-09).

## 3. Configuration du projet

| Paramètre | Valeur |
|---|---|
| `applicationId` | `com.suiviemat.app` (depuis le 2026-09-25, décision 23 — était `com.scanlist.app`, identifiant de l'application indépendante ScanList) |
| Nom affiché (`app_name`) | `SuivieMAT` (depuis le 2026-09-25 — était `ScanList`) |
| *namespace* Kotlin | `com.scanlist.app`, **volontairement inchangé** : ne détermine ni l'installation ni l'affichage, renommer le `package` de tous les fichiers source n'apporterait rien à la séparation des deux applications |
| `minSdk` | 26 (Android 8.0) |
| `targetSdk` / `compileSdk` | 36 |
| Build system | Gradle Kotlin DSL + `libs.versions.toml` (version catalog) |
| Processeur d'annotations | KSP (Room, Hilt) |
| Une seule Activity | `MainActivity` — navigation 100 % Compose |
| `abiFilters` | release : `arm64-v8a` · debug : `arm64-v8a` + `x86_64` — voir décision n° 10 de `contexte.md`. Propriété `-Papk.phoneOnly` : debug en `arm64-v8a` seul, utilisée par la CI pour l'APK déposé dans `release/` |
| Signature debug | `app/debug.keystore` versionnée (depuis le 2026-09-25), partagée par toutes les machines — voir § 6 bis. Publique : jamais pour un APK distribué |
| Java / Kotlin JVM target | 17 |

## 4. Dépendances

> Les numéros de version sont **centralisés dans `gradle/libs.versions.toml`**.
> **Versions figées et validées par un build réussi le 2026-08-20 :**
> Gradle 8.13 · AGP 8.13.2 · Kotlin 2.0.21 · KSP 2.0.21-1.0.28 · Hilt 2.52 · Room 2.6.1 ·
> Compose BOM 2024.09.00 · Navigation Compose 2.8.2 · CameraX 1.3.4 ·
> ML Kit barcode-scanning 17.3.0 · ML Kit text-recognition 16.0.1 · DataStore 1.1.1 ·
> Lifecycle 2.8.6 · Coroutines 1.8.1.
>
> Le wrapper Gradle a été repris du projet `AndroidStudioProjects/AstreTracker`,
> la distribution 8.13 étant déjà en cache local.

| Groupe | Artefact | Rôle |
|---|---|---|
| Compose | `androidx.compose:compose-bom` | Alignement des versions Compose |
| Compose | `androidx.compose.material3:material3` | Composants Material 3 |
| Compose | `androidx.compose.material:material-icons-extended` | Icônes des menus |
| Compose | `androidx.activity:activity-compose` | Hôte Compose + permissions |
| Compose | `androidx.lifecycle:lifecycle-viewmodel-compose` | ViewModels |
| Compose | `androidx.lifecycle:lifecycle-runtime-compose` | `collectAsStateWithLifecycle` |
| Navigation | `androidx.navigation:navigation-compose` | Arborescence de menus |
| CameraX | `androidx.camera:camera-core` | Cœur |
| CameraX | `androidx.camera:camera-camera2` | Implémentation Camera2 |
| CameraX | `androidx.camera:camera-lifecycle` | Liaison au cycle de vie |
| CameraX | `androidx.camera:camera-view` | `PreviewView` |
| ML Kit | `com.google.mlkit:barcode-scanning` | QR + codes-barres (bundled) |
| ML Kit | `com.google.mlkit:text-recognition` | OCR latin (bundled) |
| Services Google | `com.google.android.gms:play-services-nearby` **19.3.0** | Liaison entre deux téléphones (décision 46, 1.19) : Nearby Connections, Bluetooth puis Wi-Fi direct, sans Internet. **Pas plus récent** : la 19.4.0 et après sont compilées pour Kotlin 2.4 (« incompatible version of Kotlin… metadata is 2.4.0, expected 2.0.0 », vu le 2026-12-05 avec la 19.5.1) ; à revoir au passage de Kotlin |
| ZXing | `com.google.zxing:core` **3.5.4** | Dessiner le QR code d'un partage (la lecture reste à ML Kit) ; Java pur, Apache 2.0 |
| Room | `androidx.room:room-runtime` | Base SQLite |
| Room | `androidx.room:room-ktx` | Coroutines / Flow |
| Room | `androidx.room:room-compiler` (KSP) | Génération des DAO |
| DataStore | `androidx.datastore:datastore-preferences` | Préférences d'envoi |
| Hilt | `com.google.dagger:hilt-android` | Injection |
| Hilt | `com.google.dagger:hilt-compiler` (KSP) | Génération |
| Hilt | `androidx.hilt:hilt-navigation-compose` | ViewModels par destination |
| Coroutines | `org.jetbrains.kotlinx:kotlinx-coroutines-android` | Concurrence |
| Test | `junit:junit` | Tests unitaires (regex, CSV, déduplication, comparaison) |
| Test | `org.jetbrains.kotlinx:kotlinx-coroutines-test` | Tests de flux |
| Test | `androidx.room:room-testing` | Migrations |
| Test | `org.robolectric:robolectric` 4.14.1 | Android simulé sur la JVM des tests unitaires : migration de la base, import par le `ContentResolver`, rendu des écrans en PNG (§ 6 quater). **Tests seulement**, rien n'entre dans l'APK |
| Test | `androidx.test:core` 1.6.1 | `ApplicationProvider`, pour les tests Robolectric |
| Test | `androidx.compose.ui:ui-test-junit4` (BOM) | Règle Compose des tests de rendu d'écran ; `ui-test-manifest` existait déjà en debug |
| Test | `org.json:json` 20250517 | Implémentation de référence de `org.json`, **pour les tests unitaires seulement** : la classe fait partie d'Android, et `android.jar` n'en fournit que des coquilles vides sur la JVM. Sert à `ReleaseParserTest` (lecture de la release GitHub). Rien n'est ajouté à l'APK |

**Polices embarquées** (depuis le 2026-10-26, décision 27) — ce ne sont pas des
dépendances Gradle mais des fichiers du dépôt :

| Fichier | Police | Rôle | Licence |
|---|---|---|---|
| `app/src/main/res/font/source_sans_3.ttf` | Source Sans 3, variable (axe `wght`) | Toute l'interface | SIL OFL 1.1 — `app/src/main/assets/licences/source-sans-3-OFL.txt` |
| `app/src/main/res/font/source_code_pro.ttf` | Source Code Pro, variable (axe `wght`) | Valeurs scannées et formules regex | SIL OFL 1.1 — `app/src/main/assets/licences/source-code-pro-OFL.txt` |

Fichiers tirés de `github.com/google/fonts` (`ofl/sourcesans3`, `ofl/sourcecodepro`),
non modifiés, seulement renommés pour `res/font` (le nom « Source » est réservé par la
licence pour une version **modifiée**). Embarquées plutôt que téléchargées : l'application
est hors-ligne. Poids ajouté à l'APK : environ 0,85 Mo. Chaque graisse déclarée dans
`Theme.kt` règle l'axe `wght` du même fichier (minSdk 26 : les polices variables sont
prises en charge).

> **Piège des polices variables, corrigé en 1.13 (décision 37).** Jusqu'à la 1.12, les
> graisses passaient par `Font(resId, weight, variationSettings)` de Compose. Son
> chargeur (ui-text 1.7.2, `TypefaceCompatApi26`) règle l'axe `wght` avec un `Paint`
> **gardé d'un appel au suivant**, et `Paint.setFontVariationSettings` d'Android ne fait
> rien quand on lui redonne le réglage qu'il porte déjà. Conséquence : la deuxième
> police chargée avec une graisse donnée revient dans son instance par défaut, la plus
> fine. La chasse fixe en 600 puis Source Sans 3 en 600, et **tout le demi-gras de
> l'application — le texte des boutons — sortait en ExtraLight sur le téléphone**, sans
> erreur ni avertissement. Vu sur une capture de l'utilisateur le 2026-12-02 ; les deux
> bouts du mécanisme ont été relus dans le code compilé (Compose et Android 14), puis le
> défaut reproduit par `FontWeightsTest`. Correctif : `VariableFont` et
> `VariableFontLoader` (`Theme.kt`), un chargeur propre à l'application qui part d'un
> `Paint` neuf pour chaque graisse. **Ne pas revenir à `Font(resId, …,
> variationSettings)` avec deux fichiers variables** sans avoir vérifié que Compose a
> corrigé son chargeur — `FontWeightsTest` le dirait.

## 5. Permissions Android

| Permission | Usage | Obligatoire |
|---|---|---|
| `android.permission.CAMERA` | Scan QR / code-barres / OCR | ✅ Oui — demandée à l'exécution |
| `android.permission.VIBRATE` | Retour haptique du scan à la chaîne | ✅ Oui — normale, pas de prompt |
| `android.permission.NFC` | Scan NFC/RFID (`NfcAdapter.enableReaderMode`) | ✅ Oui — normale, pas de prompt |
| `android.permission.INTERNET` | Mise à jour intégrée (décision 34) : interroger l'API GitHub, télécharger l'APK. **Seul usage du réseau par le code de l'application** (`update/UpdateRepository`) | Normale, pas de prompt — depuis la 1.12 dans le manifeste de l'application ; **déjà présente avant dans l'APK**, voir ci-dessous |
| `android.permission.REQUEST_INSTALL_PACKAGES` | Ouvrir l'installateur d'Android sur l'APK téléchargé | Depuis la 1.12. Android demande à l'utilisateur de l'accorder (« installer des applications inconnues »), une fois, puis de confirmer chaque installation |
| `android.permission.ACCESS_NETWORK_STATE` | Aucun usage par l'application : apportée par ML Kit | Voir ci-dessous |
| Aucune permission stockage | Import CSV via `ACTION_OPEN_DOCUMENT`, export via `FileProvider` (Storage Access Framework) | — |
| `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` (Android 12+), `NEARBY_WIFI_DEVICES` (Android 13+) | Partage entre deux téléphones (décision 46, 1.19) : la liste de la documentation des services Google pour Nearby Connections, `BLUETOOTH_SCAN` et `NEARBY_WIFI_DEVICES` en `neverForLocation` | Demandées à l'exécution, seulement en partageant ou en recevant : une fenêtre « Appareils à proximité » (`NearbyPermissionGate`) |
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` (jusqu'à Android 12), `BLUETOOTH`, `BLUETOOTH_ADMIN` (jusqu'à Android 11), `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE` (jusqu'à Android 12) | Même liaison, sur les Android plus anciens | La position est demandée à l'exécution avant Android 12 ; les autres sont normales |

> `<uses-feature android:name="android.hardware.nfc" android:required="false" />` :
> un appareil sans puce NFC installe quand même l'application ; le mode NFC affiche
> alors un message au lieu de planter (voir `NfcScanSurface`).

> ⚠️ **L'APK a toujours déclaré des permissions réseau** — constat du 2026-11-09, qui
> corrige ce que ce fichier affirmait jusque-là (« aucune permission réseau n'est
> déclarée »). Le manifeste *écrit* de l'application n'en portait pas, mais le manifeste
> *fusionné* de l'APK, si : `aapt2 dump badging` sur l'APK 1.11 du 2026-10-28 (donc avant
> la mise à jour intégrée) liste `INTERNET` et `ACCESS_NETWORK_STATE`. Elles viennent de
> **ML Kit**, par ses dépendances `com.google.android.datatransport`
> (`transport-backend-cct`, `transport-runtime`) : c'est le canal par lequel ML Kit envoie
> à Google des statistiques d'utilisation quand le réseau est là. Le scan, lui, n'a
> besoin d'aucune connexion (modèles embarqués).
>
> **À retenir pour le dossier SuivieMAT** (`plan-suivimat.md`) : « l'application ne
> déclare aucune permission réseau » ne peut pas être dit à la DSI en l'état. Pour que
> ce soit vrai, il faudrait retirer ces deux permissions au niveau du manifeste
> (`tools:node="remove"`), ce qui coupe aussi la télémétrie de ML Kit — et, depuis la
> décision 34, la mise à jour intégrée. **Non fait : à arbitrer par l'utilisateur.**
>
> L'envoi mail reste délégué à une application tierce via Intent.

## 6. Dépôt et contrôle de version

Le projet est versionné avec Git et hébergé sur GitHub depuis le 2026-09-03 :
**https://github.com/JRRocks/ScanList** (branche `main`).

- Identité git configurée **localement au dépôt** (pas globalement) : `JRRocks` et une adresse
  `noreply` de GitHub. Dépôt public : jamais l'adresse personnelle, ni dans un commit ni dans
  un fichier (celle qui figurait ici a été retirée le 2026-11-09).
- `.gitignore` corrigé au passage : le motif `/build` hérité n'était ancré qu'à la racine
  et ne couvrait pas `app/build` (sorties de compilation, caches Kotlin, APK) — remplacé
  par `build/` pour couvrir tous les modules.
- Aucun secret dans le dépôt : `local.properties` (chemin du SDK) reste ignoré, aucun
  keystore ni fichier `google-services.json` dans le projet.
- Poussée initiale : 87 fichiers, commit unique reprenant l'état des phases 0 à 8.

Pour continuer le travail depuis une session Claude Code cloud (claude.ai/code, web ou
mobile) plutôt qu'en local : connecter le compte GitHub `JRRocks` dans l'interface
claude.ai/code, puis sélectionner le dépôt `ScanList`. Les changements faits en local
doivent être poussés (`git push`) pour rester synchronisés avec le cloud, et
inversement.

## 6 bis. Intégration continue — compiler sans poste Windows

Workflow **`.github/workflows/build-debug-apk.yml`**, ajouté le 2026-09-05 et complété
le 2026-09-15. Branches déclenchantes : `claude/init-xyw7gc` et, depuis le 2026-09-24,
`claude/remove-scanlist-history-a5bqzh` (branche de l'étude SuivieMAT).

> ⚠️ **Sur le dépôt `JRRocks/SuivieMAT`, le push ne déclenche pas le workflow**
> (constaté le 2026-09-24 : aucune exécution après un push sur une branche
> déclenchante). **Le lancement manuel fonctionne** (vérifié le 2026-09-25) : onglet
> *Actions › Build debug APK › Run workflow* en choisissant la branche, ou depuis une
> session cloud par l'outil GitHub `actions_run_trigger` (`run_workflow`, `ref` = la
> branche). Actions n'est donc pas désactivé ; seul le déclenchement au push fait défaut.
>
> **Mise à jour du 2026-10-26** : le push déclenche désormais le workflow (exécutions
> n° 8 du 2026-10-10 et n° 10 du 2026-10-26, `event: push`). Le 2026-10-26, cette
> exécution **et** le lancement manuel fait juste après (n° 11) ont échoué en quelques
> secondes **sans qu'aucune machine leur soit attribuée** (`runner_id` 0, aucune étape
> exécutée, journaux introuvables). Cause probable : un blocage du compte GitHub
> (quota de minutes ou de stockage Actions, facturation), pas le code — la même
> compilation passe en session cloud. Dernière compilation réussie sur GitHub : n° 9 du
> 2026-10-10. À vérifier par l'utilisateur dans les réglages de facturation de son
> compte. En attendant, l'APK se compile en session cloud (§ 6 ter) avec
> `-Papk.phoneOnly` : même signature (clé de debug versionnée), donc installable
> par-dessus la version déjà présente sur le téléphone.
>
> **Mise à jour du 2026-10-27** : le dépôt est passé **public** (décision de
> l'utilisateur), ce qui rend les minutes Actions gratuites. La compilation sur GitHub
> refonctionne : exécution n° 13 (`event: push`, commit `8d7dfb7`, APK 1.7) réussie en
> 5 minutes, APK déposé dans `release/` par la CI (commit `2822bf6`). Une session cloud
> peut donc de nouveau pousser sans `[skip ci]` et laisser la CI produire l'APK ; un
> push dont le **dernier** commit porte `[skip ci]` n'en lance aucune.

**Dépôt de l'APK dans `release/`** (depuis le 2026-09-25, à la demande de l'utilisateur,
qui n'a pas toujours d'ordinateur sous la main) : après tests et compilation, le
workflow copie l'APK dans `release/SuivieMAT-debug.apk` de la branche compilée, avec
`release/SuivieMAT-debug.txt` (commit source, date, SHA-256), et pousse ce commit
(`permissions: contents: write`). Un push fait avec `GITHUB_TOKEN` ne relance pas de
run, et `paths-ignore: release/**` double la garde. L'APK est compilé avec
`-Papk.phoneOnly` : arm64 seul (≈ 39 Mo au lieu de 57), parce que chaque version reste
dans l'historique git. **Depuis le 2026-10-28 (1.10), c'est l'APK `optimise`**
(`assembleOptimise`, voir § 7) et non plus le debug : même clé, il s'installe par-dessus
les précédents sans perte de données ; le nom `SuivieMAT-debug.apk` est conservé pour
que le lien de sa page GitHub ne change pas. Il se télécharge depuis la page du fichier sur GitHub, depuis le
téléphone. Mode d'emploi pour l'utilisateur : `release/LISEZMOI.md`.

**Release GitHub par version** (depuis le 2026-11-09, 1.12, décision 34) : la même
compilation publie une release `v<versionName>` portant l'APK sous le nom
`SuivieMAT-<version>-arm64-v8a.apk` (`gh release create`, jeton du run, étiquette posée
sur le commit compilé). C'est elle que lit la mise à jour intégrée de l'application
(`https://api.github.com/repos/JRRocks/SuivieMAT/releases/latest`).

- **Une release n'est jamais remplacée.** Si `v<versionName>` existe déjà, l'étape
  s'arrête sur un avertissement (`::warning::`) et la compilation n'est pas publiée :
  deux APK différents sous le même numéro ne se distingueraient plus, et un téléphone
  déjà à cette version ne verrait jamais le second. **Monter `versionCode` et
  `versionName` à chaque version livrée.** `release/` reçoit l'APK dans tous les cas.
- **Seule la branche de travail publie** (`BRANCHE_DES_RELEASES`, en tête du job) : une
  release est proposée à tous les téléphones, une compilation lancée à la main ailleurs
  ne doit pas y arriver. À changer avec la liste `branches:` si le travail se déplace.
- La version est lue **dans l'APK** (`aapt2 dump badging`), pas dans le fichier de build.
- Le texte de la release vient de `.github/release-notes.md` (accents permis, à la
  différence d'un script).
- Le nom porte l'architecture : l'application choisit l'APK de son appareil
  (`UpdateResolver.pickAsset`), ou un APK sans architecture dans son nom (universel).
- L'étape est tentée même si le dépôt dans `release/` a échoué (`!cancelled()`).

**Quatre workflows de mesure et de vérification**, les deux premiers ajoutés le
2026-11-09, les deux suivants le 2026-12-02. Ils ne produisent aucun APK et n'écrivent rien
dans la branche ; `build-debug-apk.yml` ignore leurs dossiers (`paths-ignore`), un
changement qui ne touche qu'eux ne recompile donc pas l'APK :

| Workflow | Dossier | Rôle |
|---|---|---|
| `ocr-bench.yml` — *Banc OCR sur emulateur* | `ocrbench/` | Compare les moteurs de lecture OCR, voir § 2 bis |
| `verif-mise-a-jour.yml` — *Verification de la mise a jour sur emulateur* | `verif-maj/` | Déroule la mise à jour intégrée de bout en bout : une « version 0.1 » du code de la branche voit la dernière release publiée. Depuis la décision 41 : proposée à l'ouverture, plus rien tant qu'on reste dans l'application après « Plus tard », de nouveau au retour depuis l'écran d'accueil, de nouveau à la réouverture. Attend que l'émulateur ait du réseau, écrit le quota de l'API pour l'adresse de la machine ; l'entrée `app_ref` rejoue le parcours sur un code plus ancien |
| `verif-noms.yml` — *Verification des noms sur emulateur* | `verif-noms/` | Installe la version publiée précédente, lui donne un dossier, installe la version de la branche par-dessus, puis joue l'attribution, l'import et l'export des noms ; rend des captures d'écran dans son journal |
| `verif-suivi.yml` — *Verification du suivi sur emulateur* | `verif-suivi/` | Même principe, avec les outils de `verif-noms/` : la version précédente reçoit un dossier dont deux numéros ont un nom, la version de la branche s'installe par-dessus (base en version 3), puis le suivi est joué — stock, nom posé à la main, historique, fenêtre du nom de la perception, export en deux fichiers relus ligne à ligne. Depuis la 1.15 (base en version 4) : la caméra sans écran de choix, la pastille du mode et son menu, la formule retenue jusque dans la base, Comparer (dossier, puis fichier `.csv`), et **la caméra et la veille lues sur le téléphone** à chaque écran de scan. Son émulateur a une caméra simulée (`-camera-back emulated`) ; l'entrée `app_ref` rejoue le parcours sur un code plus ancien |

**Vérifier avant de publier.** Un push qui touche l'application publie une release, et
une release ne se remplace pas. Pour essayer une version sur émulateur **avant** qu'elle
arrive sur les téléphones : pousser le code avec `[skip ci]` dans le message (aucun
workflow ne part), puis un commit qui ne touche que `verif-noms/` (ou `verif-suivi/`,
selon ce qui est à vérifier) — lui seul déclenche la vérification, sur le code de la
branche. **Deux pushs séparés** : GitHub filtre les chemins sur tout ce que contient
un push, un seul push portant les deux commits lancerait aussi la compilation, donc
la publication. Le commit suivant, sans `[skip ci]`, publie.
Le lancement manuel par l'API n'est pas une solution pour un workflow **neuf** : il répond
404 tant que GitHub ne le connaît pas (constaté le 2026-12-02). **Une fois enregistré par
son premier push, il se lance très bien à la main**, même absent de la branche par
défaut : `gh api -X POST repos/<dépôt>/actions/workflows/<fichier>/dispatches -f
ref=<branche>` répond 204 et l'exécution part (vérifié le 2026-12-02 sur
`verif-suivi.yml`). C'est le moyen de rejouer une vérification sans rien pousser.

**Rejouer sur le code d'avant.** Un contrôle neuf ne prouve rien tant qu'il n'a pas vu
le défaut qu'il garde. `verif-suivi.yml` prend une entrée `app_ref` (un commit complet) :
seuls les fichiers de l'application reculent à ce commit, le parcours et ses outils
restent ceux de la branche — `gh api -X POST …/dispatches -f ref=<branche> -f
'inputs[app_ref]=<commit>'`. Le groupe de concurrence porte cette entrée : le rejeu
n'annule pas la vérification de la branche, les deux tournent en même temps.

> **Piège : les mots « skip ci » entre crochets, n'importe où dans le message.** GitHub
> ne regarde pas l'intention : un message de commit qui explique qu'il **n'est pas**
> marqué ainsi, en citant la balise, est ignoré comme les autres. C'est arrivé le
> 2026-12-02 au commit qui devait publier la 1.13 : aucun workflow n'est parti, la
> compilation a été lancée à la main (`workflow_dispatch`, qui marche pour
> `build-debug-apk.yml` puisqu'il existe sur la branche par défaut). Ne jamais écrire la
> balise dans un message, sauf pour s'en servir.

**Captures d'écran d'un émulateur de GitHub.** `verif-noms/verifier.py` écrit chaque
capture dans le journal du run, en base64 entre deux repères ; `verif-noms/extraire.py`
les en ressort. La session télécharge le journal par
`gh api repos/<dépôt>/actions/jobs/<id>/logs`, sans artefact (donc sans toucher au quota
de stockage du compte).

Tous deux tournent sur un **émulateur accéléré** : les machines `ubuntu-latest` de GitHub
donnent accès à KVM (une règle udev à poser, voir les fichiers), ce que les sessions
cloud n'ont pas. `reactivecircus/android-emulator-runner@v2`, image `google_apis` API 34
x86_64. C'est le moyen de vérifier sur émulateur **sans poste Windows**.

Neuf pièges rencontrés en les écrivant :

| Piège | Symptôme | Remède |
|---|---|---|
| Un workflow nouveau, absent de la branche par défaut, ne se lance pas à la main | L'API répond 404 | Lui donner un déclencheur `push` filtré par `paths` : son premier push l'enregistre, et le lancement à la main par l'API marche ensuite |
| Pousser un workflow qui en modifie un autre | La compilation de l'APK part pour rien | Deux pushs : d'abord `paths-ignore` avec `[skip ci]`, puis les fichiers ignorés |
| Dossier de sources ajouté à `sourceSets.androidTest.kotlin` depuis un script d'initialisation | `compileDebugAndroidTestKotlin NO-SOURCE`, puis `ClassNotFoundException` sur l'émulateur, sans erreur de compilation | L'ajouter à `java` : le compilateur Kotlin lit les dossiers `java` du module |
| Lire sur le texte d'un bouton Compose s'il est éteint (`uiautomator dump`, attribut `enabled`) | Le texte se dit toujours actif : la vérification échoue à tort (`verif-suivi`, exécution n° 2) | Compose rend le bouton comme un conteneur et son texte comme un enfant ; seul le conteneur porte `enabled="false"`. Remonter du texte à ses conteneurs (`button_enabled` dans `verif-suivi/verifier.py`) |
| Lire l'écran une seule fois (`texts()`, `dump()`), ou chercher un bouton sur une lecture et le toucher d'après une autre | L'émulateur pose « Pixel Launcher isn't responding » par-dessus l'application : la lecture ne voit plus qu'elle, et le script échoue sur un texte pourtant affiché (`verif-suivi`, exécution n° 4 : « Dossiers » n'apparaît pas) | Passer toute lecture par `screen()` (`verif-suivi/verifier.py`), qui ferme la fenêtre puis relit ; chercher et toucher d'après la même lecture. Panne rejouée hors émulateur avant et après. `ui.wait_for` le faisait déjà ; `verif-noms` et les lectures uniques de l'outil commun (`ui.texts`, `ui.find`) restent exposés |
| Juger un écran de caméra sur ses seuls textes (`uiautomator dump`) | Un aperçu noir ou figé se lit comme un aperçu vivant : l'exécution n° 6 de `verif-suivi` a tout validé sur un émulateur lancé **sans caméra** (`-camera-back none`), et rien n'y montrait qu'un changement de mode éteignait la caméra et rendait la veille | Donner une caméra à l'émulateur (`-camera-back emulated`) et interroger le téléphone : `dumpsys media.camera` liste les clients ouverts (« Active Camera Clients »), `dumpsys window windows` écrit les drapeaux de la fenêtre (`fl=KEEP_SCREEN_ON …`). Des écrans témoins montrent que la lecture sait voir les deux états (`constat` dans `verif-suivi/verifier.py`) |
| Chercher le nom de l'application dans **tout** le rapport de la caméra | « Ouverte » bien après la fermeture : la fiche de la caméra (« Camera device … dynamic info », ligne « Client package: ») nomme encore l'application après la fermeture, tant qu'elle tourne — vingt secondes au moins — et ne l'oublie qu'à son arrêt (relevé aux exécutions n° 7 et 10). L'exécution n° 7 a rendu trois verdicts faux, relus justes grâce à la liste des clients écrite à côté | Ne lire que le bloc « Active Camera Clients », et toujours écrire dans le journal la réponse brute du téléphone à côté du verdict |
| Ouvrir une application qui a besoin du réseau dès la fin du démarrage de l'émulateur | L'émulateur n'a pas encore de réseau : la recherche de mise à jour tombe dans le vide, en silence comme le veut la règle, et rien n'est proposé (`verif-maj`, exécution n° 7 : application ouverte six secondes après le démarrage, quota de l'API intact) | Attendre qu'Android tienne son réseau pour validé (`dumpsys connectivity`, capacité `VALIDATED`) avant le premier lancement, et écrire le quota de l'API (`api.github.com/rate_limit`, qui ne coûte rien) : il dit si l'application a vraiment interrogé GitHub |
| Une étape de compilation rouge avant tout essai (« Plugin … was not found », « could not resolve plugin artifact ») | Le dépôt de dépendances n'a pas répondu à cette machine-là ; les deux autres exécutions lancées au même moment ont compilé (`verif-suivi`, exécution n° 11) | Rien à corriger dans le code : relancer une fois, par l'API. Si cela se répète, mettre les dépendances en cache dans le workflow |
| Compter sur `screen()` pour écarter la fenêtre « … isn't responding » | Elle peut couvrir l'application **sans que `uiautomator` la voie** : la lecture montre l'application dessous, et l'appui tombe sur la fenêtre (`verif-suivi`, exécution n° 14, 2026-12-05) | `settings put global hide_error_dialogs 1` dès l'écran préparé (`verif-suivi/verifier.py`) : ces fenêtres ne s'affichent plus. Un arrêt de l'application se voit quand même : le parcours du partage vérifie que son processus vit encore |
| Laisser Robolectric télécharger son Android simulé à chaque compilation de la CI | Maven Central répond 429 à la machine de la CI : les 108 tests Robolectric tombent avant leur première ligne (« Failed to fetch maven artifact … android-all-instrumented »), les 396 autres passent (`build-debug-apk`, exécution n° 25, 2026-12-05) | Le workflow garde `~/.m2/repository/org/robolectric` en cache (`actions/cache`, clé : empreinte de `gradle/libs.versions.toml`) et fait télécharger Robolectric au miroir de Google de Maven Central (`robolectric.dependency.repo.url`, par un script d'initialisation que l'étape écrit), comme en session cloud. Étape rejouée en session avant l'envoi, sur un dossier personnel vide : les jars viennent du miroir, `ShareFlowTest` passe. Exécution n° 26 : tests verts, cache enregistré |

**Clé de debug versionnée** (`app/debug.keystore`, depuis le 2026-09-25) : le poste
Windows, la CI et les sessions cloud signent tous les APK de debug avec la même clé, ce
qui permet d'installer un nouvel APK de test **par-dessus** le précédent. Sans elle,
chaque runner de CI signait avec une clé jetable, et chaque mise à jour imposait une
désinstallation — donc la perte des dossiers du téléphone. Cette clé est **publique**
(mots de passe `android`) : elle ne signe **jamais** un APK distribué. Passage unique :
une application installée avant depuis Android Studio porte l'ancienne signature et doit
être désinstallée une fois.

L'APK de debug (54,5 Mio, 37,7 Mio en arm64 seul) dépasse la limite de 30 Mio d'envoi
de fichier d'une session cloud : c'est ce qui a motivé le dépôt dans `release/`. Il lance `testDebugUnitTest` **puis** `assembleOptimise` (`assembleDebug` jusqu'au 2026-10-28) sur un runner
`ubuntu-latest`. Déclenchement : à chaque push sur la branche de travail, ou manuellement
(`workflow_dispatch`, utilisable une fois le fichier présent sur la branche par défaut).

**Stockage Actions — nettoyage automatique (depuis le 2026-10-10)**, après que le compte
JRRocks a atteint 100 % de son quota de stockage Actions (0,5 Go inclus sur le plan
gratuit, **pour tout le compte**, partagé avec GitHub Packages). Ce stockage est
**facturé à l'heure** : un artefact gardé 7 jours coûte 7 fois plus qu'un artefact gardé
1 jour, et le supprimer arrête le compteur **sans rembourser** ce qui est déjà décompté
dans le mois. Les caches (10 Go par dépôt, quota séparé) et les journaux de run (non
décomptés) n'y entrent pas.

- L'APK **n'est plus publié en artefact** quand le dépôt dans `release/` a réussi (il
  doublait ~40 Mo par run pendant 7 jours) ; il ne l'est plus qu'en repli, si ce dépôt
  échoue. Le rapport de tests d'un échec reste publié. Rétention ramenée à **1 jour**.
- Workflow **`.github/workflows/nettoyage-actions.yml`** : supprime les artefacts plus
  vieux que `age_max_heures` (24 h par défaut), en épargnant toujours ceux du run en
  cours. Trois déclenchements : **après chaque compilation** (job `nettoyage` de
  `build-debug-apk.yml`, avec `age_max_heures: 0`, actif sur toute branche) ; **chaque
  nuit à 03:17 UTC** (le `schedule` n'est lu par GitHub que sur la branche par défaut :
  inactif tant que le fichier n'est pas fusionné dans `main`) ; **à la main**, onglet
  *Actions › Nettoyage du stockage Actions*, `0` pour tout purger (même restriction :
  le bouton n'apparaît qu'une fois le fichier sur `main`).
- Constat le jour de la mise en place : **ce dépôt ne portait aucun artefact** (ceux des
  runs du 2026-09-25 avaient expiré le 2026-10-02). Le quota est consommé par d'autres
  dépôts du compte ; ce nettoyage est ici préventif.

C'est le seul moyen de produire un APK depuis une session cloud claude.ai/code, qui n'a
ni SDK Android ni `ANDROID_HOME` (voir `CLAUDE.md`).

Deux pièges déjà rencontrés, à ne pas redécouvrir :

| Piège | Symptôme | Remède retenu |
|---|---|---|
| `sdkmanager` absent du PATH | `sdkmanager: command not found` | Le SDK **est** présent sur le runner : le localiser via `$ANDROID_SDK_ROOT/cmdline-tools/*/bin/sdkmanager` |
| `android-actions/setup-android` | `Failed to find package 'tools'` puis exit 1 (depuis le 2026-09) | Action retirée : elle installe le paquet `tools`, supprimé du dépôt SDK. Remplacée par la localisation manuelle ci-dessus |

> **Les tests ne tournaient nulle part avant le 2026-09-15** : le workflow ne lançait
> qu'`assembleDebug`, et l'émulateur ne les exécute pas davantage. Le premier passage de
> `testDebugUnitTest` en CI a immédiatement attrapé une régression réelle
> (`ScanCsvBuilderTest`, colonne `mode` du `.csv`). Ne pas retirer cette étape.

## 6 ter. Compiler et tester dans une session cloud (vérifié le 2026-09-24)

Contrairement à ce que laissait penser l'absence de SDK, une session cloud **peut**
compiler et lancer les tests, si la politique réseau de l'environnement laisse passer
`dl.google.com` et `maven.google.com` (c'était le cas le 2026-09-24). Tout s'installe
dans le **scratchpad** de la session, rien dans le dépôt :

```bash
SP=<scratchpad>
mkdir -p $SP/sdk/cmdline-tools && cd $SP
curl -sS -o cmdtools.zip https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
unzip -q cmdtools.zip -d sdk/cmdline-tools && mv sdk/cmdline-tools/cmdline-tools sdk/cmdline-tools/latest
yes | sdk/cmdline-tools/latest/bin/sdkmanager --sdk_root=$SP/sdk --licenses
sdk/cmdline-tools/latest/bin/sdkmanager --sdk_root=$SP/sdk "platforms;android-36" "build-tools;35.0.0" "platform-tools"
export ANDROID_HOME=$SP/sdk
chmod +x gradlew && ./gradlew --init-script $SP/mirror.init.gradle testDebugUnitTest assembleDebug
```

**Piège : Maven Central répond `429 Too Many Requests`** depuis la session (limite de
débit de Maven Central, pas une règle du réseau). Parade : un script d'init Gradle,
**hors du dépôt**, qui place en tête le miroir de Maven Central hébergé par Google :

```groovy
// mirror.init.gradle
def mirror = "https://maven-central.storage-download.googleapis.com/maven2/"
def configure = { handler ->
    handler.maven {
        url mirror
        content {
            excludeGroupByRegex("androidx.*")
            excludeGroupByRegex("com\\.android.*")
        }
    }
}
beforeSettings { settings ->
    configure(settings.pluginManagement.repositories)
    configure(settings.dependencyResolutionManagement.repositories)
}
```

Premier passage : quelques minutes de téléchargement ; ensuite, `clean testDebugUnitTest
assembleDebug` en moins de deux minutes. Le scratchpad disparaît avec la session : tout
est à refaire dans une nouvelle. Pas d'émulateur **dans la session** pour autant (pas de
`/dev/kvm`) : la vérification écran par écran se fait sur le poste Windows, sur le
téléphone, ou — **depuis le 2026-11-09** — sur un émulateur accéléré de GitHub Actions,
que la session pilote en poussant un workflow et en lisant son journal (§ 6 bis).

## 6 quater. Android simulé dans les tests unitaires : Robolectric (depuis le 2026-12-02)

Trois choses ne se vérifiaient jusque-là que sur émulateur : la base, le
`ContentResolver` et l'allure d'un écran. Robolectric 4.14.1 les fait tourner dans
`testDebugUnitTest`, en session cloud comme en CI. Méthode reprise de la Library
(`captures-compose-robolectric`).

| Test | Ce qu'il vérifie |
|---|---|
| `DatabaseMigrationTest` | Une base de la version précédente, reconstruite d'après `app/schemas`, s'ouvre par `ScanListDatabase.open` sans rien perdre. Room contrôle lui-même le schéma obtenu ; le test échoue sur une migration faussée exprès (vérifié) |
| `NameImportViewModelTest` | L'import des noms du fichier à la base, octets Windows-1252 compris |
| `FontWeightsTest` | Les graisses réellement dessinées (voir le piège du § 4) |
| `TrackingRepositoryTest`, `ScanTrackingViewModelTest` | Le suivi, de la lecture à la base (décision 38) : le vrai ViewModel de l'écran de scan sur une base en mémoire. Les lectures arrivent par la voie NFC, la seule qui s'appelle sans caméra : perception, réintégration, refus, numéro absent du dossier, changement de personne |
| `ScanMemoryViewModelTest` | Le mode et la formule retenus (décision 40) : le vrai ViewModel de l'écran de scan, ouvert puis rouvert comme le fait « Reprendre le scan », dans les quatre modes, en suivi et en comparaison. Six règles faussées exprès font chacune échouer au moins un test (vérifié) |
| `UpdateViewModelTest`, `UpdateHostTest` | Le moment où l'application cherche sa mise à jour (décision 41). Le premier, sans Android : le vrai ViewModel devant un GitHub de test qui compte les questions qu'on lui pose — chaque ouverture cherche, « Plus tard » ne vaut que jusqu'au retour suivant, rien ne part pendant qu'une fenêtre de mise à jour est en cours, l'ouverture se tait hors connexion. Le second : la vraie fenêtre dans une vraie activité, que le test quitte puis retrouve (`ActivityScenario.moveToState`). Neuf règles faussées exprès sont chacune refusées par au moins un test (vérifié) |
| `ScanScreenReplacementTest` | Un écran de scan qui en remplace un autre (changement de mode, décision 40) : un vrai `NavHost`, avec les transitions et l'appel de navigation de l'application. Navigation Compose compose le nouvel écran **avant** de retirer l'ancien — le test le constate, c'est sa prémisse — et la veille interdite doit y survivre, puis revenir en quittant le scan. Deux de ses quatre tests échouaient sur le code d'avant le correctif (vérifié). La caméra, elle, ne se teste pas ici : `verif-suivi/` la regarde sur émulateur |
| `ScanFeedbackSilenceTest` | Une lecture sans effet ne vibre pas (décision 39), relevé sur le vibreur simulé (`ShadowVibrator`). Chaque silence a son **test témoin**, qui prouve que la même mesure voit la vibration d'un scan réussi ; le test échoue sur un code faussé exprès (vérifié) |
| `capture/FolderCapturesTest` | **Les écrans en PNG**, sous `app/build/captures/` : écran de 384 dp, police à 115 %, thème sombre et clair (§ 1 bis). À relire avec l'outil de lecture d'image avant de livrer un écran neuf |
| `capture/LauncherIconTest` | **Le logo** (décision 43), dessiné par Android : calques vectoriels, fond, dessin tenu dans la zone sûre des icônes adaptatives (cercle de 33 dp de rayon), coches évidées en couleurs comme en monochrome ; PNG `icone-s25`, `icone-rond`, `icone-theme` sous `app/build/captures/`, masques posés par le test. **Piège** : le masque d'Android sous Robolectric est le carré à petits coins d'AOSP, ni rond ni celui du S25. Trois logos faussés exprès (fond d'avant, trait sorti de la zone sûre, coche peinte au lieu d'évidée), tous refusés ; une coche simplement privée de la règle pair-impair reste un trou (sens de tracé opposé au rond) |

Réglages : `@Config(sdk = [34], application = Application::class)` — l'application de
test n'est pas `ScanListApplication`, Hilt n'est donc pas initialisé et les ViewModels
se construisent à la main, sur une base Room en mémoire. `testOptions.unitTests.
isIncludeAndroidResources = true`. Les tests unitaires ne tournent que sur la variante
debug (`ui-test-manifest` n'existe que là).

**Limites constatées le 2026-12-02 :**

- un **champ de saisie dans une fenêtre de dialogue** empêche Compose d'atteindre le
  repos : le test attend soixante secondes puis échoue, même sur une fenêtre réduite à
  un champ. La fenêtre « Attribuer un nom » se vérifie donc sur émulateur
  (`verif-noms/`) ; une fenêtre sans champ se rend très bien (`ShadowDialog`) ;
- le **défaut de graisse des polices** (§ 4) ne se voit pas sur un écran rendu seul :
  il dépend de l'ordre dans lequel les polices ont été chargées depuis le lancement.
  `FontWeightsTest` impose cet ordre ;
- la **barre d'état** n'est pas dessinée.

**Deux pièges levés le 2026-12-02 en ouvrant l'écran de scan dans les quatre modes :**

- **ML Kit n'est pas initialisé** dans ces tests (`MlKitContext has not been
  initialized`) : construire `OcrAnalyzer` ou `BarcodeAnalyzer` y échoue. L'analyseur
  est donc créé au premier besoin (`ScanViewModel.analyzer`, `by lazy`), quand l'écran
  se dessine : le ViewModel s'ouvre sans lui. Les lectures s'injectent par
  `onNfcTagRead` et `onTextRecognized` ;
- **une écriture DataStore restée en vol à la fin d'un test bloque toutes les
  suivantes.** DataStore exécute la transformation d'un `edit` dans le contexte de
  l'appelant — le fil principal, que Robolectric remet à zéro entre deux tests — et
  traite ses écritures une par une : la transformation jamais reprise bouche la file,
  et l'ouverture de l'écran de scan, qui commence par une écriture, n'aboutit plus
  (« ouverture : rien après 10 s », sur tous les tests suivants de la classe).
  `SettingsDataStore.write` fait donc partir toute écriture sur `Dispatchers.IO`. Le
  symptôme dépend de l'ordre des tests : un test qui passe seul peut échouer en série.

**En session cloud**, Robolectric télécharge lui-même son Android simulé, hors de
Gradle, et Maven Central répond 429 : passer aux tests
`-Drobolectric.dependency.repo.url=<miroir du § 6 ter>` (par un script d'initialisation
hors du dépôt, `tasks.withType(Test) { systemProperty … }`). En CI, rien à régler
jusqu'au 2026-12-05 : ce jour-là, Maven Central a aussi répondu 429 à la CI, qui fait
désormais de même et garde ce jar en cache (§ 6 bis, pièges des workflows).

## 7. Commandes utiles

Compiler l'APK de debug :

```bash
cd "C:/Users/<utilisateur>/Desktop/Claude Code/SuivieMat/repo" && JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew assembleDebug
```

Lancer les tests unitaires :

```bash
cd "C:/Users/<utilisateur>/Desktop/Claude Code/SuivieMat/repo" && JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew testDebugUnitTest
```

Installer sur le Galaxy S25 branché en USB (débogage USB activé) :

```bash
"$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe" install -r "C:/Users/<utilisateur>/Desktop/Claude Code/SuivieMat/repo/app/build/outputs/apk/debug/app-debug.apk"
```

Compiler l'APK **optimisé** (type de build `optimise`, ajouté le 2026-10-28) :

```bash
cd "C:/Users/<utilisateur>/Desktop/Claude Code/SuivieMat/repo" && JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew assembleOptimise
```

Sortie : `app/build/outputs/apk/optimise/app-optimise.apk`. C'est le debug avec R8
(minification + suppression des ressources inutiles) et **sans `debuggable`** — même
`applicationId`, même clé de debug : il s'installe par-dessus l'APK de debug **sans perdre
les dossiers**, et inversement. `-Papk.phoneOnly` s'y applique comme au debug.

Pourquoi : un APK debuggable tourne largement interprété. Mesure sur l'AVD `SuivieMAT_Test`
le 2026-10-28, à charge égale, même parcours d'usage :

| | Debug | Optimisé |
|---|---|---|
| Démarrage à froid (`am start -W`) | 1,75 – 2,07 s | 0,32 – 0,49 s |
| Navigation onglets + scan : image p95 / p99 | 38 / 117 ms | 30 / 73 ms |
| Frames « Slow UI thread » sur ce parcours | 41 | 14 |
| Liste de 205 dossiers : p99 / Slow UI thread | 48 ms / 7 | 34 ms / 2 |

Limite : **pas de `run-as`** (non debuggable). L'injection de données en base sur émulateur
(`workflow.md` § 8) et le débogueur d'Android Studio demandent l'APK de debug.

Vérifié écran par écran en optimisé (aucun plantage, R8 sans règle supplémentaire) : les
trois onglets, recherche, fiche, Consulter, export `.csv` jusqu'à la feuille de partage,
préférences d'envoi, scan OCR (formule rechargée, bibliothèque, Regex Auto), Code 2D, NFC
(repli), comparaison de 1 500 lignes et son scan caméra.

## 8. État de la chaîne de build

| Vérification | Résultat | Date |
|---|---|---|
| Écran de scan de la 1.20 sur émulateur (workflow `verif-suivi.yml`, exécution n° 18, **avant publication**) | ✅ 1.18 publiée installée avec ses données, 1.20 par-dessus ; parcours complet, caméra et veille conformes à chaque écran de scan. Le défilement lui-même n'y est pas joué (pas de code réel) : il est couvert par `FolderCapturesTest` | 2026-12-24 |
| `testDebugUnitTest` (session cloud), deux dernières captures visibles (décision 48, 1.20) | ✅ **506 tests, 0 échec** ; les deux tests neufs échouent sans le correctif | 2026-12-24 |
| Mise à jour intégrée vers la 1.19, de bout en bout sur émulateur (workflow `verif-mise-a-jour.yml`, exécution n° 15, après publication) | ✅ release `v1.19` réelle proposée à une « version 0.1 » à l'ouverture, au retour et à la réouverture, téléchargée, installée par Android, version installée 1.19 | 2026-12-05 |
| Noms rejoués en 1.19 (workflow `verif-noms.yml`, exécutions n° 4 et 5) | ✅ n° 5 : 1.12 publiée installée, 1.19 par-dessus ; noms posés, repris, retirés, importés par « Importer / exporter » ; export en deux fichiers relus (inventaire, six mouvements) ; Comparer inchangé. N° 4 : arrêtée sur l'écran d'export, le contrôle attendait l'export simple de la 1.13 (périmé depuis la 1.14), corrigé | 2026-12-05 |
| CI GitHub, release de la 1.19 (exécution n° 26, commit `710d372`, partie au push) | ✅ tests unitaires (Robolectric compris, Android simulé pris au miroir de Google puis gardé en cache), APK optimisé déposé dans `release/` (`b0cfa8e`), **release `v1.19` publiée** avec `SuivieMAT-1.19-arm64-v8a.apk` (21,5 Mo) ; téléchargé par le lien public : même SHA-256 (`c109b518…`) que `release/` et que l'API ; `aapt2` : `versionCode` 20, `versionName` 1.19. L'exécution n° 25 (lancée à la main) était rouge : 108 tests Robolectric refusés en 429 par Maven Central au téléchargement de leur Android simulé (§ 6 bis) | 2026-12-05 |
| Import et partage, installation par-dessus la 1.18 sur émulateur (workflow `verif-suivi.yml`, exécutions n° 14 à 17, **avant publication**) | ✅ n° 17 : 1.18 publiée installée avec ses données, 1.19 par-dessus, tout l'ancien parcours sans écart ; fichier importé comme dossier (« 2 perçus ») ; écran d'envoi en attente avec son QR code, radio qui annonce ; écran de réception caméra ouverte, veille interdite. N° 14 et 15 arrêtées par le script (fenêtre du lanceur, application restée sur le scan), n° 16 : refus d'autorisation à l'envoi, corrigé par la déclaration de l'état du Wi-Fi | 2026-12-05 |
| `testDebugUnitTest` + `assembleOptimise` (session cloud), import dans Dossiers et partage par QR code (décisions 44 à 47) | ✅ **504 tests, 0 échec** (47 nouveaux : `ShareCodecTest`, `ShareMergeTest`, `FolderCsvTest`, `ShareRepositoryTest`, `ShareFlowTest` — deux téléphones simulés —, `capture/ShareCapturesTest`), sans avertissement ; cinq règles faussées exprès refusées ; `versionName` 1.19 (`versionCode` 20) ; `aapt2` : permissions « Appareils à proximité » en `neverForLocation`, position limitée à Android 12 | 2026-12-05 |
| Mise à jour intégrée vers la 1.18, de bout en bout sur émulateur (workflow `verif-mise-a-jour.yml`, exécution n° 14, après publication) | ✅ release `v1.18` réelle proposée à une « version 0.1 » à l'ouverture, au retour et à la réouverture, téléchargée, installée par Android, version installée 1.18. Première tentative rouge avant tout essai (plugin KSP non servi par le dépôt de dépendances, piège du § 6 bis), relancée une fois | 2026-12-05 |
| CI GitHub, release de la 1.18 (exécution n° 24, commit `26dda4a`, partie au push) | ✅ tests unitaires (Robolectric compris), APK optimisé déposé dans `release/`, **release `v1.18` publiée** avec `SuivieMAT-1.18-arm64-v8a.apk` (21,4 Mo) ; téléchargement relu depuis la session : taille et SHA-256 identiques au fichier de `release/` et à l'annonce de l'API, `versionCode` 19 | 2026-12-05 |
| `testDebugUnitTest` + `assembleOptimise` (session cloud), nouveau logo (décision 43) | ✅ **457 tests, 0 échec** (4 nouveaux : `capture/LauncherIconTest`, le logo dessiné par Android), sans avertissement ; `versionName` 1.18 (`versionCode` 19) ; trois logos faussés exprès sont chacun refusés | 2026-12-05 |
| Mise à jour intégrée vers la 1.17, de bout en bout sur émulateur (workflow `verif-mise-a-jour.yml`, exécution n° 13, après publication) | ✅ release `v1.17` réelle proposée à une « version 0.1 » à l'ouverture, au retour et à la réouverture, téléchargée, installée par Android, version installée 1.17 | 2026-12-04 |
| CI GitHub, release de la 1.17 (exécution n° 23, commit `def6aef`, partie au push) | ✅ tests unitaires (Robolectric compris), APK optimisé déposé dans `release/`, **release `v1.17` publiée** avec `SuivieMAT-1.17-arm64-v8a.apk` (21,4 Mo) ; téléchargement relu depuis la session : taille et SHA-256 identiques à ceux de `release/` et de l'API ; même certificat de signature que la 1.16 publiée | 2026-12-04 |
| Parenthèses d'une formule OCR, installation par-dessus la 1.16 sur émulateur (workflow `verif-suivi.yml`, exécution n° 13, **avant publication**) | ✅ 1.16 publiée installée avec ses données, 1.17 par-dessus, base en version 4, rien de perdu ; suivi, modes, formules retenues, Comparer ; onze constats sans écart sur la caméra et la veille. La lecture d'une étiquette ne s'y exerce pas (aucun texte dans l'image simulée) | 2026-12-04 |
| `testDebugUnitTest` + `assembleOptimise` (session cloud), parenthèses d'une formule OCR mises bout à bout (décision 42) | ✅ **453 tests, 0 échec** (12 nouveaux : 10 du moteur, un de bout en bout par le vrai écran de scan, un rendu de la fiche), sans avertissement ; `versionName` 1.17 (`versionCode` 18) ; sept règles faussées exprès sont chacune refusées ; un test instable de la mémoire du scan réparé (une fois sur trois avant, huit sur huit après) | 2026-12-04 |
| Mise à jour intégrée vers la 1.16, de bout en bout sur émulateur (workflow `verif-mise-a-jour.yml`, exécution n° 12, après publication) | ✅ release `v1.16` réelle proposée à une « version 0.1 » à l'ouverture, au retour et à la réouverture, téléchargée, installée par Android, version installée 1.16, « à jour » ensuite ; six requêtes à l'API pour six ouvertures ou recherches | 2026-12-02 |
| CI GitHub, release de la 1.16 (exécution n° 22, commit `8085f94`, partie au push) | ✅ tests unitaires (Robolectric compris), APK optimisé déposé dans `release/`, **release `v1.16` publiée** avec `SuivieMAT-1.16-arm64-v8a.apk` (21,4 Mo) ; téléchargement relu depuis la session : taille et SHA-256 identiques à ceux de `release/` et de l'API ; même certificat de signature que la 1.15 publiée | 2026-12-02 |
| Mise à jour cherchée à chaque ouverture, de bout en bout sur émulateur (workflows `verif-mise-a-jour.yml`, exécutions n° 7 à 11, et `verif-suivi.yml`, n° 11 et 12, **avant publication**) | ✅ n° 10, nouveau code en « version 0.1 » : release `v1.15` proposée à l'ouverture, plus rien en restant dans l'application après « Plus tard », de nouveau au retour depuis l'écran d'accueil et à la réouverture, puis téléchargée et installée. ❌ attendu pour la n° 11, le même parcours sur le code de la 1.15 : pas de proposition au retour. ✅ suivi n° 12 : 1.15 publiée puis 1.16 par-dessus, données gardées, onze constats sans écart. Les n° 7 et 8 étaient deux échecs de l'outil, réparés ; les n° 9 (mise à jour) et 11 (suivi) deux compilations tombées sur le dépôt de dépendances. Détail : `workflow.md` § 7 | 2026-12-02 |
| `testDebugUnitTest` + `assembleOptimise` (session cloud), mise à jour cherchée à chaque ouverture (décision 41) | ✅ **441 tests, 0 échec** (17 nouveaux : `UpdateViewModelTest`, `UpdateHostTest` ; 4 retirés avec la cadence de six heures), sans avertissement ; `versionName` 1.16 (`versionCode` 17) ; neuf règles faussées exprès sont chacune refusées par au moins un test | 2026-12-02 |
| Suivi rejoué sur le code publié (workflow `verif-suivi.yml`, exécution n° 10, après publication) | ✅ même parcours que la n° 8, de la 1.14 publiée à Comparer ; onze constats sans écart sur la caméra et la veille | 2026-12-02 |
| Mise à jour intégrée vers la 1.15, de bout en bout sur émulateur (workflow `verif-mise-a-jour.yml`, exécution n° 6, après publication) | ✅ release `v1.15` réelle proposée à une « version 0.1 », téléchargée, installée par Android, version installée 1.15 | 2026-12-02 |
| CI GitHub, release de la 1.15 (exécution n° 21, commit `ef6d3ca`, partie au push) | ✅ tests unitaires (Robolectric compris), APK optimisé déposé dans `release/`, **release `v1.15` publiée** avec `SuivieMAT-1.15-arm64-v8a.apk` (21,4 Mo) ; téléchargement relu depuis la session : taille et SHA-256 identiques à ceux de `release/` et de l'API ; même certificat de signature que la 1.14 publiée | 2026-12-02 |
| Mode et formule retenus, de bout en bout sur émulateur (workflow `verif-suivi.yml`, exécutions n° 6 à 9, Android 14 x86_64, APK optimisé R8, **avant publication**) | ✅ n° 8, code corrigé, caméra simulée : 1.14 publiée installée, 1.15 par-dessus, base passée de la version 3 à la version 4 sans rien perdre ; caméra sans écran de choix, pastille et menu des modes, formule retenue jusque dans la base, Comparer (dossier, puis fichier `.csv`) ; **onze constats sans écart** sur la caméra et la veille, lues sur le téléphone. ❌ attendu pour la n° 9, le même parcours rejoué sur le code d'avant le correctif : sept écarts (veille rendue après cinq changements de mode, caméra fermée après deux). La n° 6 avait tout validé sur un émulateur sans caméra ; la n° 7 a montré les deux défauts, avec trois verdicts faux de la sonde de la caméra, réparée depuis. Détail : `workflow.md` § 7 | 2026-12-02 |
| `testDebugUnitTest` + `assembleOptimise` (session cloud), mode et formule retenus par dossier, base en version 4 (décision 40) | ✅ **428 tests, 0 échec** (43 de plus qu'en 1.14 : règles de la mémoire du scan, écran de scan ouvert puis rouvert dans les quatre modes, migration 3 → 4, routes, remplacement d'un écran de scan, rendus d'écran), sans avertissement ; `versionName` 1.15 (`versionCode` 16) ; six règles et une migration faussées exprès sont refusées, et le code d'avant le correctif de la veille fait échouer deux tests | 2026-12-02 |
| Suivi rejoué sur le dernier commit, après publication (workflow `verif-suivi.yml`, exécution n° 5, outil réparé) | ✅ même parcours, de la 1.13 publiée à l'export en deux fichiers. L'exécution n° 4, lancée par l'API, avait échoué sur l'outil seul (fenêtre « Pixel Launcher isn't responding », piège du § 6 bis) | 2026-12-02 |
| Mise à jour intégrée vers la 1.14, de bout en bout sur émulateur (workflow `verif-mise-a-jour.yml`, exécution n° 5, après publication) | ✅ release `v1.14` réelle proposée à une « version 0.1 », téléchargée, installée par Android, version installée 1.14, pied de l'onglet « SuivieMAT 1.14 » | 2026-12-02 |
| CI GitHub, release de la 1.14 (exécution n° 20, commit `23bfaa8`, partie au push) | ✅ tests unitaires (Robolectric compris), APK optimisé déposé dans `release/`, **release `v1.14` publiée** avec `SuivieMAT-1.14-arm64-v8a.apk` (21,4 Mo) ; téléchargement relu depuis la session : taille et SHA-256 identiques à ceux de `release/` et de l'API ; même certificat de signature que la 1.13 publiée | 2026-12-02 |
| Suivi, de bout en bout sur émulateur (workflow `verif-suivi.yml`, exécution n° 3, Android 14 x86_64, APK optimisé R8, **avant publication**) | ✅ 1.13 publiée installée avec un dossier de cinq numéros dont deux nommés, 1.14 par-dessus : base en version 3, rien de perdu, « Suivi — 2 perçus » ; état du stock, nom posé et retiré à la main écrits au journal, historique, fenêtre du nom de la perception avec le clavier (« Scanner » éteint tant que le champ est vide), réintégration sans nom, export en deux fichiers relus ligne à ligne, fenêtre de suppression, dossier sans mouvement inchangé. Huit captures sur douze relues. L'exécution n° 2 avait échoué à tort (piège du § 6 bis). Détail : `workflow.md` § 7 | 2026-12-02 |
| `testDebugUnitTest` + `assembleOptimise` (session cloud), suivi, base en version 3, lectures sans effet muettes (décisions 38 et 39) | ✅ **385 tests, 0 échec** (78 de plus qu'en 1.13 : moteur du stock, mouvements d'un nom changé à la main, fichiers inventaire et journal, migration 2 → 3, dépôt et écran de scan du suivi, silence des lectures sans effet, rendus d'écran), sans avertissement ; `versionName` 1.14 (`versionCode` 15) ; une migration faussée exprès est refusée par un test de la suite, et un signal remis exprès sur les trois lectures sans effet fait échouer trois tests (essai fait à la main, code rétabli) ; écrans rendus en PNG conformes aux aperçus validés | 2026-12-02 |
| Mise à jour intégrée vers la 1.13, de bout en bout sur émulateur (workflow `verif-mise-a-jour.yml`, exécution n° 4, après publication) | ✅ release `v1.13` réelle proposée à une « version 0.1 », téléchargée, installée par Android, version installée 1.13, « à jour » ensuite | 2026-12-02 |
| CI GitHub, release de la 1.13 (exécution n° 19, commit `8abaf89`, lancée à la main) | ✅ tests unitaires (Robolectric compris), APK optimisé déposé dans `release/`, **release `v1.13` publiée** avec `SuivieMAT-1.13-arm64-v8a.apk` (21,4 Mo) ; téléchargement relu depuis la session : taille et SHA-256 identiques à ceux de `release/` et de l'API | 2026-12-02 |
| Noms attribués, de bout en bout sur émulateur (workflow `verif-noms.yml`, exécution n° 2, Android 14 x86_64, APK optimisé R8, **avant publication**) | ✅ 1.12 publiée installée avec un dossier, 1.13 par-dessus : base en version 2, rien de perdu ; fenêtre du nom avec clavier, nom proposé, nom retiré, import d'un fichier Windows-1252 par le sélecteur d'Android, export avec la colonne `nom`, comparaison inchangée ; texte des boutons fin en 1.12 et demi-gras en 1.13. Détail : `workflow.md` § 7 | 2026-12-02 |
| `testDebugUnitTest` + `assembleOptimise` (session cloud), noms attribués, import, base en version 2, polices (décisions 36 et 37) | ✅ **307 tests, 0 échec** (68 nouveaux, dont 4 classes Robolectric : migration, import, graisses, rendu d'écran), sans avertissement ; `versionName` 1.13 ; écrans rendus en PNG conformes aux aperçus validés | 2026-12-02 |
| Mise à jour intégrée, de bout en bout sur émulateur (workflow `verif-mise-a-jour.yml`, exécution n° 2, Android 14 x86_64, APK optimisé R8) | ✅ release `v1.12` réelle proposée au lancement, « Plus tard », recherche à la demande, téléchargement, confirmation d'Android, version installée 1.12, « à jour » ensuite. Détail : `workflow.md` § 7 | 2026-11-09 |
| CI GitHub, première release (exécution n° 18, commit `7fbdd88`) | ✅ 237 tests, APK optimisé déposé dans `release/`, **release `v1.12` publiée** avec `SuivieMAT-1.12-arm64-v8a.apk` (21,4 Mo) ; téléchargement relu depuis la session : taille et SHA-256 identiques à ceux annoncés par l'API | 2026-11-09 |
| Banc OCR sur émulateur (workflow `ocr-bench.yml`, exécution n° 4) | ✅ ML Kit 355 ms contre 589 ms pour le moteur Rust, traitement Kotlin 18,9 µs par image ; moteur actuel conservé. Détail : § 2 bis | 2026-11-09 |
| `testDebugUnitTest` (session cloud), réponse réelle de GitHub en jeu d'essai | ✅ **239 tests, 0 échec** (2 nouveaux dans `ReleaseParserTest`), sans avertissement | 2026-11-09 |
| `testDebugUnitTest` + `assembleDebug` + `assembleOptimise` (session cloud), sons réservés aux scans réussis et mise à jour intégrée (décisions 33 et 34) | ✅ **237 tests, 0 échec** (31 nouveaux : `AppVersionTest`, `ReleaseParserTest`, `UpdateResolverTest`), sans avertissement ; `versionName` 1.12 ; APK optimisé contrôlé par `aapt2` (permissions, version) ; APK et première release confiés à la CI | 2026-11-09 |
| `testDebugUnitTest` + `assembleDebug` + `assembleOptimise` (poste Windows), type de build `optimise` et lecture différée du réticule | ✅ **206 tests, 0 échec**, sans avertissement ; optimisé vérifié sur émulateur (voir § 7) ; `versionName` 1.10 ; la CI compile et dépose désormais l'APK optimisé | 2026-10-28 |
| `testDebugUnitTest` + `assembleDebug` + `assembleOptimise` (poste Windows), interface sans transition (décision 32) | ✅ **206 tests, 0 échec**, sans avertissement ; optimisé vérifié sur émulateur (onglets, tiroir, feuille de formule) ; `versionName` 1.11 | 2026-10-28 |
| `testDebugUnitTest` + `assembleDebug -Papk.phoneOnly` (session cloud), correctif route d'ouverture et graisse des polices | ✅ **206 tests, 0 échec** (2 nouveaux dans `RoutesTest`), sans avertissement ; `versionName` 1.9 ; APK confié à la CI au push | 2026-10-28 |
| `testDebugUnitTest` + `assembleDebug -Papk.phoneOnly` (session cloud), phase 9 (finitions) | ✅ **204 tests, 0 échec** (5 nouveaux dans `AnalysisRotationTest`), sans avertissement ; `versionName` 1.8 ; APK confié à la CI au push | 2026-10-27 |
| `testDebugUnitTest` + `assembleDebug -Papk.phoneOnly` (session cloud), fenêtres de formules (décision 31) | ✅ **199 tests, 0 échec**, sans avertissement ; `versionName` 1.7 ; dépôt passé en public : APK confié à la CI au push | 2026-10-27 |
| `testDebugUnitTest` + `assembleDebug -Papk.phoneOnly` (session cloud), onglet Comparer par date (décision 30) | ✅ **199 tests, 0 échec** (9 nouveaux dans `CompareOverviewTest`), sans avertissement ; `versionName` 1.6 ; APK arm64 déposé dans `release/` par la session | 2026-10-27 |
| `testDebugUnitTest` + `assembleDebug -Papk.phoneOnly` (session cloud), dossiers rangés par date | ✅ **190 tests, 0 échec** (10 nouveaux dans `FolderTimelineTest`), sans avertissement ; `versionName` 1.5 ; APK arm64 déposé dans `release/` par la session | 2026-10-27 |
| `testDebugUnitTest` + `assembleDebug -Papk.phoneOnly` (session cloud), écran de scan caméra pleine + tiroir (décision 29) | ✅ **180 tests, 0 échec**, sans avertissement ; `versionName` 1.4 ; APK arm64 déposé dans `release/` par la session | 2026-10-27 |
| `testDebugUnitTest` + `assembleDebug -Papk.phoneOnly` (session cloud), sélecteur de mode par échantillon | ✅ **180 tests, 0 échec**, sans avertissement ; `versionName` 1.3 ; APK arm64 déposé dans `release/` par la session | 2026-10-27 |
| `testDebugUnitTest` + `assembleDebug -Papk.phoneOnly` (session cloud), barre de navigation (décision 28) | ✅ **180 tests, 0 échec**, sans avertissement ; `versionName` 1.2 ; APK arm64 déposé dans `release/` par la session | 2026-10-27 |
| `testDebugUnitTest` + `assembleDebug -Papk.phoneOnly` (session cloud), refonte style « Bleu de travail » (décision 27) | ✅ **180 tests, 0 échec**, sans avertissement ; `versionName` 1.1 ; APK arm64 38 Mo **déposé dans `release/` par la session** (la CI n'a plus de minutes jusqu'au 1er novembre) | 2026-10-26 |
| Nouvelle interface à l'écran | ⬜ **Non vérifiée** — pas d'émulateur dans la session cloud (pas de `/dev/kvm`). À contrôler sur le Galaxy S25, thème clair et sombre | 2026-10-26 |
| `testDebugUnitTest` + `assembleDebug` (session cloud), générateur de formules (décision 25) | ✅ **180 tests, 0 échec** (27 nouveaux dans `RegexSuggesterTest`), sans avertissement ; APK debug 55 Mo, **aucune dépendance ajoutée** | 2026-10-26 |
| CI GitHub, dépôt passé en public | ✅ exécution n° 13 (push, commit `8d7dfb7`, APK 1.7) : tests puis APK en 5 min, APK déposé dans `release/` par la CI (`2822bf6`) | 2026-10-27 |
| CI GitHub (push puis lancement manuel) | ❌ exécutions n° 10 et 11 refusées sans machine (voir § 6 bis) ; APK de test arm64 compilé en session cloud et transmis directement à l'utilisateur, `release/` non mis à jour | 2026-10-26 |
| Générateur de formules à l'écran | ⬜ **Non vérifié** — pas d'émulateur dans la session cloud (pas de `/dev/kvm`). Moteur entièrement couvert en test JVM ; panneau, bouton et application de la formule à contrôler sur le Galaxy S25 | 2026-10-26 |
| `testDebugUnitTest` + `assembleDebug` (session cloud), après retrait de l'écran de test du badge | ✅ **153 tests, 0 échec**, sans avertissement ; `applicationId='com.suiviemat.app'`, `application-label:'SuivieMAT'` (`aapt2 dump badging`), signature inchangée | 2026-09-25 |
| CI GitHub, lancement manuel | ✅ tests + APK arm64 déposé dans `release/` par la CI | 2026-09-25 |
| `testDebugUnitTest` | ✅ **149 tests, 0 échec** (`BarcodeFormatsTest` : 8 tests sur les masques de symbologies et leur disjonction) | 2026-09-15 |
| `assembleDebug` | ✅ BUILD SUCCESSFUL | 2026-09-15 |
| APK debug produit | `app-debug.apk` — 55 Mo (arm64 + x86_64) ; contrôlé après téléchargement : libellé « Code 2D » présent dans `resources.arsc`, `libbarhopper_v3.so` et `libmlkit_google_ocr_pipeline.so` embarqués pour les deux ABI | 2026-09-15 |
| Mode Code 2D (PDF417, Data Matrix, Aztec) | ⬜ **Non vérifiable en CI ni sur émulateur** — aucune étiquette réelle à présenter à la caméra. Les masques de formats sont couverts par 8 tests unitaires, mais **le décodage réel d'un PDF417 et d'un Data Matrix, ainsi que la résolution d'analyse 1080p, restent à valider sur le Galaxy S25** (phase 10) | 2026-09-15 |
| `assembleDebug` | ✅ BUILD SUCCESSFUL, aucun avertissement | 2026-08-24 |
| `testDebugUnitTest` | ✅ **141 tests, 0 échec** (`ScanConsensusTest` + extension de `RegexRuleEngineTest`) | 2026-08-24 |
| APK debug produit | `app/build/outputs/apk/debug/app-debug.apk` — 55 Mo (arm64 + x86_64), variation négligeable, aucune dépendance ajoutée | 2026-08-24 |
| Vérification par consensus | ⬜ **Non vérifiable sur émulateur** (même limite matérielle que le décodage) — logique couverte par 18 tests unitaires (temps simulés), seuils/TTL à confirmer sur le Galaxy S25 en phase 10 | 2026-08-24 |
| `assembleDebug` | ✅ BUILD SUCCESSFUL, aucun avertissement | 2026-08-21 |
| `testDebugUnitTest` | ✅ **123 tests, 0 échec** | 2026-08-21 |
| APK debug produit | `app/build/outputs/apk/debug/app-debug.apk` — 57 Mo (arm64 + x86_64) | 2026-08-21 |
| Mode NFC/RFID sur émulateur | ✅ carte visible dans les 3 sélecteurs, message de repli correct (AVD sans matériel NFC), aucun crash, torche masquée | 2026-08-21 |
| Fonction Comparer sur émulateur | ✅ liste tout en rouge à la création, passage au vert, compteurs, enregistrement en dossier, `.csv` produit et relu | 2026-08-21 |
| Lancement sur émulateur | ✅ AVD `Medium_Phone_API_36.1`, aucun crash, caméra liée | 2026-08-20 |
| Modèles ML Kit embarqués | ✅ `libbarhopper_v3.so` (codes) et `libmlkit_google_ocr_pipeline.so` (OCR) présents dans l'APK | 2026-08-20 |

> **Piège Git Bash sur Windows :** `adb push` et `adb shell run-as … /data/local/tmp/…`
> voient leurs chemins *distants* réécrits en chemins Windows (`C:/Program Files/Git/data/…`).
> Préfixer la commande par `MSYS_NO_PATHCONV=1`, et donner le chemin *source* en notation
> Windows (`C:\…\fichier.db`).

> **Piège WAL :** `adb exec-out run-as … cat databases/scanlist.db` seul renvoie une base
> **sans les écritures récentes**, qui vivent dans `scanlist.db-wal`. Toujours rapatrier
> les trois fichiers (`.db`, `-wal`, `-shm`) avant d'interroger la base hors ligne.
