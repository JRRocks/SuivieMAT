# Vérification des noms sur émulateur

Outil de vérification, **hors de l'application** : rien de ce dossier n'entre dans l'APK.

La version 1.13 change la base de données (version 2) et ajoute les noms attribués aux
numéros (décision 36 de `consignes/contexte.md`). Trois choses ne se prouvent pas par des
tests unitaires : que la base **du téléphone** survit à la mise à jour, que la fenêtre du
nom s'ouvre avec le clavier, et que le sélecteur de fichiers d'Android rend bien le
fichier à l'application. Ce dossier les déroule sur un émulateur.

## Le principe

`verifier.py` suit le parcours du téléphone de l'utilisateur, en lisant l'écran par
`uiautomator` :

1. la **version précédente, telle qu'elle a été publiée** (téléchargée de sa release),
   est installée, crée sa base, et reçoit un dossier de trois numéros ;
2. la version de la branche s'installe **par-dessus** : les trois numéros doivent être
   là, chacun avec « Ajouter un nom » ;
3. toucher un numéro ouvre « Attribuer un nom », clavier ouvert ; un nom tapé se pose ;
4. le nom déjà saisi est proposé au numéro suivant : un appui l'attribue ;
5. rouvrir un nom, vider le champ et valider le retire ;
6. « Importer des noms » : un fichier en Windows-1252, comme Excel l'enregistre, est
   choisi dans le sélecteur d'Android ; le résumé annonce un ajout, un remplacement et
   un numéro absent ; après « Importer », la fiche porte les noms ;
7. Consulter montre les mêmes noms ;
8. le fichier exporté porte la colonne `nom` ;
9. une comparaison lancée depuis le dossier liste les numéros, sans les noms.

L'écran de l'émulateur est réglé comme le téléphone de référence (384 dp de large,
police à 115 %, thème sombre : `consignes/outils.md` § 1 bis), et son réseau est coupé :
la version précédente proposerait sinon la suivante au milieu du parcours.

Première vérification réussie le 2026-12-02 (1.12 publiée puis 1.13, émulateur
Android 14) : le détail est au journal de `consignes/workflow.md` § 7, les captures à
côté des aperçus validés dans `docs/previews/noms/`.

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
python3 verif-noms/verifier.py <apk de la version précédente> app/build/outputs/apk/optimise/app-optimise.apk
```

## Lire le résultat

Le journal se termine par `VERIFICATION REUSSIE`, ou par `ECHEC :` suivi des textes à
l'écran. Chaque étape y écrit aussi une **capture d'écran**, encodée entre `IMG-DEBUT` et
`IMG-FIN`. Pour les ressortir en PNG :

```bash
gh api repos/JRRocks/SuivieMAT/actions/jobs/<id du job>/logs > journal.txt
python3 verif-noms/extraire.py journal.txt captures/
```

Les données du parcours sont inventées : le journal d'une exécution est public.

## Ce que cela ne couvre pas

- Le clavier et le sélecteur de fichiers de Samsung (One UI) : l'émulateur montre ceux
  d'Android.
- Un fichier réellement passé par Excel : celui du parcours est écrit par le script,
  dans l'encodage d'Excel.
- Le scan lui-même : l'émulateur n'a rien à lire.
