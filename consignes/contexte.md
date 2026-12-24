# Contexte — ScanList

> **Fichier de mémoire longue durée.** À relire en priorité après un `/clear` ou au démarrage
> d'une nouvelle session. À mettre à jour à chaque évolution majeure du périmètre fonctionnel.
>
> Dernière mise à jour : 2026-12-04 — *Suivi d’un dossier : perception et réintégration,
> journal des mouvements, export de l'inventaire et du journal (décision 38) ; une lecture
> sans effet ne vibre plus (décision 39) ; mode et formule retenus par dossier (décision 40) ;
> mise à jour cherchée à chaque ouverture (décision 41) ; parenthèses d'une formule OCR
> mises bout à bout (décision 42)*

---

## 1. But de l'application

**ScanList** est une application Android native de **scan à la chaîne** destinée à l'inventaire
et au contrôle de matériel physique.

L'utilisateur pointe la caméra sur un marquage (QR code, code-barres, ou texte imprimé) ;
l'application **enregistre automatiquement la valeur détectée en mémoire et repasse
instantanément en analyse**, sans aucune validation manuelle. Objectif de terrain : relever
le marquage de 10 batteries matérielles en quelques secondes, sans jamais reposer la main
sur l'écran.

**Cas d'usage principal :** inventaire de parc matériel (batteries, équipements, racks),
puis contrôle de conformité par comparaison avec une liste de référence.

## 2. Utilisateur et matériel cible

| Élément | Valeur |
|---|---|
| Appareil de référence | Samsung Galaxy S25 |
| Plateforme | Android natif (pas de cross-platform) |
| Langue de l'interface | **Français uniquement** |
| Contexte d'usage | Terrain, potentiellement hors-ligne, une seule main |

L'application doit fonctionner **100 % hors-ligne** : aucune dépendance réseau pour le scan,
l'OCR, le stockage ou la comparaison. Le réseau n'est sollicité que par le client mail tiers
au moment de l'export et, **depuis la décision 34**, par la mise à jour de l'application
(GitHub), qui se tait quand il manque.

## 3. Périmètre fonctionnel

### 3.1 Modes de scan (mutuellement exclusifs)

Le mode est **choisi explicitement avant chaque scan**, jamais deviné. C'est une exigence
anti-erreur : en mode « QR Code », un code-barres présent dans le champ est ignoré, et
réciproquement.

- **OCR** — reconnaissance de texte, filtrée par une formule regex
- **Code 2D** — QR Code, **PDF417** (empilé, multi-rangées), **Data Matrix**, **Aztec**
  *(élargi le 2026-09-15, voir décision 21 ; s'appelait « QR Code » auparavant)*
- **Code-barres** — 1D uniquement, une seule rangée (EAN, UPC, Code 128, Code 39, ITF…)
- **NFC/RFID** — puce ou étiquette sans contact *(ajouté le 2026-08-21, voir décision 17)*

> La frontière **1D / 2D** entre les deux modes optiques est ce qui fait tenir l'exigence
> anti-erreur : une étiquette industrielle porte souvent un code linéaire **et** un code
> 2D qui n'encodent pas la même chose. Un mode qui décoderait les deux créerait deux
> lignes pour un seul objet.

### 3.2 Règles de capture

- **Scan à la chaîne** : écriture automatique en base + retour immédiat à l'analyse.
  Aucune boîte de dialogue bloquante. Retour utilisateur par vibration + son court —
  **le son pour le seul scan réussi** depuis la décision 33, **la vibration aussi**
  depuis la décision 39.
- **Multi-codes sur une image** : si plusieurs codes sont détectés dans la même frame,
  chacun crée **sa propre ligne**.
- **Pas de doublon** : la portée est **le dossier courant**. Une valeur déjà présente dans
  le dossier est refusée (feedback distinct : vibration double). La même valeur peut
  exister dans un autre dossier. *(Depuis la décision 39, un doublon ne fait plus rien :
  ni son, ni vibration.)*
- **Vérification par consensus contre les erreurs optiques** *(décision 19)* : en scan de
  dossier, une valeur n'est enregistrée qu'après avoir été lue **identique X fois** avant
  d'être validée (3 en QR Code / Code-barres, 5 en OCR). Ne s'applique **pas** à la
  fonction Comparer, dont le verdict reste rendu sur une seule lecture.

### 3.3 Module OCR — formules regex

L'OCR brut renvoie trop de bruit (étiquettes, mentions légales, numéros parasites). Le
filtrage se fait donc par **expressions régulières écrites à la volée** :

- L'utilisateur saisit une regex directement depuis l'écran de scan OCR.
- ~~Un **aperçu en direct** montre ce que la regex capture sur le flux caméra avant de valider.~~
  → **retiré le 2026-10-26** à la demande de l'utilisateur, avec le texte lu : voir décision 26.
- La regex est **enregistrée avec un nom** dans une bibliothèque locale, réutilisable pour
  tout scan futur.
- Chaque correspondance (`match`) dans le texte reconnu produit **une ligne distincte**.
- Une regex invalide n'est jamais appliquée : l'utilisateur est averti à la saisie.
- **Depuis la décision 25**, un **générateur** propose plusieurs formules commentées à
  partir d'un exemple de valeur (`1GH546`), sans IA : l'utilisateur n'a plus à écrire la
  regex lui-même.

> **Depuis la décision 20**, la même bibliothèque de formules sert aussi de **filtre de
> conformité optionnel** en QR Code et Code-barres. Différence avec l'OCR : la formule
> doit correspondre à la valeur **en totalité** (validation), pas en isoler un fragment
> (extraction) — pas de choix de groupe capturant, pas d'armement de la capture. Une
> formule vide n'est pas un filtre : tout est accepté, comme avant cet ajout.

### 3.4 Fonctionnalité « Comparer »

1. L'utilisateur charge une **liste de référence** en mémoire, depuis un dossier existant
   de l'application **ou** depuis un fichier `.csv` importé.
2. Il lance ensuite le scan physique du matériel (mode OCR / QR / Code-barres / NFC-RFID
   au choix).
3. Chaque élément scanné est confronté à la liste de référence, en temps réel.

**Principe (précisé par l'utilisateur le 2026-08-21) :** la fonction Comparer sert à
**valider la présence physique** des éléments d'une liste de référence. **Seule la liste
de base change de couleur.** Elle naît entièrement en rouge et chaque entrée passe au vert
quand elle est lue.

| Couleur | État | Signification |
|---|---|---|
| 🔴 **Rouge** | Manquant | État initial de **toute** la référence : présence non encore validée |
| 🟢 **Vert** | Trouvé | Présence physique confirmée par une lecture |

**Un numéro physique inconnu de la liste n'est pas pris en compte** : ni compté, ni affiché,
ni enregistré. Il n'existe donc pas de troisième état. L'application le signale seulement
sur le moment — bip grave, vibration longue et bandeau gris fugace — pour que l'opérateur
sache qu'il vient de viser autre chose que ce qu'il contrôle. Cette signalisation ne laisse
aucune trace. *(Depuis la décision 33, le bip grave est retiré : restent la vibration
longue et le bandeau.)* *(Depuis la décision 39, la vibration longue est retirée aussi :
le bandeau étant à durée 0, une lecture hors liste ne se signale plus du tout.)*

- **Cas d'erreur** (lecture illisible, valeur vide, échec de décodage) : **ne rien faire**.
  Pas de message d'erreur, pas d'enregistrement, le scan continue.
- Les résultats d'une session de comparaison sont **enregistrables dans un dossier unique**,
  distinct des dossiers de scan simple. Ce dossier ne reçoit que les éléments validés ; les
  manquants ne sont portés que par le `.csv` de la session.

### 3.5 Persistance et reprise

- Les éléments scannés sont regroupés en **dossiers** consultables.
- Un scan antérieur peut être **repris** pour incrémenter une liste existante.
- *(Ajouté le 2026-12-02, décision 40.)* Un dossier **retient son dernier mode de scan et
  sa dernière formule** : « Reprendre le scan », comme Perception et Réintégration,
  ouvre la caméra directement dans ce mode, avec cette formule. Le mode s'affiche dans
  une **pastille** sous le titre de l'écran de scan ; la toucher ouvre le menu des quatre
  modes. La formule retenue est celle qui servait, enregistrée dans la bibliothèque ou
  non ; le filtre des codes est retenu de la même façon. Une comparaison faite d'un
  dossier s'ouvre dans le mode et la formule de ce dossier ; faite d'un fichier `.csv`,
  elle demande son mode la première fois, puis le retient.

### 3.5 bis Noms attribués : « qui a quoi » *(ajouté le 2026-12-02, décision 36)*

- Chaque numéro d'un dossier peut recevoir **un nom** : la personne qui détient le
  matériel. Le but est d'obtenir la liste de qui a quoi.
- **Toucher une ligne** — sur la fiche du dossier ou dans Consulter — ouvre la fenêtre
  « Attribuer un nom ». Les noms déjà saisis, tous dossiers confondus, y sont proposés :
  un appui sur l'un d'eux l'attribue. Champ vidé puis « Valider » : le nom est retiré.
- **Le nom passe avant le numéro** : nom en gras, numéro en petit dessous. Un numéro
  sans nom s'affiche comme avant, avec « Ajouter un nom ».
- **Import** : « Importer des noms », sur la fiche du dossier, relit le `.csv` exporté
  du dossier une fois sa colonne « nom » remplie dans un tableur. Un résumé précède
  toute écriture ; un numéro du fichier absent du dossier est ignoré et signalé.
- Le scan et la fonction Comparer **ne changent pas** : ils continuent de ne connaître
  que les numéros.

### 3.5 ter Suivi : perception et réintégration *(ajouté le 2026-12-02, décision 38)*

- Depuis la fiche d'un dossier, **« Suivi »** ouvre l'état du stock de cette liste :
  chaque numéro y est un **article**, **en stock** ou **perçu** par quelqu'un. Le nom
  porté par un numéro (§ 3.5 bis) est celui qui détient l'article : un numéro nommé est
  perçu, un numéro sans nom est en stock.
- **Perception** : un article en stock part au nom de quelqu'un. Le nom est
  **obligatoire** et se donne d'abord ; chaque article lu ensuite part à ce nom, sans
  retoucher l'écran. « Changer » passe à la personne suivante. La date et l'heure sont
  celles de la lecture.
- **Réintégration** : un article perçu, une fois lu, rentre en stock. Aucun nom n'est
  demandé ; le journal garde celui de la personne qui le rend.
- **Refus** : un article déjà perçu ne change pas de main (il doit d'abord rentrer) ; un
  article déjà en stock ne se réintègre pas. **Un refus ne fait rien** : ni son, ni
  vibration, ni bandeau.
- **Numéro absent du dossier**, lu en perception : une fenêtre demande confirmation.
  « Ajouter » le fait entrer dans le dossier comme une capture ordinaire, puis le fait
  percevoir par la personne en cours ; « Annuler » n'écrit rien. En réintégration, un
  numéro inconnu est ignoré.
- **Lectures répétées** : un mouvement ne compte qu'après 3 lectures identiques, 5 en
  OCR, comme pour remplir un dossier.
- **Journal** : chaque mouvement y est écrit — sens, numéro, nom, date. Il ne se corrige
  pas et ne s'efface pas : une erreur se rattrape par le mouvement inverse, et les deux
  lignes restent. Un nom posé, retiré ou importé hors de l'écran Suivi (§ 3.5 bis) y
  est écrit aussi. Le journal ne part qu'avec son dossier ; la fenêtre de suppression
  le dit.
- **Historique** : un bouton de l'en-tête de l'écran Suivi ouvre le journal, le plus
  récent en haut.
- **Code couleur** : une bande **verte** (en stock) ou **orange** (perçu) sur le bord de
  chaque ligne ; les deux compteurs de l'en-tête portent les mêmes couleurs. La couleur
  n'est jamais le seul repère : un article perçu montre un nom, un article en stock son
  numéro et « En stock ».
- Nouveau scan, « Reprendre le scan » et Comparer **ne changent pas**.

### 3.5 quater Import d'un dossier et partage entre deux téléphones *(ajouté le 2026-12-05, décisions 44 à 47)*

- **Importer** : dans Dossiers comme dans Comparer, une icône en haut à droite de
  l'en-tête ouvre une feuille : « Fichier .csv » ou « Autre téléphone ».
- **Fichier .csv dans Dossiers** : il devient un nouveau dossier, au nom du fichier,
  avec ses numéros et ses noms s'il en a — l'export d'un dossier, l'inventaire d'un
  dossier suivi ou une simple liste de numéros. Les noms entrent au journal comme par
  « Importer des noms ». Un résumé précède l'écriture.
- **Envoyer à un téléphone** : depuis la fiche d'un dossier (bouton « Importer /
  exporter », qui ouvre « Exporter en .csv », « Envoyer à un téléphone » et « Importer
  des noms »), ou depuis une comparaison (l'icône « Exporter » ouvre « Exporter en
  .csv » ou « Envoyer à un téléphone »). Le téléphone affiche **un seul QR code**, qui
  ne porte que de quoi relier les deux téléphones ; l'autre le lit par « Autre
  téléphone », les deux se relient par les services Google « Appareils à proximité »
  (Bluetooth puis Wi-Fi direct, sans Internet), et le dossier passe.
- **Ce qui part** : le dossier entier — numéros, noms, journal des mouvements, mode et
  formules ; ou la comparaison avec ses rouges et ses verts, son mode et sa formule.
- **À l'arrivée** : un résumé, rien n'est écrit avant « Importer ». Si le nom existe
  déjà, le téléphone fait choisir, sans rien cocher d'avance : « Nouveau dossier » (à
  côté, « Nom (2) ») ou « Fusionner ». En fusion, les numéros nouveaux entrent, les deux
  journaux sont réunis sans doublon et chaque article suit son mouvement le plus
  récent ; pour une comparaison, ce qui est vert d'un côté passe au vert.
- **Quand ça ne passe pas** : autorisation refusée, Bluetooth ou Wi-Fi éteint, liaison
  coupée (rien n'est écrit), versions différentes — un écran, une phrase, un bouton.
- Il faut les services Google sur les deux téléphones ; Android demande une fois
  l'autorisation « Appareils à proximité » (la position avant Android 12).

### 3.6 Export

- Export de n'importe quel dossier au format **`.csv`**.
- Nom du fichier d'export choisi par l'utilisateur.
- **Dossier suivi** (décision 38) : dès que son journal porte un mouvement, un dossier
  s'exporte en **deux fichiers envoyés ensemble**, `<nom> inventaire <AAAA-MM-JJ>.csv`
  (chaque article, en stock ou perçu, par qui et depuis quand) et
  `<nom> journal <AAAA-MM-JJ>.csv` (chaque mouvement, dans l'ordre). L'utilisateur ne
  choisit alors que le début du nom. Un dossier sans mouvement s'exporte comme avant.
- Envoi par **email via Intent Android** : l'application génère le `.csv` et ouvre le client
  mail du téléphone avec la pièce jointe, le destinataire et l'objet pré-remplis depuis les
  préférences d'envoi. **Aucun identifiant mail n'est stocké dans l'application.**

## 4. Architecture des menus (spécification stricte)

Cette hiérarchie est **imposée** et doit être respectée scrupuleusement.

```
MENU PRINCIPAL
│
├── DOSSIERS  (liste déroulante des dossiers existants)
│   ├── Consulter                     → détail de la liste
│   │   └── Lancer la fonction Comparer
│   ├── Exporter en .csv
│   │   ├── Choisir le nom du fichier d'export
│   │   └── Configurer les préférences d'envoi
│   └── Reprendre le scan
│       ├── Scan OCR
│       ├── Scan Code 2D
│       ├── Scan Code-barres
│       └── Scan NFC/RFID
│
├── COMPARER
│   ├── Depuis un Dossier local
│   │   └── Lancer le Scan  (OCR | Code 2D | Code-barres | NFC/RFID)
│   └── Depuis un Import .csv
│       └── Lancer le Scan  (OCR | Code 2D | Code-barres | NFC/RFID)
│
└── NOUVEAU SCAN
    ├── OCR
    ├── Code 2D
    ├── Code-barres
    └── NFC/RFID
```

> L'entrée « QR Code » est devenue « Code 2D » le 2026-09-15 (décision 21). Le nombre
> d'entrées et la structure sont inchangés : c'est un élargissement de périmètre, pas
> une nouvelle branche.

> Le NFC/RFID est un quatrième mode, ajouté après la spécification initiale (décision 17).
> Il s'insère dans les trois mêmes sous-menus que les trois modes d'origine, sans créer
> de nouvelle branche : le composant `ScanModePicker` étant partagé par les trois, un seul
> ajout suffit à le proposer partout où « OCR | QR Code | Code-barres » apparaissait.

> L'entrée « Test du badge » de la décision 22 a été **retirée le 2026-09-25**
> (décision 24) : elle n'existe plus, nulle part dans le menu.

> **Depuis le 2026-10-27 (décision 28), le MENU PRINCIPAL n'est plus un écran.** Ses
> trois branches sont les onglets d'une **barre de navigation en bas de l'écran**
> (Dossiers · Comparer · Nouveau scan), visible sur les trois écrans racines seulement,
> et l'application **s'ouvre sur NOUVEAU SCAN** (choix du mode). Tout ce qui est sous
> les trois branches est inchangé. Choix de l'utilisateur parmi cinq variantes, en
> connaissance de cause : c'est une modification de la hiérarchie imposée ci-dessus.

> **Depuis le 2026-12-02 (décision 40), le choix du mode ne reste que sous NOUVEAU
> SCAN.** « Reprendre le scan » et « Lancer le Scan » ouvrent la caméra dans le dernier
> mode du dossier ou de la comparaison ; les quatre modes restent à portée, dans le menu
> de la pastille du mode, sur l'écran de scan. Seule une comparaison faite d'un fichier
> `.csv` passe encore par le choix du mode, la première fois. Demandé par l'utilisateur :
> c'est une modification de la hiérarchie imposée ci-dessus.

> **Depuis le 2026-10-27 (décision 30), l'onglet COMPARER montre directement les dossiers
> et les imports `.csv`**, rangés par date, sous un bouton « Importer un fichier .csv » :
> « Depuis un Dossier local » et « Depuis un Import .csv » ne sont plus un écran à part,
> ils sont fondus dans cette liste. Chaque ligne déjà comparée porte l'avancement de sa
> dernière comparaison et « Reprendre ». « Lancer le Scan » et le choix du mode sont
> inchangés. Choix de l'utilisateur, ici encore en connaissance de cause.

> **Depuis le 2026-12-02 (décision 36), la fiche d'un dossier porte une quatrième
> commande, « Importer des noms »**, sous « Consulter » et « Exporter en .csv ». Les trois
> entrées de la spécification sont inchangées ; toucher une valeur, sur la fiche ou dans
> Consulter, lui attribue un nom.

> **Depuis le 2026-12-02 (décision 38), la fiche d'un dossier porte une cinquième
> commande, « Suivi »**, sous « Reprendre le scan ». Elle ouvre l'état du stock du
> dossier, d'où partent « Perception » et « Réintégration » — chacune passe par le choix
> du mode, comme « Reprendre le scan » — et, par un bouton de l'en-tête, « Historique ».
> « Suivi » est le bouton principal de la fiche ; « Reprendre le scan » prend la couleur
> des autres commandes. Les trois entrées de la spécification sont inchangées.

> **Depuis le 2026-12-05 (décisions 44 à 47), l'import et le partage :** DOSSIERS et
> COMPARER portent une icône en haut à droite de l'en-tête, qui ouvre « Fichier .csv »
> ou « Autre téléphone » ; dans COMPARER, elle remplace le bouton « Importer un fichier
> .csv ». La fiche d'un dossier remplace « Exporter en .csv » et « Importer des noms »
> par un seul bouton, « Importer / exporter », qui ouvre « Exporter en .csv »,
> « Envoyer à un téléphone » et « Importer des noms » ; « Consulter » prend toute la
> largeur. Sur une comparaison, l'icône « Exporter » ouvre « Exporter en .csv » ou
> « Envoyer à un téléphone ». Choix de l'utilisateur sur aperçus, en connaissance de
> cause : c'est une modification de la hiérarchie imposée ci-dessus.

## 5. Décisions validées avec l'utilisateur

| # | Question | Décision retenue | Date |
|---|---|---|---|
| 1 | Envoi de l'export CSV | **Intent Android** vers le client mail, préférences pré-remplies | 2026-08-20 |
| 2 | Portée de la déduplication | **Par dossier** | 2026-08-20 |
| 3 | Élément scanné hors référence | ~~Enregistré et affiché en gris (intrus)~~ → **révisé le 2026-08-21** : voir décision 14 | 2026-08-20 |
| 4 | Langue de l'interface | **Français uniquement** | 2026-08-20 |
| 5 | Stack technique | Laissée au choix du développeur → voir `outils.md` | 2026-08-20 |
| 6 | Stockage local | Laissé au choix du développeur → voir `outils.md` | 2026-08-20 |
| 7 | Gestion des cas d'erreur | **Ne rien faire** | 2026-08-20 |
| 8 | Format du texte OCR | Regex **écrites à la volée** puis enregistrées pour réutilisation | 2026-08-20 |
| 9 | Comparaison des valeurs | **Insensible à la casse**, espaces de bord retirés et espaces internes réduits. Un relevé OCR ne restitue pas toujours la casse d'origine ; sans cette normalisation, `bat-001` produirait un faux « manquant ». Modifiable via `CompareEngine(caseSensitive = true)`. | 2026-08-20 |
| 10 | Architecture cible de l'APK | **release : arm64-v8a** (Galaxy S25) — divise la taille par ~4, les modèles ML Kit embarqués étant livrés pour quatre ABI. **debug : arm64-v8a + x86_64** — un APK arm64 seul refuse de s'installer sur l'émulateur x86_64 (`INSTALL_FAILED_NO_MATCHING_ABIS`). | 2026-08-20 |
| 11 | Modèles de données | Les **entités Room servent directement de modèles métier**, la logique étant isolée dans `domain/`. Évite plusieurs centaines de lignes de mapping sans bénéfice. | 2026-08-20 |
| 12 | Armement de la capture OCR | En OCR, la capture doit être **démarrée explicitement** ; toute modification de la formule la désarme. Sans cela, une formule en cours de frappe enregistrerait des dizaines de valeurs parasites. QR et code-barres restent immédiats. | 2026-08-20 |
| 13 | Messages d'erreur de formule | Les messages de `PatternSyntaxException` sont **traduits en français** dans `RegexRuleEngine`. La JVM ne les localise pas et afficherait « Missing closing bracket… » dans une interface entièrement française. La position de la faute est conservée. | 2026-08-20 |
| 14 | **Sens de la comparaison** *(remplace la décision 3)* | **Seule la liste de base change de couleur.** Elle part **entièrement en rouge** (présence non validée) et chaque entrée passe au **vert** quand elle est lue. Un numéro physique inconnu **n'est pas du tout pris en compte** : aucun enregistrement, aucun compteur, aucune ligne. Il n'est signalé que sur le moment (bip grave + bandeau gris fugace), sans laisser de trace. L'état « intrus » disparaît donc du modèle. | 2026-08-21 |
| 15 | Table `intruder_entries` | **Conservée dans le schéma mais plus jamais alimentée.** La supprimer changerait l'empreinte du schéma Room et imposerait une migration destructive à l'application déjà installée sur le S25. Elle disparaîtra au prochain changement de version de base. | 2026-08-21 |
| 16 | Export d'une session de comparaison | Un bouton **« Exporter »** sur l'écran de session produit un `.csv` à colonne `etat` (`MANQUANT` puis `TROUVE`). C'est le **seul document qui porte les manquants** : le dossier de résultat, lui, ne contient que les éléments réellement lus. | 2026-08-21 |
| 17 | **Ajout d'un quatrième mode : NFC/RFID** | Demandé par l'utilisateur après la phase 8. Rejoint les trois modes existants dans les trois mêmes sous-menus (Reprendre le scan, Lancer le scan depuis Comparer, Nouveau scan), sans nouvelle branche de menu. Valeur retenue : contenu **NDEF texte si présent, sinon UID matériel en hexadécimal** — la plupart des tags d'inventaire bon marché n'ont pas de contenu NDEF. Lecture pilotée par `NfcAdapter.enableReaderMode`, armée/désarmée sur `ON_RESUME`/`ON_PAUSE` de l'écran. Choix technique du développeur, à confirmer si le terrain révèle un besoin différent (ex. lire un identifiant applicatif précis plutôt que l'UID brut). | 2026-08-21 |
| 18 | Feedback NFC | Même vocabulaire sonore/haptique que les autres modes (`ScanFeedback.success/duplicate`) — pas de signal dédié. Un tag hors liste de référence en mode Comparer déclenche le même bandeau gris fugace « hors liste » que pour les codes optiques (décision 14) : aucune règle spécifique au NFC. | 2026-08-21 |
| 19 | **Vérification par consensus contre les erreurs optiques** | Demandé par l'utilisateur : l'OCR et le décodage code-barres se trompent à cause de l'optique (angle, reflet, étiquette abîmée). Une valeur n'est enregistrée qu'après avoir été lue **identique X fois** avant validation — **3** en QR Code / Code-barres (~100 ms de tenue caméra à la cadence capteur), **5** en OCR (bruit par frame plus élevé, coût par lecture plus faible). Seuils figés en dur pour cette première version, à ajuster lors du test terrain S25 (phase 10) si besoin. Le débouncer de 1,5 s (décision antérieure, non renumérotée) change de rôle : il n'est plus un pré-filtre anti-rafale mais un **verrou anti-rebond posé après validation**, sans quoi il écarterait les lectures 2 et 3 avant que le consensus ne les compte. **Portée limitée au scan de dossier** : la fonction Comparer garde son verdict sur une seule lecture (choix explicite de l'utilisateur, la fausse alarme « hors liste » sur une frame isolée y subsiste), et le mode NFC n'est pas concerné (pas de bruit optique, débouncer seul). **Garde d'ambiguïté additionnelle**, proposée par le développeur et validée par l'utilisateur après discussion : le filtre regex ne couvre pas les confusions *à l'intérieur* d'une même classe de caractères (`8`↔`6`, `C`↔`G`…), qu'un format bien formé laisse passer sans broncher. Si une valeur nouvellement vue est à une lettre près (substitution, insertion ou suppression) d'une valeur en cours de comptage, et que les deux n'ont **jamais figuré ensemble dans une même image**, les deux compteurs repartent à zéro plutôt que de laisser le hasard trancher laquelle atteint le seuil en premier. La condition « jamais coexisté » est essentielle : deux numéros de série séquentiels lus ensemble dans la même image (cas fréquent en inventaire de rack) sont deux objets réels distincts et ne doivent jamais s'annuler. Désactivée en QR Code, dont la correction d'erreur Reed-Solomon rend une mauvaise lecture pratiquement impossible. | 2026-08-24 |
| 20 | **Extension du filtre regex au QR Code et au Code-barres** | Jusque-là réservé à l'OCR (décision 8). Nécessaire car deux symbologies décodées par l'application (`CODE_39` sans clé, `ITF`) n'ont aucun contrôle d'intégrité côté ML Kit, à la différence d'EAN/UPC/Code 128 qui embarquent leur propre checksum — sans filtre, une lecture erronée mais bien formée n'est arrêtée que par le consensus (décision 19), jamais par la regex. Même bibliothèque de formules que l'OCR, mais rôle différent : **correspondance totale** de la valeur (validation), pas extraction d'un fragment dans du texte libre — pas de choix de groupe capturant, pas d'armement de la capture (un code décodé est déjà une valeur complète). Formule vide = aucun filtre, comportement inchangé par rapport à avant cette décision. | 2026-08-24 |

| 21 | **Élargissement du mode QR Code à toute la famille 2D** | Demandé par l'utilisateur après avoir rencontré sur le terrain une étiquette portant un code-barres **en plusieurs étages** que l'application ne savait pas lire. Choix retenu par l'utilisateur après analyse : **élargir le mode « QR Code » existant** plutôt que créer un cinquième mode ou élargir « Code-barres ». Le mode est renommé **« Code 2D »** et décode QR Code, **PDF417**, **Data Matrix** et **Aztec** ; **« Code-barres » reste strictement linéaire**. Trois conséquences techniques : la constante `ScanMode.QR_CODE` **garde son nom** (elle est persistée telle quelle en base, la renommer imposerait une migration aux dossiers déjà scannés) ; la résolution d'analyse passe à **1080p pour ce seul mode**, les modules d'un PDF417 étant bien plus fins que ceux d'un QR de même encombrement ; la garde d'ambiguïté du consensus **reste désactivée** sur ce mode, les quatre formats portant tous une correction Reed-Solomon. **Limite assumée :** les autres familles de codes empilés (Codablock F, Code 16K, Code 49, MicroPDF417) restent illisibles — voir § 8 de `workflow.md`. | 2026-09-15 |
| 22 | **Écran de test du badge sans contact** | ~~Demandé par l'utilisateur pour tester physiquement une identification par certificat et défi-réponse sur le badge des magasiniers.~~ → **retiré le 2026-09-25** : voir décision 24 | 2026-09-24 |
| 23 | **SuivieMAT est une application distincte de ScanList** | ScanList est une **application indépendante**, sans rapport avec ce dépôt, que l'utilisateur garde en l'état sur son téléphone. Or ce dépôt utilisait encore `applicationId = com.scanlist.app` et le nom affiché « ScanList », hérités du projet d'origine — les deux applications se seraient donc superposées (même identifiant Android = conflit d'installation, même nom affiché = confusion). **`applicationId` renommé en `com.suiviemat.app`, nom affiché en « SuivieMAT »** ; c'était déjà signalé, sans être tranché, à la proposition D10 de `plan-suivimat.md`. Le *namespace* Kotlin du code source reste `com.scanlist.app` (renommer le `package` de tous les fichiers n'aurait aucun effet sur la coexistence des deux applications, pour un chantier mécanique important) — Android distingue explicitement les deux : seul l'`applicationId` compte pour l'installation. **Conséquence assumée : nouvelle application du point de vue d'Android**, sans lien avec un éventuel test antérieur fait sous l'ancien identifiant — cohérent avec le fait qu'aucune donnée réelle n'existe encore (phases 9-10 non commencées). | 2026-09-25 |
| 24 | **Retrait de l'écran de test du badge, identification arrêtée au niveau 1** | Le badge testé par l'utilisateur s'est révélé être une **carte CIMS** (ministère des Armées), dont l'authenticité ne peut pas être vérifiée par cette application (autorité de certification interne au ministère). **L'écran « Test du badge » et toute sa logique (`domain/card/`, `ui/cardtest/`, `scanner/CardTestReader.kt`) sont retirés du code**, avec leurs tests. **Décision de l'utilisateur : l'identification par carte se limite au niveau 1** — lecture de l'identifiant (UID) de la carte via le mode NFC déjà existant (`ScanMode.NFC`), sans matériel de test à fabriquer. Détail dans `plan-suivimat.md` § 10 ter. | 2026-09-25 |
| 25 | **Générateur de formules regex à partir d'exemples, sans IA** | Demandé par l'utilisateur : obtenir plusieurs formules commentées à partir d'un exemple de valeur (`1GH546`), depuis la sélection de formule de chaque champ. Une IA embarquée a été étudiée puis écartée : Gemini Nano (ML Kit Prompt API) ne cite pas le Galaxy S25 parmi les appareils compatibles (liste officielle consultée le 2026-10-26), un modèle embarqué (Gemma 3 1B, environ 500 Mo) multiplierait la taille de l'APK pour un résultat peu fiable sur les regex. **Choix validé par l'utilisateur : générateur déterministe** (`domain/regex/RegexSuggester`). L'exemple est découpé en blocs (chiffres, majuscules, minuscules, caractères fixes) dont on dérive jusqu'à cinq formules, de la plus stricte à la plus large : format exact, majuscules ou minuscules, séparateurs tolérés, début fixe, longueurs libres. Chacune est **vérifiée par le moteur contre les exemples avant d'être affichée**, avec un commentaire et une valeur d'illustration (« Accepte aussi » / « Refuse ») elle aussi vérifiée. Plusieurs exemples séparés par une virgule donnent des plages de longueur (`\d{3,4}`) ; des exemples de structures différentes sont signalés sans proposition. Bouton à côté du champ de formule, en OCR comme dans le filtre de conformité Code 2D / code-barres. La formule choisie suit le chemin d'une formule tapée à la main : en OCR, elle désarme la capture (décision 12). **Non retenu dans cette version** : la saisie en phrase (« 1 chiffre, 2 lettres, 3 chiffres »), l'utilisateur ayant choisi la saisie par exemple. | 2026-10-26 |
| 26 | **Panneau de formule épuré, outils sous le champ** | Demandé par l'utilisateur, capture d'écran à l'appui : **retrait de tout ce qui séparait le champ « Formule regex » du bouton « Démarrer la capture »** en OCR, soit l'aperçu en direct des correspondances et le texte lu (« Voir le texte lu »). Les outils de formule passent **sous le champ**, en **trois boutons de largeur égale avec icône et libellé**, libellés choisis par l'utilisateur : **« Info »** (aide-mémoire regex), **« Regex Auto »** (générateur, décision 25), **« Enregistré »** (formules enregistrées). Même rangée dans le filtre de conformité Code 2D / code-barres, par cohérence (choix du développeur : le bouton « Info » y apparaît, il n'y existait pas). Conséquences techniques : plus aucune extraction regex par image tant que la capture OCR est désarmée (allège le thread d'analyse) ; le panneau OCR prend la hauteur de son contenu au lieu de 40 % de l'écran, la caméra récupère la place. **Conservé** : le choix du groupe capturant, qui n'apparaît que si la formule contient un groupe. **Contrepartie assumée** : une formule ne se vérifie plus sur l'étiquette avant d'armer la capture ; le générateur, lui, contrôle chaque proposition contre l'exemple saisi. | 2026-10-26 |
| 27 | **Refonte de l'interface : style « Bleu de travail »** | Demandé par l'utilisateur : revoir toute l'interface en s'appuyant sur les guides *impeccable* (`github.com/pbakaus/impeccable`, mode « Operate » et règles Android), avec **un style uniforme**, **cinq variantes proposées à chaque changement** et le choix demandé **par notification**. Étape 1 (style global) : cinq directions présentées sur un canevas de maquettes, mêmes trois écrans à contenu réaliste — A Kraft & acier, B Étiquette thermique, C Bleu de travail, D Signalétique d'entrepôt, E Material You natif. **Choix de l'utilisateur : C.** En-tête de chaque écran teint du bleu des tenues de travail (`#22386F`, plus sombre en thème nuit) avec grand titre blanc ; contenu clair sur fond gris bleuté, cartes blanches arrondies ; grands caractères (**Source Sans 3**) et valeurs en **Source Code Pro**, polices **embarquées** (application hors-ligne) ; **le compteur qui compte vit dans l'en-tête** (captures d'un scan, éléments d'un dossier, avancement d'une comparaison). « Nouveau scan » et le dernier mode utilisé sont teints du bleu de l'en-tête. **Inchangés** : le code rouge / vert de Comparer (décision 14), le gris réservé aux bandeaux passagers, la hiérarchie des menus (§ 4). Étapes suivantes, chacune en cinq variantes soumises à l'utilisateur : menu principal, choix du mode, écran de scan, dossiers, comparer, export et fenêtres de formules. | 2026-10-26 |
| 28 | **Le menu principal devient une barre de navigation** *(modifie le § 4)* | Étape 2 de la refonte (décision 27) : cinq organisations du menu principal présentées sur le canevas — trois cartes, « Nouveau scan » d'abord, entrées à portée de pouce, reprise rapide du dernier dossier, barre de navigation Android. **Choix de l'utilisateur : la barre de navigation**, sachant qu'elle modifie la hiérarchie imposée. L'écran « Menu principal » disparaît ; ses trois branches deviennent les onglets d'une barre en bas de l'écran (Dossiers · Comparer · Nouveau scan, dans l'ordre du menu qu'ils remplacent), affichée **sur les trois écrans racines seulement** (les écrans plus profonds gardent leur flèche de retour, l'écran de scan garde toute sa hauteur pour la caméra). L'application **s'ouvre sur Nouveau scan** : un appui de moins pour lancer un inventaire. Retour système : d'un onglet vers Nouveau scan, puis sortie de l'application (comportement standard d'Android). Rien ne change sous les trois branches. | 2026-10-27 |
| 29 | **Écran de scan : caméra pleine hauteur, tiroir, formule en pastille** *(révise la disposition de la décision 26)* | Étape 4 de la refonte (décision 27) : cinq dispositions de l'écran de scan présentées sur le canevas, en Code 2D et en OCR. **Choix de l'utilisateur : « Caméra pleine + tiroir ».** La caméra occupe toute la hauteur sous l'en-tête ; les résultats (captures, ou liste de référence en comparaison) vivent dans un **tiroir** qui montre les deux dernières lignes et se déplie d'un appui ou d'un glissement. La formule se replie en une **pastille** posée sur l'image ; un appui ouvre une feuille d'édition qui garde **le champ, les trois outils dessous (« Info », « Regex Auto », « Enregistré ») et le groupe capturé** — la décision 26 est respectée dans cette feuille. Ce qui change par rapport à la décision 26 : le bouton « Démarrer / Arrêter la capture » n'est plus sous le champ mais **flottant au bas de l'image**, sous le pouce. Armement explicite de la capture OCR (décision 12) et bandeau de dernière lecture à durée 0 inchangés. | 2026-10-27 |
| 30 | **Onglet Comparer : dossiers et imports par date, avec l'avancement des comparaisons** *(modifie le § 4)* | Étape 6 de la refonte (décision 27) : cinq présentations de l'onglet et de la session sur le canevas, puis, à la demande de l'utilisateur, cinq mélanges de deux d'entre elles (« l'affichage de C avec la barre d'avancement de B »). **Choix de l'utilisateur : G, « avancement dans la liste ».** L'onglet Comparer montre directement les dossiers, rangés par date comme l'onglet Dossiers, sous un bouton « Importer un fichier .csv » : l'écran intermédiaire « Depuis un dossier local / Depuis un import .csv » disparaît. Un dossier déjà utilisé par une comparaison porte, sous sa ligne, l'avancement de la **dernière** (reste à valider, compte, barre verte sur fond rouge) et « Reprendre » ; un import `.csv` prend place à sa date avec son avancement. Les sessions deviennent ainsi **reprenables** : auparavant, une session quittée ne se retrouvait plus. Un appui sur un dossier déjà comparé demande s'il faut reprendre ou repartir d'une nouvelle comparaison (sinon l'avancement disparaîtrait derrière une liste toute rouge). Écran de session : le reste à valider en grand dans l'en-tête avec la barre, un sélecteur « À valider / Validés », « Lancer le scan » fixé en bas ; « Enregistrer dans un dossier » et « Exporter » passent en icônes dans l'en-tête, avec « Supprimer la comparaison » dans le menu — choix du développeur : les sessions étant désormais visibles, il faut pouvoir les retirer. Code rouge / vert (décision 14) inchangé. | 2026-10-27 |
| 31 | **Fenêtres de formules : on coche, puis un seul bouton** | Étape 7 de la refonte (décision 27), dernière : cinq présentations de l'export, des préférences d'envoi et des fenêtres de formules sur le canevas. **Choix de l'utilisateur : A pour l'export et les préférences** (inchangés), **C pour les formules.** « Regex Auto » : les propositions deviennent une liste à cocher, la plus stricte cochée d'office ; la proposition cochée déplie son explication et son exemple vert ou rouge ; un seul bouton fixe en bas, « Utiliser cette formule », l'applique. « Enregistré » : même principe, la formule en service cochée d'office et repérée « Active », « Appliquer » en bas (grisé tant qu'on n'en a pas coché une autre, puisque réappliquer la même ne ferait que désarmer la capture) ; la suppression passe par le menu ⋮ de la ligne au lieu d'une corbeille à portée de doigt ; « Enregistrer la formule actuelle » demande le nom dans une fenêtre. Toutes les fenêtres de formules, aide comprise, se ferment par une croix en haut au lieu de « Fermer » en bas. **Ce qui change** : un appui sur une proposition ou sur une formule ne l'applique plus, il la coche. Les trois outils sous le champ (décision 26) sont inchangés. | 2026-10-27 |
| 32 | **Aucune transition ni animation d'interface** | Demandé par l'utilisateur : « je préfère de l'instantané », retirer tout délai de chargement ou de transition qui n'est pas nécessaire au cœur de l'application. **Retirés** : le fondu de 700 ms de Navigation Compose entre tous les écrans et onglets ; l'apparition animée du bandeau de dernière lecture ; l'animation du tiroir de l'écran de scan quand on le déplie ou le replie d'un appui ; le glissement et le fondu d'entrée des fenêtres de formules (elles naissent dépliées, sans animation de fenêtre) et leur descente à la fermeture par la croix ou « Valider » ; les animations d'ouverture et de fermeture de la fenêtre de l'application. **Conservés, car ils font partie du cœur** : le verrou anti-rebond `ScanDebouncer` (1,5 s) et l'expiration du consensus `ScanConsensus` (800 ms), qui empêchent les doublons et les erreurs optiques (décision 19) ; la rétention de 24 h des exports en cache. **Restent animés, faute de prise dans Material 3** : le glisser au doigt (il suit le geste), la fermeture d'une fenêtre de formule par appui hors de la feuille ou par le retour système, et les effets de pression (ripple). | 2026-10-28 |
| 33 | **Le son est réservé aux scans réussis** *(révise le volet sonore des décisions 14 et 18)* | Demandé par l'utilisateur : « retire les effets sonores des scans échoués et ne garde que ceux des scans réussis ». **Seul un scan pris en compte s'entend** : valeur enregistrée dans un dossier, ou entrée de référence passée au vert (bip bref, inchangé). **Ne s'entendent plus** : le doublon et l'entrée déjà validée (ancien double bip), la lecture hors liste en comparaison (ancien bip grave). Un bip veut donc toujours dire « pris en compte ». **Conservés, car ce ne sont pas des sons** — choix du développeur, à retirer sur simple demande : les vibrations, qui gardent leurs trois signatures (courte = réussi, double = doublon ou déjà validé, longue = hors liste), et les bandeaux gris. Sans elles, une lecture sans effet ne se percevrait plus qu'en regardant l'écran. | 2026-11-09 |
| 34 | **Mise à jour intégrée par les releases GitHub** *(nuance le « 100 % hors-ligne » du § 2)* | Demandé par l'utilisateur : « un système de mise à jour via release GitHub ». **Côté dépôt** : chaque compilation de la branche de travail publie une **release** `v<versionName>` portant l'APK (`SuivieMAT-<version>-arm64-v8a.apk`) ; une version déjà publiée n'est jamais remplacée, il faut monter `versionCode` et `versionName` pour qu'une compilation arrive sur les téléphones. **Côté application** : au lancement, au plus une fois toutes les six heures, elle demande à GitHub la dernière release ; si elle est plus récente, une fenêtre « Mise à jour disponible » propose **Installer** ou **Plus tard**, uniquement sur les trois onglets (jamais par-dessus la caméra). « Installer » télécharge l'APK, le contrôle (taille et empreinte SHA-256 annoncées par GitHub, identifiant, version et signature de l'APK), puis ouvre l'installateur d'Android, qui demande toujours confirmation. Au pied de l'onglet Nouveau scan : la version installée et **« Rechercher une mise à jour »**, qui répond toujours. Hors connexion, la recherche automatique ne dit rien (règle « sur erreur, ne rien faire »). **Conséquences assumées par la demande** : l'application déclare `INTERNET` et `REQUEST_INSTALL_PACKAGES` ; le réseau ne sert qu'à cela, le scan, l'OCR, les dossiers et la comparaison n'y touchent pas. **Constat fait à cette occasion** : l'APK déclarait déjà `INTERNET` et `ACCESS_NETWORK_STATE`, apportées par ML Kit (télémétrie de Google) — la mention « aucune permission réseau » des consignes était inexacte, voir `outils.md` § 5. **Choix du développeur, à revoir sur demande** : l'emplacement (pied de l'onglet, fenêtre simple, sans passer par cinq variantes), la cadence de six heures, et le fait de proposer sans jamais installer d'office. **Limite** : ces APK sont signés par la clé de debug publique ; avant toute distribution aux magasiniers, voir `plan-suivimat.md` § 0. | 2026-11-09 |
| 35 | **Moteur de lecture OCR : comparé à un moteur en Rust, conservé tel quel** | Demandé par l'utilisateur : « le moteur de lecture OCR serait-il plus performant s'il était codé en Rust, ou dans un autre langage ? Fais le test de comparaison sur émulateur, pousse le plus efficient. » La reconnaissance est déjà du code natif **C++** (ML Kit) ; seul le tri du texte reconnu est en Kotlin. Les deux ont été mis en face de leur équivalent Rust sur un émulateur (banc `ocrbench/`, 32 étiquettes dessinées). **Résultat : la combinaison actuelle est la plus efficiente, rien n'est changé dans l'application.** Le moteur OCR en Rust (`ocrs`) met 1,2 à 2 fois le temps de ML Kit sur chacune des 32 images (médiane ×1,64), à précision égale à une étiquette près, avec une lecture fausse et 6 Mo de plus. Le traitement Kotlin réécrit en Rust est 13 fois plus rapide, mais sur une étape qui pèse 0,005 % du temps d'une image (17 µs gagnées). Le vrai levier est la résolution d'analyse, et le 720p actuel est le meilleur compromis mesuré. Chiffres et limites (émulateur x86_64, étiquettes dessinées) : `outils.md` § 2 bis. **À refaire sur le Galaxy S25 pour une mesure qui fasse foi** ; le banc s'y relance tel quel. | 2026-11-09 |
| 36 | **Noms attribués aux numéros : « qui a quoi »** | Demandé par l'utilisateur, capture de la fiche d'un dossier à l'appui : « permet moi d'attribuer un numéro à un nom par un simple clique. Le nom s'affiche en priorité au numéro scanner. L'idée est de pouvoir créer une liste de qui a quoi. » et « Permet l'import d'une liste également, exemple, je scan tout les numéros, je renseigne les noms sur tableau excel puis re-importe pour avoir les noms sur l'application ». Limite posée par lui : « Depuis le menu "Dossier", comparer ou scanner reste inchangée. » Quatre choix présentés sur aperçus à la taille de son téléphone (`docs/previews/noms/`), tous tranchés par lui : **affichage — A**, le nom en gras et l'heure sur la première ligne, le numéro en petit dessous, jamais coupé (écartées : B, le nom seul ; C, le numéro gardé en grand) ; **saisie — A**, une petite fenêtre comme « Renommer le dossier » (écartée : B, une feuille montant du bas) ; **import — A**, un bouton « Importer des noms » sur la fiche, sous « Exporter en .csv » (écartées : B, dans le menu ⋮ ; C, dans l'écran d'export) ; **numéro du fichier absent du dossier — A**, ignoré et signalé (écartée : B, ajouté au dossier). **Ce qui en découle** : toucher une ligne, sur la fiche ou dans Consulter, ouvre « Attribuer un nom » ; les noms déjà saisis dans tous les dossiers sont proposés et se filtrent à la frappe, un appui attribue et ferme ; champ vidé puis « Valider » retire le nom ; un numéro sans nom garde son affichage et gagne « Ajouter un nom ». L'export gagne une colonne **`nom`, juste après le numéro** ; l'import relit ce fichier, montre un résumé (noms à ajouter, noms à remplacer, numéros absents) et n'écrit rien avant « Importer » ; le fichier l'emporte sur un nom déjà présent, une case vide n'efface rien, un classeur `.xlsx` est refusé avec un message. **Choix du développeur, à revoir sur demande** : les colonnes du fichier sont repérées par leur en-tête ; l'encodage d'Excel est toléré (Windows-1252, UTF-8, UTF-16) ainsi que les zéros de tête qu'un tableur retire ; un nom fait au plus 60 caractères ; huit noms proposés au plus, par ordre alphabétique ; majuscule automatique en début de mot ; attribuer un nom fait remonter le dossier dans les listes par date. **Conséquence signalée à l'utilisateur** : un fichier exporté d'un dossier puis importé dans Comparer montre désormais le nom sous le numéro, là où il montrait le mode — l'import de référence lit la deuxième colonne comme libellé, et n'a pas été modifié. La base passe en version 2 ; la table dormante `intruder_entries` part à cette occasion, comme prévu par la décision 15. | 2026-12-02 |
| 37 | **Le texte des boutons est en demi-gras** *(correction d'un défaut, style de la décision 27 inchangé)* | Constaté sur la capture d'écran envoyée par l'utilisateur (Galaxy S25, version 1.12) : le texte des boutons — « Reprendre le scan », « Consulter », « Tout voir » — sortait en trait très fin, alors que le style choisi le prévoit en demi-gras. Présenté sur aperçu avant et après ; **choix de l'utilisateur : corriger** (écartée : ne rien toucher). Le défaut touchait tout le demi-gras de Source Sans 3, donc les boutons de toute l'application ; cause et correctif dans `outils.md` § 4. | 2026-12-02 |
| 38 | **Suivi d'un dossier : perception et réintégration, avec un journal des mouvements** *(prolonge la décision 36 ; étend la décision 19 au suivi)* | Demandé par l'utilisateur, capture de la fiche d'un dossier à l'appui : « Ajoute moi un système de perception/réintégration », « indépendant des simple listing de numéro », lancé depuis la fiche d'un dossier par un bouton « en plus de pouvoir reprendre un scan » ; « le nom deviens obligatoire, la date est automatique au moment du scan » ; perception : « l'article est attribué à quelqu'un » ; réintégration : « uniquement sur les articles perçu, au scan est remis en stock » ; un « Journal » qui « garde en historique tout mouvement », « récupérable depuis l'export .csv » avec « l'état des comptes » ; « des nom simple pour les fichiers .csv » ; « un petit bouton pour le visuel de l'historique », « onglet indépendant de celui de l'état du stock » ; « un petit code couleur entre les article en stock et perçu ». Quinze points présentés sur aperçus à la taille de son téléphone (`docs/previews/suivi/`), en trois tours, tous tranchés par lui : **Q1 — A**, le nom d'un numéro est celui qui le détient (nommé = perçu, sans nom = en stock), et un nom posé ou retiré à la main s'écrit aussi au journal (écartée : deux choses séparées) ; **Q2 — A**, le nom d'abord, puis les scans à la chaîne, « Changer » pour la personne suivante (écartée : le scan d'abord, le nom à chaque article) ; **Q3 — A**, un article déjà perçu, lu en perception, est refusé (écartée : transféré) ; **Q4 — B**, un numéro absent du dossier est ajouté, « avec un onglet de confirmation pour l'ajout comme un ajout classique » (écartée : ignoré) ; **Q12 — A**, « Ajouter » le fait entrer dans le dossier puis percevoir par la personne en cours (écartée : ajouté seulement) ; **Q5 — A**, 3 lectures identiques, 5 en OCR, comme pour remplir un dossier — la décision 19 s'étend au suivi, avec son accord (écartée : une seule lecture) ; **Q6 — B**, le bouton sous « Reprendre le scan » avec le compte des perçus, « avec la couleur de "reprendre le scan", et reprendre le scan prend la couleurs des autre bouton » — fiche confirmée sur aperçu (**Q15 — « Oui, c'est ça »**) ; **Q7 — B**, l'historique par un petit bouton de l'en-tête, sur un écran à part (écartée : deux onglets, Stock et Historique) ; **Q8 — A**, une bande de couleur sur le bord de la ligne (écartées : pastille, ligne teintée) ; **Q9 — A**, vert en stock, orange perçu (écartées : vert / rouge, gris / bleu) ; **Q10 — B**, deux fichiers datés, « sans "_" pour un espace simple et change "etat" pour "inventaire" » : `Radios inventaire 2026-12-02.csv` et `Radios journal 2026-12-02.csv` (écartée : les mêmes sans la date) ; **Q11 — A**, le libellé « Suivi » (écartée : « Suivie »). Sa remarque : « une lecture refusée ne fait que vibrer. A retirer, un refus ne fait rien » — **un refus ne fait rien**, ni son, ni vibration, ni bandeau. *(Q13, « bandeau gris seul, ou rien du tout », lui avait été soumise puis a été retirée avant sa réponse : le bandeau de dernière lecture est à durée 0 depuis une décision antérieure de sa part, il ne se voit pas ; il n'y avait donc rien à choisir.)* Acceptés sans remarque : **le journal ne se corrige pas et ne s'efface pas**, une erreur se rattrape par le mouvement inverse ; supprimer un dossier emporte son journal, et la fenêtre le dit ; le choix du mode précède la caméra, comme pour « Reprendre le scan » ; un dossier sans mouvement s'exporte comme avant ; l'écran Suivi garde l'ordre de Consulter. **Choix du développeur, à revoir sur simple demande** : colonnes `valeur;etat;nom;date` (inventaire, `EN STOCK` ou `PERCU`, date du dernier mouvement) et `date;mouvement;valeur;nom` (journal, `PERCEPTION` ou `REINTEGRATION`) ; un nom changé à la main de X à Y écrit deux lignes, réintégration de X puis perception de Y ; les noms posés avant la 1.14 sont « perçus » sans date, le journal ne les invente pas ; l'origine d'un mouvement (scan, main, import) est gardée en base, pas dans le fichier ; le compte du bouton « Suivi » s'affiche même à zéro. **Ce n'est pas le registre comptable de `plan-suivimat.md`** (étape S5) : ce plan n'est pas modifié. Détail : § 3.5 ter, § 3.6 ; `workflow.md` § 4 bis. | 2026-12-02 |
| 39 | **Une lecture sans effet ne fait rien : plus de vibration** *(révise le volet « vibrations » de la décision 33)* | À propos du suivi, l'utilisateur a écrit : « une lecture refusée ne fait que vibrer. A retirer, un refus ne fait rien ». La question lui a été posée pour le reste de l'application — « Hors du Suivi, un doublon en scan de dossier, et une lecture déjà validée ou hors liste dans Comparer, font encore vibrer le téléphone (sans son). Ta remarque "un refus ne fait rien" vaut-elle aussi pour eux ? » — **sa réponse : « Les retirer aussi »** (écartée : « Ne rien changer », qui était la recommandation). **Ne vibrent plus** : le doublon en scan de dossier et l'entrée déjà validée en comparaison (ancienne double impulsion), la lecture hors liste en comparaison (ancienne impulsion longue). **Seul un scan pris en compte se signale**, par une impulsion courte et un bip : valeur enregistrée, référence passée au vert, article perçu ou réintégré. La décision 33 gardait ces vibrations « à retirer sur simple demande » : c'est fait. **Conséquence à connaître** : le bandeau de dernière lecture étant à durée 0 (décision antérieure de l'utilisateur), une lecture sans effet ne laisse plus aucun signe — en comparaison, viser un numéro hors liste ne se remarque plus qu'à l'absence de bip. À remettre sur simple demande. | 2026-12-02 |
| 40 | **Chaque dossier retient son mode et sa formule ; l'écran de choix ne reste que dans « Nouveau scan »** *(révise un point de la décision 38 : « le choix du mode précède la caméra »)* | Demandé par l'utilisateur, capture de l'en-tête de l'écran de scan à l'appui : « Par dossier, garde la formule regex utiliser à la dernière utilisation du dossier, et garde le mode de scan utilisé en derniers pour le dit dossier. » ; « Un dossier déjà créé de puce NFC sélectionne donc automatiquement RFID. Et un dossier de carte papier, sélectionne OCR avec formule » ; « Seulement pendant "Nouveau scan" on garde la selection de choix. » ; « Laisse toutefois la possibilité se changer le mode en cliquant sur "OCR" et "Modifier" dans l'image d'exemple. » Quatre points présentés sur aperçus à la taille de son téléphone (`docs/previews/mode-par-dossier/`), tous tranchés par lui : **Q1 — « Oui, c'est ça »**, « Reprendre le scan », Perception et Réintégration ouvrent la caméra directement, dans le dernier mode du dossier et avec sa dernière formule ; seul « Nouveau scan » garde l'écran de choix (écartées : le Suivi garde son écran de choix ; à corriger) ; **Q2 — A**, toucher le mode ouvre un petit menu des quatre modes sous le mot, un appui change de mode et la caméra repart (écartées : une feuille en bas où l'on coche puis « Appliquer » ; l'écran de choix aux quatre étiquettes) ; **Q3 — B**, le mode s'affiche dans une pastille claire avec une petite flèche — ce n'était pas la recommandation (écartées : la flèche seule ; rien de plus) ; **Q4 — A**, Comparer fait comme les dossiers : une comparaison faite d'un dossier s'ouvre dans le mode et la formule de ce dossier, une comparaison faite d'un fichier `.csv` demande le mode la première fois, puis le retient (écartée : Comparer ne change pas). **Ce qui en découle** : la formule retenue est celle qui servait quand le dossier a été quitté, **enregistrée ou non** dans la bibliothèque (avant, une formule tapée sans être enregistrée était perdue) ; le **filtre des codes** (Code 2D, Code-barres) est retenu de la même façon ; « Modifier » ouvre toujours la formule. Un dossier créé avant cette version connaît déjà son mode ; sa formule se retient à partir de sa prochaine utilisation. **Choix du développeur, à revoir sur simple demande** : un dossier retient **une formule par mode** (OCR, Code 2D, Code-barres) — changer de mode ne fait rien perdre, la formule de l'OCR ne devient pas un filtre de codes, et un mode qui n'a jamais servi dans ce dossier repart comme avant cette version (en OCR, la dernière formule enregistrée utilisée, que le dossier retient aussitôt ; sinon, pas de filtre) ; une formule en cours de frappe et encore fausse n'est pas retenue ; une comparaison retient son propre mode et sa propre formule OCR, sans toucher à ceux du dossier, et se sert de la formule du dossier tant qu'elle n'a pas la sienne ; le suivi lit les codes sans filtre, comme avant, et laisse en place celui du dossier ; dans « Nouveau scan », tant que rien n'est capturé, l'en-tête reste comme avant (le choix du mode est à un retour en arrière) et la pastille apparaît avec le dossier ; en Suivi, la pastille suit le nom du dossier ; changer de mode pendant une perception garde le nom en cours, mais la liste « Mouvements » de l'écran repart de zéro. | 2026-12-02 |
| 41 | **La mise à jour se cherche à chaque ouverture, et « Plus tard » ne vaut que jusqu'au retour suivant** *(révise la cadence de six heures, choix du développeur dans la décision 34)* | Demandé par l'utilisateur, juste après la publication de la 1.15 : « Met en place un check de mise à jour auto selon le dernier release sur Github ». **État réel, relu avant de répondre** : ce contrôle existait depuis la 1.12, mais seulement au lancement de l'application et au plus une fois toutes les six heures ; revenir dans l'application restée en mémoire ne cherchait rien. Trois versions ayant été publiées le même jour, la 1.15 pouvait ne pas être proposée — et le message de livraison de la 1.15 disait à tort qu'elle le serait « à l'ouverture ». **Ses deux réponses**, données par l'outil de questions : **Q1, quand chercher — « À chaque ouverture »** (dès qu'il ouvre l'application ou qu'il y revient, elle demande à GitHub la dernière release ; une version publiée à l'instant est proposée tout de suite) ; **Q2, après « Plus tard » — « À chaque ouverture »** (la fenêtre revient chaque fois qu'il ouvre l'application ou qu'il y revient, tant que la version n'est pas installée ; la recommandation était « six heures après », il a choisi autrement). **Écarté** : garder les six heures ; une vérification en arrière-plan avec notification, application fermée ; ne plus reproposer la même version. **Ce qui ne change pas** (décision 34) : la fenêtre n'apparaît que sur les trois onglets, jamais par-dessus la caméra ; hors connexion, la recherche automatique ne dit rien ; rien ne se télécharge ni ne s'installe sans un appui ; « Rechercher une mise à jour » répond toujours. **Choix du développeur, à revoir sur demande** : « y revenir » est le moment où l'application redevient visible (retour d'une autre application, écran rallumé, retour du sélecteur de fichiers ou du mail) ; aucune recherche automatique ne part tant qu'une fenêtre de mise à jour est en cours (proposition, téléchargement, installation) ; l'application ne retient plus la date de sa dernière recherche. **Limite connue** : chaque ouverture coûte une requête à l'API de GitHub, qui en accorde soixante par heure et par adresse sans compte — sans effet pour un téléphone, à revoir avant de distribuer à plusieurs téléphones sur un même réseau (`plan-suivimat.md` § 0). | 2026-12-02 |
| 42 | **Une formule OCR garde ce qui est entre parenthèses, mis bout à bout** *(change le sens de « Tout » dans « Groupe capturé », pour les formules qui ont des parenthèses)* | Signalé par l'utilisateur le 2026-12-04, capture et photo d'étiquettes à l'appui : avec `\b(M)\s+(\d{4})\b`, « les () n'isole pas le résultat » — le numéro s'enregistrait avec l'espace qui sépare la lettre des chiffres, et une étiquette où ils sont collés n'était pas lue. **Diagnostic, fait avec le moteur de l'application** : les deux à la fois. Sa formule exigeait un espace (`\s+`, quand `\s*` accepte zéro espace) ; et l'application gardait soit toute la correspondance (« Tout », choisi d'office), soit un seul groupe, jamais plusieurs mis bout à bout — aucune formule ne pouvait donc donner le numéro sans son espace, une correspondance étant toujours d'un seul tenant. **Sa réponse** (Q1, par l'outil de questions, sur l'aperçu `docs/previews/formule-groupes/q1-parentheses.png`) : **« A · Bout à bout »**, la recommandation. **Ce que cela veut dire** : quand la formule a des parenthèses, « Tout » garde ce qui est entre parenthèses, mis bout à bout — `\b(M)\s*(\d{4})\b` enregistre le numéro sans espace, que l'étiquette en porte un ou non ; sans parenthèses, rien ne change ; les choix 1, 2… gardent un seul groupe, comme avant ; **rien ne change à l'écran**. **Revers accepté avec ce choix** : des parenthèses posées pour un « ou », comme `(M|P)`, ne gardent que leur contenu ; un « ou » qui ne doit pas compter s'écrit `(?:M|P)`. **Écarté** : un choix « 1+2 » de plus (à la taille de son écran, il dépassait à droite) ; un interrupteur « Retirer les espaces » ; ne rien changer. **Choix du développeur, à revoir sur demande** : des parenthèses imbriquées ne comptent qu'une fois — seules les plus extérieures sont gardées ; un groupe qui n'a rien capturé est sauté ; si aucune parenthèse n'a rien capturé, la lecture ne donne rien (règle « sur erreur, ne rien faire ») ; ce qui est déjà enregistré ne change pas. Le filtre des codes (QR Code, code-barres, décision 20) n'est pas concerné : il valide la valeur entière, sans groupe. | 2026-12-04 |
| 43 | **Nouveau logo : la liste qui passe au vert, dessin bleu sur fond clair, en vectoriel** *(remplace l'image du logo fourni par l'utilisateur, gardée telle quelle à la phase 9)* | Demandé par l'utilisateur le 2026-12-05 : « Refait moi mon logo app. Quelque chose de simple en svg ». Cinq dessins et deux jeux de couleurs proposés sur aperçu (`docs/previews/logo/`). **Sa réponse**, par l'outil de questions : Q1 **« E »**, Liste au vert (la recommandation était B, Caisse dans le viseur) ; Q2 **« Fond clair, dessin bleu »** (la recommandation était le fond bleu) ; Q3 **« Oui, version 1.18 »** (la recommandation). **Le logo** : trois lignes, les deux premières validées par un rond vert coché, la troisième encore à valider (rond vide) — la liste de référence de Comparer ; dessin au bleu de l'en-tête (`#22386F`), coches sur le vert `#2F9A55`, fond `#E6EAF4`. Dessiné sur la grille des icônes adaptatives (108 dp), dans la zone sûre (cercle de 66 dp) ; le calque monochrome (icône à thème) reprend le même dessin, coches découpées. Source : `docs/logo/suiviemat.svg`. **Écartés** : A Rayonnage (le logo actuel redessiné), B Caisse dans le viseur, C Coche dans le viseur, D Étiquette ; fond bleu et dessin blanc. |
| 44 | **Import d'un dossier dans l'onglet Dossiers, et partage par QR code entre deux téléphones** *(le fonctionnement ; la disposition des écrans attend les questions Q8 à Q11)* | Demandé par l'utilisateur le 2026-12-05 : « Permet l'import de dossier depuis "Dossiers" en plus de "Comparer". Permet un partage rapide entre 2 téléphone ayant l'application. Par QR code toute procédure via l'application ». **Ses réponses**, par l'outil de questions : Q1 **« Nouveau dossier + noms »** (la recommandation) — un fichier .csv importé dans Dossiers devient un nouveau dossier, avec ses numéros et, s'il en a, ses noms, écrits au journal comme par « Importer des noms » ; Q2 **« Le dossier entier »** (la recommandation) — le téléphone qui reçoit a les numéros, les noms, le journal des mouvements, le mode et la formule ; Q3 **« Choix »**, précisé par Q5 **« Si le nom existe déjà »** (la recommandation) — si le téléphone qui reçoit a déjà un dossier du même nom, il demande « Nouveau dossier » (à côté, « Nom (2) ») ou « Fusionner » ; sinon le dossier arrive sans question ; Q6 **« Le dernier mouvement gagne »** (la recommandation) — en fusion, les deux journaux sont réunis par date et chaque article suit son mouvement le plus récent ; Q4 **« Si partage depuis "Comparer" »** — une comparaison se partage aussi, depuis Comparer, avec ses rouges et ses verts ; Q7 **« Choix, verts additionnés »** (la recommandation) — même choix à l'arrivée, et en fusion ce qui est vert sur l'un des deux téléphones passe au vert. Rien ne passe par Internet : l'écran de l'un, la caméra de l'autre ; la décision 34 reste vraie, le réseau ne sert qu'à la mise à jour. **Écartés** : Q1 numéros seuls, ajout à un dossier existant ; Q2 numéros et noms sans le journal, numéros seuls ; Q3 toujours un nouveau dossier, toujours la fusion ; Q5 le choix à chaque réception, dans n'importe quel dossier ; Q6 « ce qui existait ne change pas » ; Q7 toujours une nouvelle comparaison. | 2026-12-05 |
| 45 | **Import et partage : la disposition, et le QR code qui ne fait que relier** *(révise, dans la décision 44, « l'écran de l'un, la caméra de l'autre » : le dossier ne passe plus par les codes)* | Réponse de l'utilisateur le 2026-12-05 au premier tour d'aperçus (page à cocher https://claude.ai/artifact/4itiZWSid7uTQN8tFyoxxT, planches `docs/previews/partage/q8-…` à `q11-…`), recopiée telle quelle : « Q8 C, Q9 A, Q10 A, Q11 oui / Q9 précision : Fusionner Import/export en 1 bouton qui se développe en choix / Q10 précision : Ni A, Ni B, le QR Code est un système de liaison, les fichiers ne sont pas écrite dans le QR code ». Donc : **Q8 C** — dans Dossiers comme dans Comparer, une icône dans l'en-tête bleu ouvre une feuille « Fichier .csv » ou « Autre téléphone » ; le bouton « Importer un fichier .csv » de Comparer disparaît au profit de l'icône (la recommandation était A, deux boutons). **Q9 A** — le partage part de la fiche du dossier et d'une comparaison, avec sa précision : import et export en un seul bouton qui se développe en choix (forme posée en Q12 et Q13). **Q10** — ni A (codes qui défilent) ni B (page par page) : le QR code relie les deux téléphones, le dossier passe ensuite par une liaison (posée en Q14 et Q15). **Q11 oui** — les fenêtres d'arrivée 2 à 5 (résumé, choix nouveau dossier ou fusion, comparaison, fichier .csv) ; l'écran 1, qui montrait des codes en série, est remplacé par Q15. **Écartés** : Q8 A et B ; Q10 A et B, les données écrites dans les QR codes. | 2026-12-05 |
| 46 | **Import et partage : la fiche, la comparaison et la liaison entre téléphones** *(complète la décision 45 ; nuance la décision 34 : une liaison locale entre deux téléphones, jamais Internet)* | Réponse de l'utilisateur le 2026-12-05 au deuxième tour (même page à cocher, version 2), recopiée telle quelle : « Q12 B, Q13 A, Q14 A, Q15 oui ». **Q12 B** — sur la fiche d'un dossier, « Exporter en .csv » et « Importer des noms » deviennent un seul bouton « Importer / exporter », sous « Consulter » qui prend toute la largeur ; il ouvre une feuille du bas à trois choix : « Exporter en .csv », « Envoyer à un téléphone », « Importer des noms » (la recommandation était A, se déplier sur place). **Q13 A** — sur une comparaison, l'icône « Exporter » ouvre deux choix : « Exporter en .csv » ou « Envoyer à un téléphone ». **Q14 A** — le dossier passe d'un téléphone à l'autre par les services Google « Appareils à proximité » (Nearby Connections : Bluetooth, puis Wi-Fi direct), sans réseau ni Internet ; Android demande une fois l'autorisation « Appareils à proximité » ; il faut les services Google sur les deux téléphones. Internet ne sert toujours qu'à la mise à jour (décision 34) : la liaison entre téléphones est la seule autre connexion de l'application, et elle reste locale. **Q15 oui** — un seul QR code, peu dense, qui relie ; l'écran qui envoie montre l'attente, puis l'avancement et « Envoyé » ; celui qui reçoit lit le code, se relie seul, montre l'avancement, puis les fenêtres d'arrivée de Q11. **Écartés** : Q12 A (sur place) et C (menu) ; Q13 B (deux icônes) ; Q14 B (Wi-Fi créé par le téléphone qui envoie), C (Wi-Fi du magasin), D (Internet). | 2026-12-05 |
| 47 | **Import et partage : écrans d'échec validés, feu vert, livraison 1.19** | Réponse de l'utilisateur le 2026-12-05 au dernier tour (page à cocher, version 3), recopiée telle quelle : « Q16 oui, Q17 go ». **Q16 oui** — les quatre écrans d'échec, disposition de l'écran « caméra refusée » : autorisation « Appareils à proximité » refusée (« Autoriser », puis « Ouvrir les réglages » si elle l'est pour de bon), Bluetooth ou Wi-Fi éteint (« Ouvrir les réglages », la liaison se retente au retour), liaison coupée (« Rien n'a été écrit sur ce téléphone », « Recommencer »), versions différentes (« Fermer »). **Q17 go** — feu vert sur le plan (`workflow.md` § 4 quater), livré en 1.19. **Choix du développeur, non montrés en aperçu, à revoir s'il le demande** : sur le téléphone qui envoie, une liaison qui ne s'établit pas affiche « La liaison n'a pas pu s'établir. Rapproche les téléphones et recommence. » avec « Recommencer » (même disposition) ; une coupure en cours d'envoi y ramène simplement le QR code ; la fenêtre « Comparaison reçue » reprend celle de « Dossier reçu » ; un fichier sans colonne de mode donne un dossier en Code 2D ; la bibliothèque des services Google est en version 19.3.0, les suivantes étant compilées pour un Kotlin plus récent que celui du projet. | 2026-12-05 |
| 48 | **Les deux derniers numéros scannés restent toujours visibles** | Demande de l'utilisateur le 2026-12-24, capture de l'écran de scan à l'appui, recopiée telle quelle : « Lors de cette étape de la capture, toujours faire défilé la liste vers le bas en sorte que les 2 derniers numéro scanner soit visible ». L'ordre ne change pas (le plus récent en haut) : à chaque lecture, la liste revient d'elle-même sur les deux derniers, même si on la parcourait ; de même quand le tiroir se replie. Vaut pour les captures d'un dossier et pour les mouvements du suivi, qui partagent le tiroir ; pas pour Comparer, où rien ne s'ajoute en tête. Livré en 1.20. | 2026-12-24 |

## 6. Hors périmètre (non demandé)

- Synchronisation cloud, compte utilisateur, backend
- Envoi SMTP direct depuis l'application
- Version iOS ou web
- Scan de documents / photo d'archive attachée aux lignes
