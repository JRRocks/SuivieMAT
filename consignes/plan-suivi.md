# Plan — Suivi : perception et réintégration (phase 15)

> **Document de travail.** Il se supprime quand la phase est livrée : les décisions vont
> dans `contexte.md` (décision 38), l'architecture dans `workflow.md`, ce qui reste à
> essayer sur le téléphone dans la ligne de la phase 15 (`workflow.md` § 6).
>
> Créé le 2026-12-02 par Claude (session cloud), après les réponses de l'utilisateur.

## 1. Ce qui est décidé (ses réponses du 2026-12-02)

Aperçus : `docs/previews/suivi/` (`q1` à `q10`, puis `q12`, `q13`, `q15`).

| # | Sujet | Sa réponse |
|---|---|---|
| Q1 | Noms déjà saisis | **A** — le nom d'un numéro est celui qui l'a perçu ; un nom posé ou retiré à la main s'écrit aussi au journal |
| Q2 | Perception | **A** — le nom d'abord, puis les scans à la chaîne ; « Changer » passe à la personne suivante |
| Q3 | Article déjà perçu, lu en perception | **A** — refusé |
| Q4 | Numéro absent du dossier | **B** — ajouté, « avec un onglet de confirmation pour l'ajout comme un ajout classique » |
| Q5 | Lectures avant de compter | **A** — 3 identiques, 5 en OCR (le consensus de la décision 19 s'étend au Suivi, avec son accord) |
| Q6 | Bouton sur la fiche | **B** — sous « Reprendre le scan », avec le compte des perçus, « avec la couleur de "reprendre le scan", et reprendre le scan prend la couleurs des autre bouton » |
| Q7 | Historique | **B** — un petit bouton dans l'en-tête ouvre un écran à part |
| Q8 | Forme du code couleur | **A** — une bande sur le bord de la ligne |
| Q9 | Couleurs | **A** — vert en stock, orange perçu |
| Q10 | Fichiers | **B** — datés, « sans "_" pour un espace simple et change "etat" pour "inventaire" » : `Radios inventaire 2026-12-02.csv`, `Radios journal 2026-12-02.csv` |
| Q11 | Libellé | **A** — « Suivi » |
| — | Remarque | « une lecture refusée ne fait que vibrer. A retirer, un refus ne fait rien » : **pas de vibration sur un refus** |

Acceptés sans remarque : le journal ne s'efface pas (une erreur se corrige par le
mouvement inverse) ; l'écran Suivi garde l'ordre de Consulter ; supprimer un dossier
supprime son journal, et la fenêtre de confirmation le dit ; le choix du mode précède la
caméra, comme pour « Reprendre le scan » ; un dossier sans mouvement s'exporte comme
avant ; la mise à jour s'installe par-dessus la 1.13.

## 2. Ce qui attend sa réponse (posé le 2026-12-02, page « Choix du Suivi », second tour)

| # | Question | Choix (recommandation en premier) | Ce qui en dépend |
|---|---|---|---|
| Q12 | Numéro absent du dossier : que fait « Ajouter » dans la fenêtre de confirmation ? | A. ajouté au dossier, puis perçu par la personne en cours · B. ajouté seulement, il reste en stock · C. autre | T8 |
| Q13 | Une lecture refusée | A. le bandeau gris seul, sans vibration · B. rien du tout | T8 |
| Q14 | Les vibrations existantes de Scanner et de Comparer | A. inchangées · B. retirées aussi | T8 |
| Q15 | La fiche avec son mélange de couleurs (`q15-fiche.png`) | oui · non | T6 |

Une question sans réponse ne reçoit pas la recommandation d'office : la tâche attend.

## 3. Tâches

| # | Tâche | Ce qu'il pourra observer | État |
|---|---|---|---|
| T1 | Base : table des mouvements, version 3, migration 2 → 3 écrite et testée | Après la mise à jour, ses dossiers et ses noms sont là | ⬜ |
| T2 | Moteur du stock (domaine pur) : perception, réintégration, refus, numéro inconnu | — | ⬜ |
| T3 | Dépôt du Suivi : l'état et le journal écrits ensemble ; un nom posé à la main ou importé écrit aussi son mouvement | Un nom donné à la main apparaît dans l'historique | ⬜ |
| T4 | Fichiers `inventaire` et `journal`, noms datés avec espaces, envoi à deux pièces jointes | Le mail porte deux fichiers qui s'ouvrent dans le tableur | ⬜ |
| T5 | Écran Suivi (bande verte ou orange, compteurs, deux boutons) et écran Historique | L'horloge de l'en-tête montre les mouvements, le plus récent en haut | ⬜ |
| T6 | Fiche du dossier : « Suivi » en bouton clair avec le compte, « Reprendre le scan » dans la couleur des autres | Le bouton clair de la fiche est « Suivi », avec le nombre d'articles perçus | ⬜ attend Q15 |
| T7 | Scan en Suivi : choix du mode, fenêtre du nom, nom rappelé dans l'en-tête et « Changer », lectures répétées, perception et réintégration | Un nom, trois articles scannés sans toucher l'écran : les trois passent à l'orange | ⬜ |
| T8 | Numéro absent (fenêtre de confirmation) et lecture refusée | — | ⬜ attend Q12, Q13, Q14 |
| T9 | Écran « Exporter en .csv » d'un dossier suivi | Deux noms de fichiers annoncés sous le champ | ⬜ |
| T10 | Vérification sur émulateur (GitHub Actions) : mise à jour par-dessus la 1.13, fiche, Suivi, nom posé à la main, historique, fichiers relus | — | ⬜ |
| T11 | Version 1.14, consignes à jour, livraison | La mise à jour est proposée par l'application | ⬜ |

## 4. Ce qui ne se vérifie que sur son téléphone

- lire de vraies étiquettes en perception et en réintégration, dans son mode (OCR) ;
- la tenue des 3 ou 5 lectures identiques en situation ;
- la fenêtre du nom avec le clavier de One UI ;
- les deux pièces jointes dans son application de messagerie.

## 5. Choix du développeur (à reporter dans la décision 38 à la livraison)

- Colonnes : `valeur;etat;nom;date` (inventaire, `EN STOCK` ou `PERCU`, date du dernier
  mouvement) et `date;mouvement;valeur;nom` (journal, `PERCEPTION` ou `REINTEGRATION`).
- Un nom changé à la main de X à Y écrit deux lignes : réintégration de X, perception de Y.
- Les noms saisis avant la 1.14 sont « perçus » sans date : le journal ne les invente pas.
- L'origine d'un mouvement (scan, main, import) est gardée en base, pas dans le fichier.
- Le compte du bouton « Suivi » s'affiche même à zéro.
