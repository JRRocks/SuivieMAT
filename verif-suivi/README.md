# Vérification du suivi sur émulateur

Outil de vérification, **hors de l'application** : rien de ce dossier n'entre dans l'APK.

La version 1.14 a ajouté le suivi d'un dossier, perception et réintégration (décision 38
de `consignes/contexte.md`) ; la 1.15, la mémoire du mode et de la formule par dossier
(décision 40), avec une base en version 4. Ce que les tests unitaires ne prouvent pas,
ce dossier le déroule sur un émulateur : que la base **du téléphone** survit à la mise à
jour, que les noms déjà posés y sont des articles perçus, que la fenêtre du nom s'ouvre
avec le clavier, que l'export écrit bien ses deux fichiers, et qu'un dossier se rouvre
dans son mode, avec sa formule.

## Le principe

`verifier.py` suit le parcours du téléphone de l'utilisateur, en lisant l'écran par
`uiautomator`, avec les outils de `verif-noms/verifier.py` :

1. la **version précédente, telle qu'elle a été publiée**, est installée, crée sa base,
   et reçoit un dossier de puces de cinq numéros dont deux ont déjà un nom ;
2. la version de la branche s'installe **par-dessus** : numéros et noms sont là, la base
   est en version 4, le journal est vide, le bouton « Suivi » annonce « 2 perçus », le
   dossier connaît toujours son mode ;
3. l'écran Suivi montre trois articles en stock et deux perçus ;
4. l'historique, ouvert par le bouton de l'en-tête, est vide ;
5. un nom posé à la main s'écrit au journal comme une perception, un nom retiré comme
   une réintégration ; l'écran Suivi et l'historique suivent, le plus récent en haut ;
6. « Perception » : **plus d'écran de choix du mode**, la fenêtre du nom s'ouvre tout de
   suite, clavier ouvert, « Scanner » éteint tant que le champ est vide, noms connus
   proposés ; le nom s'affiche dans l'en-tête avec « Changer », le mode dans sa
   pastille ; quitter la caméra ramène à l'état du stock ; « Annuler » sans nom referme
   l'écran ;
7. « Réintégration » : pas d'écran de choix non plus, aucun nom demandé ;
8. la pastille du mode ouvre le menu des quatre modes ; passer à l'OCR rouvre la même
   perception **sans redemander le nom** ;
9. une formule tapée sans être enregistrée est retenue par le dossier, vérifié dans la
   base ; « Reprendre le scan » rouvre le dossier en OCR avec cette formule ; un détour
   par le code-barres, puis par le NFC, ne la fait pas perdre, et elle ne devient pas
   un filtre de codes ;
10. l'export d'un dossier suivi annonce et écrit deux fichiers, `Radios inventaire
    <date>.csv` et `Radios journal <date>.csv`, relus ligne à ligne ;
11. la fenêtre de suppression du dossier prévient que le journal part avec lui ;
12. un dossier sans mouvement s'exporte comme avant, et « Reprendre le scan » ouvre un
    dossier de codes 2D dans son mode, avec son filtre ;
13. la comparaison d'un dossier s'ouvre **dans le mode de ce dossier**, sans écran de
    choix ; passée à l'OCR, elle y trouve la formule du dossier, retient son propre mode
    (vérifié dans la base) et le dossier garde le sien ;
14. la comparaison d'un fichier `.csv`, choisi dans le sélecteur d'Android, **demande le
    mode la première fois** ; le retour mène à la liste et non au choix du mode, et la
    relancer ne le redemande pas.

**La caméra et la veille, à chaque écran de scan.** L'écran ne dit pas si la caméra
tourne : un aperçu figé se lit comme un aperçu vivant. Le script interroge donc le
téléphone lui-même, et écrit une ligne `CONSTAT` par écran de scan :

- `dumpsys media.camera` liste les clients ouverts de la caméra : l'application doit y
  être dans un mode à caméra, et n'y être plus en NFC ou hors du scan ;
- `dumpsys window windows` dit si la fenêtre porte `KEEP_SCREEN_ON` : oui tant qu'on
  scanne, non ailleurs.

Les écrans ouverts sans changement de mode servent de témoins : ils montrent que les
deux lectures savent voir « ouverte » comme « fermée ». Le cas gardé est le changement
de mode par la pastille : le nouvel écran de scan arrive avant que l'ancien soit
retiré, et l'ancien ne doit lui reprendre ni la caméra ni l'écran allumé. Un écart
n'arrête pas le parcours : ils sont tous listés à la fin (`ECART :`), puis l'échec
tombe.

**Ce que l'émulateur ne peut pas faire : lire une étiquette.** Sa caméra, simulée
(`-camera-back emulated`), s'ouvre et rend une image, mais ni code ni texte ; et il n'a
pas de puce NFC. Un mouvement posé par un scan, l'ajout d'un numéro absent du dossier
et la tenue des lectures répétées ne se vérifient que sur le téléphone ; leur logique
est couverte par `ScanTrackingViewModelTest`. La permission de la caméra est donnée
d'avance (`pm grant`) : sa fenêtre appartient au système.

## Lancer la vérification

**Sur GitHub** : elle part quand un fichier de ce dossier change, sur la branche de
travail — et c'est le moyen de vérifier une version **avant** de la publier, voir
`consignes/outils.md` § 6 bis. Elle se lance aussi à la main par l'API de GitHub (`workflow_dispatch`, avec la branche pour
`ref`) une fois que son premier push l'a enregistrée — vérifié le 2026-12-02 sur
`verif-suivi.yml`. Le bouton
*Run workflow* de l'onglet *Actions* n'a pas été essayé : GitHub ne le propose en principe
que pour un workflow présent sur la branche par défaut.

**Sur un code plus ancien** : lancée à la main avec l'entrée `app_ref` (le commit
complet), elle compile l'application de ce commit et lui fait suivre le parcours
d'aujourd'hui. C'est le moyen de prouver qu'un contrôle voit un défaut avant son
correctif, ou de chercher depuis quand un défaut existe. Ce rejeu n'annule pas la
vérification de la branche.

```bash
gh api -X POST repos/<dépôt>/actions/workflows/verif-suivi.yml/dispatches \
  -f ref=<branche> -f 'inputs[app_ref]=<commit complet>'
```

**Sur un émulateur local** (anglais, API 30 ou plus, image sans Google Play pour
`adb root`) :

```bash
./gradlew :app:assembleOptimise
python3 verif-suivi/verifier.py <apk de la version précédente> app/build/outputs/apk/optimise/app-optimise.apk
```

## Lire le résultat

Le journal se termine par `VERIFICATION REUSSIE`, ou par `ECHEC :` suivi des textes à
l'écran. Les captures d'écran s'en ressortent avec `verif-noms/extraire.py`, comme pour
la vérification des noms.
