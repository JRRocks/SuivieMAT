# Vérification du suivi sur émulateur

Outil de vérification, **hors de l'application** : rien de ce dossier n'entre dans l'APK.

La version 1.14 change la base de données (version 3) et ajoute le suivi d'un dossier :
perception et réintégration (décision 38 de `consignes/contexte.md`). Ce que les tests
unitaires ne prouvent pas, ce dossier le déroule sur un émulateur : que la base **du
téléphone** survit à la mise à jour, que les noms déjà posés y deviennent des articles
perçus, que la fenêtre du nom s'ouvre avec le clavier, et que l'export écrit bien ses
deux fichiers.

## Le principe

`verifier.py` suit le parcours du téléphone de l'utilisateur, en lisant l'écran par
`uiautomator`, avec les outils de `verif-noms/verifier.py` :

1. la **version précédente, telle qu'elle a été publiée**, est installée, crée sa base,
   et reçoit un dossier de cinq numéros dont deux ont déjà un nom ;
2. la version de la branche s'installe **par-dessus** : numéros et noms sont là, la base
   est en version 3, le journal est vide, le bouton « Suivi » annonce « 2 perçus » ;
3. l'écran Suivi montre trois articles en stock et deux perçus ;
4. l'historique, ouvert par le bouton de l'en-tête, est vide ;
5. un nom posé à la main s'écrit au journal comme une perception, un nom retiré comme
   une réintégration ; l'écran Suivi et l'historique suivent, le plus récent en haut ;
6. « Perception » : choix du mode, puis fenêtre du nom, clavier ouvert, « Scanner »
   éteint tant que le champ est vide, noms connus proposés ; le nom s'affiche dans
   l'en-tête avec « Changer » ; quitter la caméra ramène à l'état du stock ; « Annuler »
   sans nom referme l'écran ;
7. « Réintégration » : aucun nom demandé ;
8. l'export d'un dossier suivi annonce et écrit deux fichiers, `Radios inventaire
   <date>.csv` et `Radios journal <date>.csv`, relus ligne à ligne ;
9. la fenêtre de suppression du dossier prévient que le journal part avec lui ;
10. un dossier sans mouvement s'exporte comme avant, et « Reprendre le scan » mène
    toujours au choix du mode.

**Ce que l'émulateur ne peut pas faire : lire une étiquette.** Sa caméra ne rend ni code
ni texte, et il n'a pas de puce NFC. Un mouvement posé par un scan, l'ajout d'un numéro
absent du dossier et la tenue des lectures répétées ne se vérifient que sur le
téléphone ; leur logique est couverte par `ScanTrackingViewModelTest`.

## Lancer la vérification

**Sur GitHub** : elle part quand un fichier de ce dossier change, sur la branche de
travail — et c'est le moyen de vérifier une version **avant** de la publier, voir
`consignes/outils.md` § 6 bis. Elle se lance aussi à la main par l'API de GitHub (`workflow_dispatch`, avec la branche pour
`ref`) une fois que son premier push l'a enregistrée — vérifié le 2026-12-02 sur
`verif-suivi.yml`. Le bouton
*Run workflow* de l'onglet *Actions* n'a pas été essayé : GitHub ne le propose en principe
que pour un workflow présent sur la branche par défaut.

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
