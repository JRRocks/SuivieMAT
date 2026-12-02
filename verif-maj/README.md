# Vérification de la mise à jour intégrée

Outil de vérification, **hors de l'application** : rien de ce dossier n'entre dans l'APK.

La mise à jour depuis les releases GitHub (décisions 34 et 41 de `consignes/contexte.md`)
ne se vérifie pas entièrement par des tests unitaires : elle dépend de la vraie réponse de GitHub, d'une
redirection de téléchargement, du `FileProvider` et de l'installateur d'Android. Ce
dossier la déroule de bout en bout sur un émulateur, comme le veut la règle du projet
(« les tests ne suffisent pas »).

## Le principe

`ancienne-version.init.gradle` compile l'application telle qu'elle est, mais sous le
numéro **0.1** (`versionCode` 1). Installée ainsi, elle voit la dernière release du dépôt
comme une mise à jour. `verifier.py` suit alors le parcours d'un utilisateur, en lisant
l'écran par `uiautomator` :

1. à l'ouverture, la fenêtre « Mise à jour disponible » apparaît et cite la version ;
2. « Plus tard » la referme, et rien ne revient tant qu'on reste dans l'application ;
   **passer à l'écran d'accueil puis revenir** la ramène (décision 41 : l'application
   cherche à chaque retour) ;
3. **fermée puis rouverte**, l'application la propose encore, sans attendre six heures ;
4. « Rechercher une mise à jour », au pied de l'onglet Nouveau scan, la propose aussi ;
5. « Installer » télécharge l'APK, le contrôle, puis ouvre la confirmation d'Android ;
6. après confirmation, la version installée est celle de la release ;
7. relancée, elle ne propose plus rien, affiche son numéro au pied de l'onglet et
   répond « à jour ».

L'application se tait quand GitHub ne répond pas : le journal écrit donc, au début, à
la fin et sur un échec, ce que l'API accorde encore à l'adresse de la machine (soixante
requêtes par heure sans compte). Un quota épuisé se lirait sinon comme une recherche
qui n'est pas partie. Pour la même raison, le script attend qu'Android tienne son réseau
pour validé avant d'ouvrir l'application : un émulateur n'a pas de réseau dès la fin de
son démarrage, et une recherche lancée trop tôt tombe dans le vide sans rien dire.

Première vérification réussie le 2026-11-09 (release `v1.12`, émulateur Android 14) :
le détail est au journal de `consignes/workflow.md` § 7.

## Lancer la vérification

**Sur GitHub** : elle part quand un fichier de ce dossier change, sur la branche de
travail. Elle se lance aussi à la main par l'API de GitHub (`workflow_dispatch`, avec la branche pour
`ref`) une fois que son premier push l'a enregistrée — vérifié le 2026-12-02 sur
`verif-suivi.yml`. Le bouton
*Run workflow* de l'onglet *Actions* n'a pas été essayé : GitHub ne le propose en principe
que pour un workflow présent sur la branche par défaut.
Il faut qu'une release existe déjà : pour contrôler la release d'une version, la lancer
**après** la compilation qui l'a publiée. Avant, elle vérifie le code de la branche
contre la release précédente.

**Sur un code plus ancien** : lancée à la main avec l'entrée `app_ref` (le commit
complet), elle compile l'application de ce commit, sous le numéro 0.1, et lui fait
suivre le parcours d'aujourd'hui — de quoi montrer qu'une étape neuve échoue bien sur
le code d'avant. Même principe que `verif-suivi/`.

**Sur un émulateur local** (anglais, API 30 ou plus) :

```bash
./gradlew --init-script verif-maj/ancienne-version.init.gradle :app:assembleOptimise
python3 verif-maj/verifier.py app/build/outputs/apk/optimise/app-optimise.apk
```

L'APK ainsi compilé porte un faux numéro : ne jamais l'installer sur le téléphone.

## Ce que cela ne couvre pas

- L'écran où Android demande d'autoriser SuivieMAT à installer des applications :
  l'autorisation est accordée d'avance (`appops`), cet écran appartient au système.
- L'habillage de Samsung (One UI) : l'émulateur montre l'installateur d'Android nu.
- Une coupure réseau en cours de téléchargement.
