#!/usr/bin/env python3
"""Deroule sur l'emulateur que voit adb la mise a jour vers la version des noms, puis
l'attribution et l'import des noms (decision 36 de consignes/contexte.md).

Le parcours est celui du telephone de l'utilisateur : la version precedente, telle
qu'elle a ete publiee, est installee et contient un dossier ; la nouvelle version
s'installe par-dessus ; le dossier doit etre intact, puis chaque geste de la fonction
est joue en lisant l'ecran. Des captures sont ecrites dans le journal, encodees en
base64 entre deux reperes : extraire.py les en ressort.

Usage : verifier.py <apk de la version precedente> <apk de la nouvelle version>
"""

import base64
import os
import re
import subprocess
import sys
import tempfile
import time

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "verif-maj"))

import ui  # noqa: E402
from ui import adb, dump, find, show, texts  # noqa: E402

APP = "com.suiviemat.app"
ACTIVITY = f"{APP}/com.scanlist.app.MainActivity"
DATA = f"/data/data/{APP}"
DB = f"{DATA}/databases/scanlist.db"

# Donnees inventees : le journal d'une execution est public.
NUMEROS = ["000 000 271 604 318 C", "000 000 271 604 325 C", "000 000 271 604 349 C"]
INCONNU = "000 000 271 604 402 C"
FICHIER = "Radios_noms.csv"

# Les fichiers pousses vers l'emulateur sont ecrits hors du depot.
TRAVAIL = tempfile.mkdtemp(prefix="verif-noms-")


def capture(name):
    """Ecrit l'ecran dans le journal, en PNG encode, entre deux reperes."""
    png = subprocess.run(["adb", "exec-out", "screencap", "-p"], check=True, capture_output=True).stdout
    encoded = base64.b64encode(png).decode("ascii")
    print(f"IMG-DEBUT {name}", flush=True)
    for start in range(0, len(encoded), 76):
        print(encoded[start:start + 76])
    print(f"IMG-FIN {name}", flush=True)


def fail(message):
    print(f"ECHEC : {message}", flush=True)
    print(f"Ecran au moment de l'echec : {texts()}", flush=True)
    capture("echec")
    sys.exit(1)


def settle(seconds):
    """Laisse l'emulateur se poser, en fermant les fenetres systeme qui surgissent."""
    deadline = time.time() + seconds
    while time.time() < deadline:
        ui.dismiss_system_dialog(ui.nodes(dump()))
        time.sleep(2)


def expect(label, timeout=30, exact=True):
    node = ui.wait_for(label, timeout, exact)
    if node is None:
        fail(f"« {label} » n'est pas a l'ecran")
    return node


def appears(label, timeout):
    """Vrai si le texte arrive a l'ecran avant l'expiration ; n'echoue pas sinon."""
    deadline = time.time() + timeout
    while time.time() < deadline:
        if find(label) is not None:
            return True
        time.sleep(1)
    return False


def tap_text(label, timeout=30, exact=True, index=0):
    """Appuie sur la [index]-ieme occurrence d'un texte, une fois qu'il est a l'ecran."""
    expect(label, timeout, exact)
    matches = [n for n in ui.nodes(dump()) if n.get("text") == label or (not exact and label in n.get("text"))]
    if len(matches) <= index:
        fail(f"« {label} » n'apparait pas {index + 1} fois")
    ui.tap(matches[index])


def count(label):
    return sum(1 for text in texts() if text == label)


def wait_until(what, condition, timeout=30):
    deadline = time.time() + timeout
    while time.time() < deadline:
        if condition():
            return
        time.sleep(1)
    fail(f"{what} : toujours pas apres {timeout} s")


def by_description(description):
    root = dump()
    if root is None:
        return None
    for node in root.iter("node"):
        if node.get("content-desc") == description:
            return node
    return None


def installed_version():
    for line in adb("shell", "dumpsys", "package", APP).splitlines():
        if "versionName=" in line:
            return line.split("versionName=")[1].strip()
    return None


def expected_version():
    gradle = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "build.gradle.kts")).read()
    return re.search(r'versionName = "([^"]+)"', gradle).group(1)


def launch():
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    expect("Nouveau scan", timeout=90)


def open_folder(name):
    tap_text("Dossiers")
    tap_text(name)
    expect("Reprendre le scan")


def back():
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(1)


def keyboard_shown():
    state = adb("shell", "dumpsys", "input_method")
    return "mInputShown=true" in state


def prepare_screen():
    """L'ecran du telephone de reference : 384 dp de large, police a 115 %, theme sombre."""
    adb("shell", "wm", "size", "1080x2340")
    adb("shell", "wm", "density", "450")
    adb("shell", "settings", "put", "system", "font_scale", "1.15")
    adb("shell", "cmd", "uimode", "night", "yes")
    # Un emulateur a un clavier materiel : sans ce reglage, le clavier a l'ecran ne
    # s'ouvrirait jamais et on ne verifierait pas ce que voit un telephone.
    adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "1")
    adb("shell", "settings", "put", "global", "package_verifier_enable", "0")
    adb("shell", "settings", "put", "global", "verifier_verify_adb_installs", "0")
    # Sans reseau, l'application ne propose pas de mise a jour au milieu du parcours :
    # la version precedente verrait la suivante des sa publication. La mise a jour
    # integree a sa propre verification (verif-maj/).
    adb("shell", "cmd", "connectivity", "airplane-mode", "enable", check=False)


def fill_old_database():
    """Ecrit un dossier dans la base de la version precedente, creee par elle-meme."""
    adb("shell", "am", "force-stop", APP)
    owner = adb("shell", "stat", "-c", "%u:%g", DB).strip()
    now = int(time.time() * 1000)
    rows = [
        "INSERT INTO folders (id, name, kind, defaultScanMode, createdAt, updatedAt) "
        f"VALUES (101, 'Radios', 'SCAN', 'OCR', {now - 600000}, {now - 60000});",
        "INSERT INTO folders (id, name, kind, defaultScanMode, createdAt, updatedAt) "
        f"VALUES (102, 'Gilets', 'SCAN', 'QR_CODE', {now - 900000}, {now - 800000});",
        "INSERT INTO scan_items (folderId, value, rawValue, mode, symbology, regexRuleId, scannedAt) "
        f"VALUES (102, 'GIL-0001', 'GIL-0001', 'QR_CODE', 'QR_CODE', NULL, {now - 800000});",
    ]
    for index, value in enumerate(NUMEROS):
        rows.append(
            "INSERT INTO scan_items (folderId, value, rawValue, mode, symbology, regexRuleId, scannedAt) "
            f"VALUES (101, '{value}', '{value}', 'OCR', NULL, NULL, {now - 60000 - index * 120000});"
        )
    sql = os.path.join(TRAVAIL, "donnees.sql")
    with open(sql, "w") as script:
        script.write("\n".join(rows) + "\n")
    adb("push", sql, "/data/local/tmp/donnees.sql")
    print(adb("shell", f"sqlite3 {DB} < /data/local/tmp/donnees.sql && echo SQL-OK"), flush=True)
    print("Schema de la base precedente : "
          + adb("shell", f"sqlite3 {DB} \"PRAGMA user_version; SELECT name FROM sqlite_master WHERE type='table' ORDER BY name;\"").replace("\n", " "),
          flush=True)
    # sqlite3 a tourne en root : ses fichiers doivent revenir a l'application.
    adb("shell", f"chown -R {owner} {DATA}/databases && restorecon -R {DATA}/databases")


def pick_file():
    """Choisit le fichier dans le selecteur d'Android, ouvert par « Importer des noms »."""
    if not appears(FICHIER, timeout=10):
        show("Selecteur de fichiers a l'ouverture")
        roots = by_description("Show roots")
        if roots is None:
            fail("le selecteur de fichiers n'a ni le fichier ni son menu")
        ui.tap(roots)
        tap_text("Downloads")
    tap_text(FICHIER)


def main():
    old_apk, new_apk = sys.argv[1], sys.argv[2]
    expected = expected_version()
    print(f"ABI de l'emulateur : {adb('shell', 'getprop', 'ro.product.cpu.abilist').strip()}", flush=True)

    adb("root")
    adb("wait-for-device")
    time.sleep(3)
    prepare_screen()
    # Le changement de taille d'ecran relance le lanceur : on attend qu'il soit pose.
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    settle(25)

    # 1. La version precedente, telle que publiee, et un dossier dans sa base.
    adb("install", "-r", old_apk)
    old = installed_version()
    print(f"Version precedente installee : {old}", flush=True)
    launch()
    tap_text("Dossiers")
    time.sleep(3)
    fill_old_database()
    launch()
    open_folder("Radios")
    show(f"Fiche du dossier en {old}")
    for value in NUMEROS:
        if find(value) is None:
            fail(f"la version {old} ne montre pas {value}")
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
    for value in NUMEROS:
        if find(value) is None:
            fail(f"{value} a disparu a la mise a jour")
    if count("Ajouter un nom") != len(NUMEROS):
        fail("chaque numero sans nom devrait proposer « Ajouter un nom »")
    # Depuis la 1.19, l'import des noms est dans la feuille « Importer / exporter ».
    expect("Importer / exporter")
    print("Schema de la base apres la mise a jour : "
          + adb("shell", f"sqlite3 {DB} \"PRAGMA user_version; SELECT name FROM sqlite_master WHERE type='table' ORDER BY name;\"").replace("\n", " "),
          flush=True)
    capture("02-fiche-apres-mise-a-jour")

    # 3. Toucher un numero ouvre la fenetre du nom, clavier ouvert.
    tap_text("Ajouter un nom", index=0)
    expect("Attribuer un nom")
    wait_until("clavier ouvert", keyboard_shown, timeout=15)
    show("Fenetre du nom, champ vide")
    capture("03-fenetre-du-nom")
    adb("shell", "input", "text", "DURAND%sPaul")
    time.sleep(1)
    show("Fenetre du nom, nom tape")
    tap_text("Valider")
    wait_until("fenetre fermee", lambda: find("Attribuer un nom") is None)
    expect("DURAND Paul")
    if count("Ajouter un nom") != 2:
        fail("un seul numero devait recevoir le nom")
    show("Fiche apres le premier nom")

    # 4. Le nom deja saisi est propose : un appui l'attribue et ferme.
    tap_text("Ajouter un nom", index=0)
    expect("Attribuer un nom")
    expect("Déjà saisis")
    show("Fenetre du nom, noms deja saisis")
    capture("04-fenetre-noms-deja-saisis")
    # Le nom est a l'ecran deux fois : sur la fiche, derriere, et dans la fenetre.
    # uiautomator ne rend que la fenetre active : la seule occurrence est la pastille.
    tap_text("DURAND Paul")
    wait_until("fenetre fermee", lambda: find("Attribuer un nom") is None)
    wait_until("deux numeros au meme nom", lambda: count("DURAND Paul") == 2)
    show("Fiche apres le nom repris d'un appui")

    # 5. Toucher une ligne nommee rouvre son nom ; champ vide puis Valider le retire.
    tap_text("DURAND Paul", index=0)
    expect("Attribuer un nom")
    show("Fenetre du nom rouverte sur un nom existant")
    clear = by_description("Effacer le nom")
    if clear is None:
        fail("la croix « Effacer le nom » est absente")
    ui.tap(clear)
    time.sleep(1)
    tap_text("Valider")
    wait_until("fenetre fermee", lambda: find("Attribuer un nom") is None)
    wait_until("nom retire", lambda: count("DURAND Paul") == 1 and count("Ajouter un nom") == 2)
    show("Fiche apres le retrait d'un nom")

    # 6. Import : le fichier du dossier, complete dans un tableur, en Windows-1252.
    lines = [
        "valeur;nom;mode;symbologie;date_scan",
        f"{NUMEROS[0]};MARTIN Zoé;OCR;;",
        f"{NUMEROS[1]};MOREAU Léa;OCR;;",
        f"{NUMEROS[2]};;OCR;;",
        f"{INCONNU};DUBOIS Hugo;;;",
    ]
    local = os.path.join(TRAVAIL, FICHIER)
    with open(local, "wb") as csv:
        csv.write(("\r\n".join(lines) + "\r\n").encode("cp1252"))
    adb("push", local, f"/sdcard/Download/{FICHIER}")
    # Le selecteur de fichiers lit l'index des medias : le fichier doit y entrer.
    adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
        "-d", f"file:///sdcard/Download/{FICHIER}", check=False)
    adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_file",
        "--arg", f"/sdcard/Download/{FICHIER}", check=False)
    time.sleep(2)
    tap_text("Importer / exporter")
    tap_text("Importer des noms")
    time.sleep(2)
    pick_file()
    expect("nom à ajouter")
    show("Resume de l'import")
    for label in ("nom à remplacer par celui du fichier", "numéro absent du dossier : ignoré", INCONNU, FICHIER):
        if find(label) is None:
            fail(f"le resume ne dit pas « {label} »")
    capture("05-resume-import")
    tap_text("Importer")
    expect("MARTIN Zoé")
    expect("MOREAU Léa")
    show("Fiche apres l'import")
    if find(INCONNU) is not None:
        fail("le numero absent du dossier y est entre")
    if count("Ajouter un nom") != 1 or find("DURAND Paul") is not None:
        fail("l'import devait nommer deux numeros et remplacer l'ancien nom")
    capture("06-fiche-apres-import")

    # 7. Consulter montre les memes noms.
    tap_text("Consulter")
    expect("Lancer la fonction Comparer")
    show("Consulter")
    for label in ("MARTIN Zoé", "MOREAU Léa", "Ajouter un nom", *NUMEROS):
        if find(label) is None:
            fail(f"Consulter ne montre pas « {label} »")
    capture("07-consulter")
    back()

    # 8. L'export porte les noms. Depuis la 1.14, un nom s'ecrit avec son mouvement :
    # le dossier a donc un journal, et s'exporte en deux fichiers, l'inventaire (qui a
    # quoi) et le journal. Ce controle attendait encore l'export simple de la 1.13.
    tap_text("Importer / exporter")
    tap_text("Exporter en .csv")
    expect("Envoyer par email")
    show("Ecran d'export")
    today = adb("shell", "date", "+%Y-%m-%d").strip()
    inventory_name = f"Radios inventaire {today}.csv"
    journal_name = f"Radios journal {today}.csv"
    for label in ("2 fichiers : 3 articles, 6 mouvements", inventory_name, journal_name):
        if find(label) is None:
            fail(f"l'ecran d'export ne montre pas « {label} »")
    tap_text("Envoyer par email")
    time.sleep(4)
    names = adb("shell", f"ls {DATA}/cache/exports/", check=False).strip().splitlines()
    files = {name: adb("shell", f"cat '{DATA}/cache/exports/{name}'", check=False) for name in names}
    for name, content in files.items():
        print(f"Fichier exporte « {name} » :", flush=True)
        print(content, flush=True)
    if sorted(files) != sorted([inventory_name, journal_name]):
        fail(f"l'export devait ecrire {inventory_name} et {journal_name}, pas {sorted(files)}")

    def rows(name):
        return [line for line in files[name].replace("﻿", "").replace("\r", "").split("\n") if line]

    date = r"\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}"
    expected_inventory = [
        r"valeur;etat;nom;date",
        # Du premier scanne au dernier ; jamais nomme, donc sans date.
        rf"{NUMEROS[2]};EN STOCK;;",
        rf"{NUMEROS[1]};PERCU;MOREAU Léa;{date}",
        rf"{NUMEROS[0]};PERCU;MARTIN Zoé;{date}",
    ]
    lines = rows(inventory_name)
    if len(lines) != len(expected_inventory) or not all(re.fullmatch(p, l) for p, l in zip(expected_inventory, lines)):
        fail("l'inventaire exporte n'est pas celui attendu")
    # Les noms poses a la main, retires, puis importes : chacun a laisse sa ligne. L'ordre
    # des lignes d'un meme import n'est pas ce que ce controle garde.
    journal = rows(journal_name)
    if journal[:1] != ["date;mouvement;valeur;nom"] or not all(re.match(rf"{date};", l) for l in journal[1:]):
        fail("le journal exporte n'a pas la forme attendue")
    expected_moves = [
        f"PERCEPTION;{NUMEROS[0]};DURAND Paul",
        f"PERCEPTION;{NUMEROS[1]};DURAND Paul",
        f"REINTEGRATION;{NUMEROS[0]};DURAND Paul",
        f"PERCEPTION;{NUMEROS[0]};MARTIN Zoé",
        f"REINTEGRATION;{NUMEROS[1]};DURAND Paul",
        f"PERCEPTION;{NUMEROS[1]};MOREAU Léa",
    ]
    if sorted(l.split(";", 1)[1] for l in journal[1:]) != sorted(expected_moves):
        fail("le journal exporte n'est pas celui attendu")

    # 9. Comparer n'a pas change : la liste de reference porte les numeros, pas les noms.
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    adb("shell", "am", "force-stop", APP)
    launch()
    tap_text("Comparer")
    tap_text("Radios")
    expect("Lancer le scan")
    show("Comparaison lancee depuis le dossier")
    for value in NUMEROS:
        if find(value) is None:
            fail(f"la comparaison ne liste pas {value}")
    if find("MARTIN Zoé") is not None:
        fail("la comparaison affiche un nom : elle ne devait pas changer")

    print("VERIFICATION REUSSIE : mise a jour sans perte, noms attribues, importes et exportes", flush=True)


if __name__ == "__main__":
    main()
