#!/usr/bin/env python3
"""Deroule sur l'emulateur que voit adb la mise a jour par-dessus la version precedente,
puis le suivi d'un dossier (perception et reintegration, decision 38 de
consignes/contexte.md) et la memoire du mode et de la formule (decision 40).

Le parcours est celui du telephone de l'utilisateur : la version precedente, telle
qu'elle a ete publiee, est installee et contient un dossier dont certains numeros ont
deja un nom ; la nouvelle version s'installe par-dessus ; le dossier doit etre intact,
ses noms devenus des articles percus, puis chaque ecran du suivi est joue en lisant
l'ecran. Les outils sont ceux de la verification des noms (verif-noms/verifier.py).

Ce que l'emulateur ne peut pas faire : lire une etiquette. La camera et le NFC n'y
rendent rien ; un mouvement pose par un scan se verifie sur le telephone. Ici, les
mouvements viennent des noms poses a la main, qui passent par le meme journal.

Depuis la decision 40, aucun ecran de choix du mode ne precede la camera : le dossier
du parcours est un dossier de puces, qui s'ouvre en NFC, et le passage par l'OCR se fait
par la pastille du mode, permission de la camera donnee d'avance.

Usage : verifier.py <apk de la version precedente> <apk de la nouvelle version>
"""

import importlib.util
import os
import re
import sys
import time

ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(ICI, "..", "verif-maj"))

import ui  # noqa: E402
from ui import adb, dump  # noqa: E402

# Les memes outils que la verification des noms, charges sous un autre nom : les deux
# scripts s'appellent verifier.py.
_spec = importlib.util.spec_from_file_location("verif_noms", os.path.join(ICI, "..", "verif-noms", "verifier.py"))
noms = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(noms)

fail, settle = noms.fail, noms.settle
wait_until, back = noms.wait_until, noms.back
installed_version, expected_version = noms.installed_version, noms.expected_version
launch, prepare_screen, keyboard_shown = noms.launch, noms.prepare_screen, noms.keyboard_shown

APP, DATA, DB = noms.APP, noms.DATA, noms.DB

# Donnees inventees : le journal d'une execution est public.
NUMEROS = [
    "000 000 271 604 318 C",
    "000 000 271 604 325 C",
    "000 000 271 604 332 C",
    "000 000 271 604 349 C",
    "000 000 271 604 356 C",
]
# La formule tapee pendant le parcours : sans barre oblique inversee, que la saisie par
# adb ne transmet pas telle quelle.
FORMULE = "M[0-9]{4}"
# Les noms que portait deja le dossier avant la mise a jour.
ANCIENS = {0: "DURAND Paul", 2: "MOREAU Lea"}


def screen():
    """L'arbre de l'ecran de l'application, jamais celui d'une fenetre du systeme.

    L'emulateur pose de temps a autre « Pixel Launcher isn't responding » par-dessus
    l'application : une lecture faite a cet instant ne voit plus qu'elle, et une
    lecture ratee ne voit rien. L'execution n° 4 est tombee dessus entre la recherche
    d'un bouton et l'appui. Toute lecture passe donc par ici : la fenetre est fermee,
    puis l'ecran relu.
    """
    deadline = time.time() + 30
    while True:
        root = dump()
        found = ui.nodes(root)
        if found and not ui.dismiss_system_dialog(found):
            return root
        if time.time() > deadline:
            fail("l'ecran de l'application ne se lit pas")
        time.sleep(1)


def texts():
    return [node.get("text") for node in ui.nodes(screen())]


def show(title):
    print(f"--- {title} : {texts()}", flush=True)


def capture(name):
    # La fenetre du systeme ecartee avant la photo, sinon c'est elle qu'on archive.
    screen()
    noms.capture(name)


def shown(label):
    """Vrai si un texte de l'ecran contient [label].

    Une ligne ou un bouton Compose se presente tantot comme un seul texte reunissant
    ceux de ses elements, tantot texte par texte : chercher une partie couvre les deux.
    """
    return any(label in text for text in texts())


def expect(label, timeout=30):
    node = ui.wait_for(label, timeout, exact=False)
    if node is None:
        fail(f"« {label} » n'est pas a l'ecran")
    return node


def refuse(label, why):
    if shown(label):
        fail(f"« {label} » est a l'ecran : {why}")


def tap(label, timeout=30, index=0):
    """Appuie sur la [index]-ieme zone dont le texte contient [label].

    La zone est cherchee et touchee d'apres la meme lecture de l'ecran : chercher sur
    une lecture puis toucher d'apres une autre laissait la fenetre du systeme se
    glisser entre les deux.
    """
    deadline = time.time() + timeout
    while True:
        matches = [n for n in ui.nodes(screen()) if label in n.get("text")]
        if len(matches) > index:
            ui.tap(matches[index])
            time.sleep(1)
            return
        if time.time() > deadline:
            fail(f"« {label} » n'apparait pas {index + 1} fois")
        time.sleep(1)


def by_description(description):
    return next((n for n in screen().iter("node") if n.get("content-desc") == description), None)


def tap_description(description):
    deadline = time.time() + 20
    while True:
        node = by_description(description)
        if node is not None:
            ui.tap(node)
            time.sleep(1)
            return
        if time.time() > deadline:
            fail(f"le bouton « {description} » est absent")
        time.sleep(1)


def button_enabled(label):
    """Vrai si le bouton dont le texte contient [label] repond a l'appui.

    Compose rend un bouton comme un conteneur et son texte comme un enfant : c'est le
    conteneur qui porte l'etat eteint, le texte, lui, se dit toujours actif. Ne lire
    que le texte a fait echouer a tort l'execution n° 2. On remonte donc du texte a
    ses conteneurs, et la chaine lue s'ecrit dans le journal.
    """
    root = screen()
    found = next((n for n in ui.nodes(root) if label in n.get("text")), None)
    if found is None:
        fail(f"« {label} » n'est pas a l'ecran")
    parents = {child: parent for parent in root.iter() for child in parent}
    chain = []
    while found is not None and found.tag == "node":
        chain.append(found)
        found = parents.get(found)
    states = [f"{n.get('class', '').split('.')[-1]}:{n.get('enabled')}" for n in chain]
    print(f"    « {label} » et ses conteneurs : {' < '.join(states)}", flush=True)
    return all(n.get("enabled") != "false" for n in chain)


def occurrences(label):
    return sum(text.count(label) for text in texts())


def open_folder(name):
    tap("Dossiers")
    tap(name)
    expect("Reprendre le scan")


def schema():
    return adb(
        "shell",
        f"sqlite3 {DB} \"PRAGMA user_version; SELECT name FROM sqlite_master WHERE type='table' ORDER BY name;\"",
    ).replace("\n", " ")


def movements():
    return adb(
        "shell",
        f"sqlite3 {DB} \"SELECT kind || '|' || value || '|' || name || '|' || origin FROM movements ORDER BY movedAt, id;\"",
    ).strip().splitlines()


def scan_memory(folder_id=101):
    """Ce que le dossier a retenu : mode | formule OCR | groupe | filtre 2D | filtre codes-barres."""
    return adb(
        "shell",
        f"sqlite3 {DB} \"SELECT defaultScanMode || '|' || IFNULL(ocrPattern, '-') || '|' || ocrGroupIndex "
        f"|| '|' || IFNULL(qrPattern, '-') || '|' || IFNULL(barcodePattern, '-') FROM folders WHERE id = {folder_id};\"",
    ).strip()


def expect_memory(expected, what):
    """La base suit l'ecran avec un temps de retard : l'ecriture part apres l'affichage."""
    deadline = time.time() + 15
    while scan_memory() != expected and time.time() < deadline:
        time.sleep(1)
    print(f"    Memoire du dossier {what} : {scan_memory()}", flush=True)
    if scan_memory() != expected:
        fail(f"le dossier devait retenir « {expected} » {what}")


def fill_old_database():
    """Ecrit dans la base de la version precedente, creee par elle-meme, le dossier du parcours.

    « Radios » est un dossier de puces : le NFC est le seul mode qui se joue sans
    camera, et depuis la decision 40 le suivi s'ouvre dans le mode du dossier.
    """
    adb("shell", "am", "force-stop", APP)
    owner = adb("shell", "stat", "-c", "%u:%g", DB).strip()
    now = int(time.time() * 1000)
    rows = [
        "INSERT INTO folders (id, name, kind, defaultScanMode, createdAt, updatedAt) "
        f"VALUES (101, 'Radios', 'SCAN', 'NFC', {now - 600000}, {now - 60000});",
        "INSERT INTO folders (id, name, kind, defaultScanMode, createdAt, updatedAt) "
        f"VALUES (102, 'Gilets', 'SCAN', 'QR_CODE', {now - 900000}, {now - 800000});",
        "INSERT INTO scan_items (folderId, value, rawValue, mode, symbology, regexRuleId, scannedAt, assignedName) "
        f"VALUES (102, 'GIL-0001', 'GIL-0001', 'QR_CODE', 'QR_CODE', NULL, {now - 800000}, NULL);",
    ]
    for index, value in enumerate(NUMEROS):
        name = f"'{ANCIENS[index]}'" if index in ANCIENS else "NULL"
        rows.append(
            "INSERT INTO scan_items (folderId, value, rawValue, mode, symbology, regexRuleId, scannedAt, assignedName) "
            f"VALUES (101, '{value}', '{value}', 'NFC', NULL, NULL, {now - 60000 - index * 120000}, {name});"
        )
    sql = os.path.join(noms.TRAVAIL, "donnees-suivi.sql")
    with open(sql, "w") as script:
        script.write("\n".join(rows) + "\n")
    adb("push", sql, "/data/local/tmp/donnees-suivi.sql")
    print(adb("shell", f"sqlite3 {DB} < /data/local/tmp/donnees-suivi.sql && echo SQL-OK"), flush=True)
    print("Schema de la base precedente : " + schema(), flush=True)
    # sqlite3 a tourne en root : ses fichiers doivent revenir a l'application.
    adb("shell", f"chown -R {owner} {DATA}/databases && restorecon -R {DATA}/databases")


def exported_files():
    names = adb("shell", f"ls {DATA}/cache/exports/", check=False).strip().splitlines()
    return {name: adb("shell", f"cat '{DATA}/cache/exports/{name}'", check=False) for name in names}


def main():
    old_apk, new_apk = sys.argv[1], sys.argv[2]
    expected = expected_version()
    print(f"ABI de l'emulateur : {adb('shell', 'getprop', 'ro.product.cpu.abilist').strip()}", flush=True)

    adb("root")
    adb("wait-for-device")
    time.sleep(3)
    prepare_screen()
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    settle(25)
    today = adb("shell", "date", "+%Y-%m-%d").strip()

    # 1. La version precedente, telle que publiee, et un dossier dont deux numeros ont un nom.
    adb("install", "-r", old_apk)
    old = installed_version()
    print(f"Version precedente installee : {old}", flush=True)
    launch()
    tap("Dossiers")
    time.sleep(3)
    fill_old_database()
    launch()
    open_folder("Radios")
    show(f"Fiche du dossier en {old}")
    for value in NUMEROS[:3]:
        if not shown(value):
            fail(f"la version {old} ne montre pas {value}")
    for name in ANCIENS.values():
        if not shown(name):
            fail(f"la version {old} ne montre pas le nom {name}")
    capture(f"01-fiche-version-{old}")

    # 2. La nouvelle version s'installe par-dessus : rien ne doit manquer.
    adb("shell", "am", "force-stop", APP)
    adb("install", "-r", new_apk)
    version = installed_version()
    print(f"Version installee par-dessus : {version}", flush=True)
    if version != expected:
        fail(f"la version installee n'est pas {expected}")
    launch()
    open_folder("Radios")
    show(f"Fiche du dossier en {version}")
    for value in NUMEROS[:3]:
        if not shown(value):
            fail(f"{value} a disparu a la mise a jour")
    for name in ANCIENS.values():
        if not shown(name):
            fail(f"le nom {name} a disparu a la mise a jour")
    after = schema()
    print("Schema de la base apres la mise a jour : " + after, flush=True)
    if not after.startswith("4 ") or "movements" not in after:
        fail("la base devait passer en version 4, en gardant la table des mouvements")
    expect_memory("NFC|-|0|-|-", "apres la mise a jour")
    # La permission est donnee d'avance : sa fenetre appartient au systeme, et le
    # parcours passe plus loin par l'OCR.
    adb("shell", "pm", "grant", APP, "android.permission.CAMERA")
    if movements():
        fail("le journal devait commencer vide")
    # Le bouton du suivi porte le nombre d'articles deja au nom de quelqu'un.
    expect("Suivi")
    expect("2 perçus")
    capture("02-fiche-apres-mise-a-jour")

    # 3. L'ecran Suivi : les numeros deja nommes sont percus, les autres en stock.
    tap("Suivi")
    expect("3 en stock")
    expect("2 perçus")
    show("Ecran Suivi apres la mise a jour")
    for value in NUMEROS:
        if not shown(value):
            fail(f"l'ecran Suivi ne montre pas {value}")
    for name in ANCIENS.values():
        if not shown(name):
            fail(f"l'ecran Suivi ne montre pas {name}")
    if occurrences("En stock") != 3:
        fail("trois articles devaient se dire « En stock »")
    expect("Perception")
    expect("Réintégration")
    capture("03-suivi-apres-mise-a-jour")

    # 4. L'historique s'ouvre par le bouton de l'en-tete ; il est vide.
    tap_description("Voir l'historique")
    expect("Historique")
    expect("Aucun mouvement")
    show("Historique vide")
    back()
    expect("3 en stock")
    back()
    expect("Reprendre le scan")

    # 5. Un nom pose a la main est une perception : il s'ecrit au journal.
    tap("Ajouter un nom", index=0)
    expect("Attribuer un nom")
    wait_until("clavier ouvert", keyboard_shown, timeout=15)
    adb("shell", "input", "text", "DUBOIS%sHugo")
    time.sleep(1)
    tap("Valider")
    wait_until("fenetre fermee", lambda: not shown("Attribuer un nom"))
    expect("DUBOIS Hugo")
    expect("3 perçus")
    show("Fiche apres un nom pose a la main")

    # 6. Un nom retire a la main est une reintegration.
    tap("DURAND Paul")
    expect("Attribuer un nom")
    clear = by_description("Effacer le nom")
    if clear is None:
        fail("la croix « Effacer le nom » est absente")
    ui.tap(clear)
    time.sleep(1)
    tap("Valider")
    wait_until("fenetre fermee", lambda: not shown("Attribuer un nom"))
    wait_until("nom retire", lambda: not shown("DURAND Paul"))
    expect("2 perçus")
    journal = movements()
    print(f"Journal en base : {journal}", flush=True)
    if journal != [
        f"PERCEPTION|{NUMEROS[1]}|DUBOIS Hugo|MANUAL",
        f"REINTEGRATION|{NUMEROS[0]}|DURAND Paul|MANUAL",
    ]:
        fail("le journal devait porter la perception puis la reintegration posees a la main")
    capture("04-fiche-apres-noms-a-la-main")

    # 7. L'ecran Suivi et l'historique suivent.
    tap("Suivi")
    expect("3 en stock")
    expect("2 perçus")
    show("Ecran Suivi apres deux mouvements")
    capture("05-suivi-apres-mouvements")
    tap_description("Voir l'historique")
    expect("Historique")
    show("Historique")
    for label in ("Réintégration", "DURAND Paul", "Perception", "DUBOIS Hugo", NUMEROS[0], NUMEROS[1]):
        if not shown(label):
            fail(f"l'historique ne montre pas « {label} »")
    refuse("Aucun mouvement", "l'historique n'est plus vide")
    # Le plus recent en haut : la reintegration avant la perception.
    read = " ".join(texts())
    if read.index("Réintégration") > read.index("Perception"):
        fail("l'historique devait montrer le mouvement le plus recent en premier")
    capture("06-historique")
    back()
    expect("3 en stock")

    # 8. Perception : plus d'ecran de choix (decision 40). L'ecran de scan s'ouvre dans
    # le mode du dossier, ici le NFC, et la fenetre du nom avec lui, clavier ouvert.
    tap("Perception")
    expect("Scanner")
    wait_until("clavier ouvert", keyboard_shown, timeout=15)
    show("Fenetre du nom de la perception")
    refuse("Code-barres", "l'ecran de choix du mode ne devait plus preceder la camera")
    for label in ("Perception", "Nom", "Déjà saisis", "Annuler"):
        if not shown(label):
            fail(f"la fenetre du nom ne montre pas « {label} »")
    # Celui qui a rendu son article reste propose, avec ceux qui en detiennent un.
    for name in ("DURAND Paul", "DUBOIS Hugo"):
        if not shown(name):
            fail(f"la fenetre du nom ne propose pas {name}")
    if button_enabled("Scanner"):
        fail("« Scanner » devait rester eteint tant que le nom est vide")
    capture("08-fenetre-du-nom")
    adb("shell", "input", "text", "PETIT%sNina")
    time.sleep(1)
    if not button_enabled("Scanner"):
        fail("« Scanner » devait s'allumer une fois le nom tape")
    tap("Scanner")
    wait_until("fenetre fermee", lambda: not shown("Déjà saisis") and not shown("Scanner"))
    expect("PETIT Nina")
    expect("Changer")
    expect("Mouvements")
    show("Ecran de scan en perception")
    # Le dossier, puis son mode dans la pastille.
    for label in ("Perception", "Radios", "NFC/RFID", "perçu"):
        if not shown(label):
            fail(f"l'ecran de scan ne montre pas « {label} »")
    refuse("Radios · NFC/RFID", "le mode devait passer dans sa pastille")
    capture("09-scan-perception")

    # « Changer » rouvre la fenetre ; « Annuler » garde le nom en cours.
    tap("Changer")
    expect("Scanner")
    show("Fenetre du nom rouverte par Changer")
    tap("Annuler")
    wait_until("fenetre fermee", lambda: not shown("Scanner"))
    expect("PETIT Nina")
    # Quitter la camera ramene a l'etat du stock, pas au choix du mode.
    back()
    expect("3 en stock")
    refuse("Mouvements", "le retour devait quitter l'ecran de scan")

    # Sans nom, pas de perception : « Annuler » referme l'ecran.
    tap("Perception")
    expect("Scanner")
    tap("Annuler")
    expect("3 en stock")
    refuse("Mouvements", "annuler le nom devait fermer l'ecran de scan")
    if len(movements()) != 2:
        fail("aucun mouvement ne devait s'ecrire sans lecture")

    # 9. Reintegration : pas d'ecran de choix non plus, et pas de nom a donner.
    tap("Réintégration")
    expect("Mouvements")
    show("Ecran de scan en reintegration")
    refuse("Code-barres", "l'ecran de choix du mode ne devait plus preceder la camera")
    for label in ("Réintégration", "Radios", "NFC/RFID", "réintégré"):
        if not shown(label):
            fail(f"l'ecran de scan ne montre pas « {label} »")
    refuse("Scanner", "la reintegration ne demande pas de nom")
    refuse("Changer", "la reintegration n'a pas de personne en cours")
    capture("10-scan-reintegration")
    back()
    expect("3 en stock")

    # 10. Le mode se change depuis l'ecran de scan : la pastille ouvre le menu des
    # quatre modes (decision 40).
    tap("Perception")
    expect("Scanner")
    adb("shell", "input", "text", "PETIT%sNina")
    time.sleep(1)
    tap("Scanner")
    expect("Changer")
    tap("NFC/RFID")
    # Le menu est une fenetre a lui seul : la lecture de l'ecran ne rend que ses lignes.
    for label in ("OCR", "Code 2D", "Code-barres", "NFC/RFID"):
        expect(label)
    show("Menu des modes")
    capture("13-menu-des-modes")

    # Passer a l'OCR rouvre la meme perception : le nom en cours est garde, il n'est
    # pas redemande.
    tap("OCR")
    wait_until("perception rouverte en OCR", lambda: shown("Formule") and not shown("Code-barres"))
    show("Perception rouverte en OCR")
    for label in ("Perception", "Radios", "OCR", "PETIT Nina", "Changer", "Modifier"):
        if not shown(label):
            fail(f"la perception rouverte en OCR ne montre pas « {label} »")
    refuse("Scanner", "le nom en cours ne devait pas etre redemande")
    refuse("NFC/RFID", "la pastille devait dire OCR")
    capture("14-perception-en-ocr")
    # Aucune formule n'a encore servi dans ce dossier : il retient le mode, rien d'autre.
    expect_memory("OCR|-|0|-|-", "apres le passage a l'OCR")

    # 11. La formule tapee, sans etre enregistree, est retenue par le dossier.
    tap("Modifier")
    expect("Formule regex")
    # Entre apostrophes pour l'interpreteur du telephone : crochets et accolades.
    adb("shell", "input", "text", f"'{FORMULE}'")
    time.sleep(1)
    show("Fenetre de la formule")
    if keyboard_shown():
        back()
    if shown("Valider"):
        tap("Valider")
    wait_until("fenetre de la formule fermee", lambda: not shown("Formule regex"))
    expect(FORMULE)
    capture("15-formule-saisie")
    expect_memory(f"OCR|{FORMULE}|0|-|-", "apres la saisie de la formule")
    back()
    expect("3 en stock")
    back()
    expect("Reprendre le scan")

    # 12. « Reprendre le scan » : droit a la camera, dans le dernier mode du dossier et
    # avec sa formule.
    tap("Reprendre le scan")
    expect("Dernières captures")
    show("Reprise du scan, dossier retenu en OCR")
    refuse("Code-barres", "l'ecran de choix du mode ne devait plus preceder la camera")
    for label in ("Radios", "OCR", "Formule", FORMULE, "Modifier"):
        if not shown(label):
            fail(f"la reprise du scan ne montre pas « {label} »")
    capture("16-reprise-en-ocr")

    # Un detour par le NFC : le dossier s'y rouvre, et sa formule OCR l'attend.
    tap("OCR")
    expect("Code-barres")
    tap("NFC/RFID")
    wait_until("dossier rouvert en NFC", lambda: shown("NFC/RFID") and not shown("Code-barres"))
    refuse("Formule", "le NFC n'a pas de formule")
    expect_memory(f"NFC|{FORMULE}|0|-|-", "apres le retour au NFC")
    back()
    expect("Reprendre le scan")
    tap("Reprendre le scan")
    expect("Dernières captures")
    show("Reprise du scan, dossier retenu en NFC")
    refuse("Code-barres", "l'ecran de choix du mode ne devait plus preceder la camera")
    refuse("Formule", "le dossier devait se rouvrir en NFC")
    expect("NFC/RFID")
    capture("17-reprise-en-nfc")
    tap("NFC/RFID")
    expect("Code-barres")
    tap("OCR")
    wait_until("dossier rouvert en OCR", lambda: shown("Formule") and not shown("Code-barres"))
    if not shown(FORMULE):
        fail("le detour par le NFC a fait perdre la formule du dossier")
    # Le dossier reste en NFC pour la suite, qui se joue sans camera.
    tap("OCR")
    expect("Code-barres")
    tap("NFC/RFID")
    wait_until("dossier rouvert en NFC", lambda: shown("NFC/RFID") and not shown("Code-barres"))
    expect_memory(f"NFC|{FORMULE}|0|-|-", "a la fin du parcours des modes")
    back()
    expect("Reprendre le scan")
    tap("Suivi")
    expect("3 en stock")

    # 13. L'export d'un dossier suivi : deux fichiers, l'inventaire et le journal.
    tap_description("Exporter en .csv")
    expect("Envoyer par email")
    show("Ecran d'export d'un dossier suivi")
    inventory_name = f"Radios inventaire {today}.csv"
    journal_name = f"Radios journal {today}.csv"
    for label in ("Nom des fichiers", "2 fichiers : 5 articles, 2 mouvements", inventory_name, journal_name):
        if not shown(label):
            fail(f"l'ecran d'export ne montre pas « {label} »")
    refuse("Colonnes : valeur, nom, mode", "ce sont les colonnes de l'export simple")
    capture("11-export-suivi")
    tap("Envoyer par email")
    time.sleep(4)
    files = exported_files()
    for name, content in files.items():
        print(f"Fichier exporte « {name} » :", flush=True)
        print(content, flush=True)
    if sorted(files) != sorted([inventory_name, journal_name]):
        fail(f"l'export devait ecrire {inventory_name} et {journal_name}, pas {sorted(files)}")
    inventory, journal_file = files[inventory_name], files[journal_name]
    date = r"\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}"
    expected_inventory = [
        r"valeur;etat;nom;date",
        # Du premier scanne au dernier.
        rf"{NUMEROS[4]};EN STOCK;;",
        rf"{NUMEROS[3]};EN STOCK;;",
        # Nomme avant le journal : percu, sans date.
        rf"{NUMEROS[2]};PERCU;MOREAU Lea;",
        rf"{NUMEROS[1]};PERCU;DUBOIS Hugo;{date}",
        rf"{NUMEROS[0]};EN STOCK;;{date}",
    ]
    lines = [line for line in inventory.replace("﻿", "").replace("\r", "").split("\n") if line]
    if len(lines) != len(expected_inventory) or not all(re.fullmatch(p, l) for p, l in zip(expected_inventory, lines)):
        fail("l'inventaire exporte n'est pas celui attendu")
    expected_journal = [
        r"date;mouvement;valeur;nom",
        rf"{date};PERCEPTION;{NUMEROS[1]};DUBOIS Hugo",
        rf"{date};REINTEGRATION;{NUMEROS[0]};DURAND Paul",
    ]
    lines = [line for line in journal_file.replace("﻿", "").replace("\r", "").split("\n") if line]
    if len(lines) != len(expected_journal) or not all(re.fullmatch(p, l) for p, l in zip(expected_journal, lines)):
        fail("le journal exporte n'est pas celui attendu")

    # 14. Supprimer le dossier emporterait son journal : la fenetre le dit.
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    adb("shell", "am", "force-stop", APP)
    launch()
    open_folder("Radios")
    tap_description("Plus d'options")
    tap("Supprimer le dossier")
    expect("son journal de 2 mouvement(s)")
    show("Fenetre de suppression d'un dossier suivi")
    capture("12-suppression")
    tap("Annuler")
    expect("Reprendre le scan")

    # 15. Un dossier sans mouvement n'a pas change : meme export, journal vide.
    back()
    tap("Gilets")
    expect("Reprendre le scan")
    expect("0 perçu")
    tap("Exporter en .csv")
    expect("Envoyer par email")
    show("Ecran d'export d'un dossier sans mouvement")
    for label in ("Nom du fichier d'export", "Colonnes : valeur, nom, mode, symbologie, date_scan", "1 ligne(s) à exporter"):
        if not shown(label):
            fail(f"l'export simple ne montre plus « {label} »")
    refuse("Nom des fichiers", "un dossier sans mouvement s'exporte en un seul fichier")
    back()

    # 16. Un dossier de codes 2D se rouvre lui aussi dans son mode, avec son filtre.
    tap("Reprendre le scan")
    expect("Dernières captures")
    show("Reprise du scan d'un dossier de codes 2D")
    for label in ("Gilets", "Code 2D", "Filtre", "aucun, tous les codes sont acceptés"):
        if not shown(label):
            fail(f"la reprise du dossier de codes 2D ne montre pas « {label} »")
    refuse("NFC/RFID", "l'ecran de choix du mode ne devait plus preceder la camera")
    capture("18-reprise-en-code-2d")

    print(
        "VERIFICATION REUSSIE : mise a jour sans perte, suivi, historique, export, "
        "mode et formule retenus par dossier",
        flush=True,
    )


if __name__ == "__main__":
    main()
