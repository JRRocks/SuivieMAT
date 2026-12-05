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
# Le fichier de reference de la comparaison sans dossier, invente lui aussi.
FICHIER_REFERENCE = "Reference_essai.csv"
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


# --- Ce que le telephone dit de la camera et de la veille ---------------------------
#
# L'ecran ne dit pas si la camera tourne : un apercu fige se lit comme un apercu vivant,
# et rien ne montre qu'un ecran va s'eteindre. Le service de la camera, lui, tient la
# liste de ses clients ouverts, et la fenetre porte ou non le drapeau qui interdit la
# veille. Un ecart ne change pas la suite du parcours : il est note, le parcours
# continue, et l'echec tombe a la fin avec tous les constats.

ECARTS = []


def camera_clients():
    """Les clients ouverts de la camera, tels que le service du telephone les liste."""
    out = adb("shell", "dumpsys", "media.camera")
    found = re.search(r"Active Camera Clients:\s*\[(.*?)\]", out, re.S)
    if found is None:
        print(out[:3000], flush=True)
        fail("outil : la liste des clients de la camera ne se lit pas")
    return " ".join(found.group(1).split())


def camera_count():
    out = adb("shell", "dumpsys", "media.camera")
    found = re.search(r"Number of camera devices:\s*(\d+)", out)
    return int(found.group(1)) if found else 0


def camera_open():
    """Vrai si l'application tient la camera ouverte.

    Seule la liste des clients ouverts le dit. La fiche de la camera (« Camera device
    ... dynamic info ») nomme encore l'application apres la fermeture, tant qu'elle
    tourne : y chercher « Client package: » repond « ouverte » bien trop longtemps. L'execution n° 7 s'y est trompee sur trois constats, que seule la liste
    des clients, ecrite a cote, a permis de relire juste ; la n° 10 a montre ou.
    """
    return APP in camera_clients()


def camera_leftovers(count=3):
    """Ou le rapport nomme encore l'application quand la camera est fermee.

    Pour le journal seulement : chaque ligne « Client package » est rendue avec le
    titre de la partie du rapport ou elle se trouve. C'est ce qui dit pourquoi la liste
    des clients est la seule lecture fiable.
    """
    found, section = [], ""
    for line in adb("shell", "dumpsys", "media.camera").splitlines():
        text = " ".join(line.split())
        if text.startswith(("==", "**")):
            section = text
        elif "Client package" in text:
            found.append(f"{section} > {text}")
    return found[:count]


def camera_events(count=3):
    """Les dernieres ouvertures et fermetures de la camera par l'application.

    Pour le journal seulement : une camera ouverte puis reprise s'y lit d'un coup
    d'oeil (CONNECT suivi de DISCONNECT). Le verdict, lui, vient de `camera_open`.
    """
    out = adb("shell", "dumpsys", "media.camera")
    lines = [" ".join(line.split()) for line in out.splitlines() if "CONNECT" in line and APP in line]
    return lines[:count]


def window_flags():
    """Les drapeaux des fenetres de l'application, tels que le telephone les ecrit."""
    out = adb("shell", "dumpsys", "window", "windows")
    flags = []
    for block in re.split(r"\n(?=\s*Window #\d+ )", out):
        if APP + "/" in block.split("\n", 1)[0]:
            flags += [" ".join(line.split()) for line in block.splitlines() if "fl=" in line]
    return flags


def keeps_screen_on():
    """Vrai si une fenetre de l'application porte le drapeau qui interdit la veille."""
    return any(forbids_sleep(line) for line in window_flags())


def forbids_sleep(flags):
    """Lit le drapeau par son nom, ou dans le nombre que d'anciens Android ecrivent."""
    if "KEEP_SCREEN_ON" in flags:
        return True
    number = re.search(r"\bfl=(?:#|0x)?([0-9a-fA-F]+)\b", flags)
    return number is not None and int(number.group(1), 16) & 0x80 != 0


def settled(read, expected, timeout=20):
    """La valeur attendue si elle arrive et tient trois lectures de suite, sinon l'autre.

    Trois de suite : une camera ouverte par le nouvel ecran puis refermee par l'ancien
    donnerait « ouverte » a la premiere lecture.
    """
    deadline = time.time() + timeout
    streak = 0
    while time.time() < deadline:
        streak = streak + 1 if read() == expected else 0
        if streak == 3:
            return expected
        time.sleep(1)
    return not expected


def constat(where, camera, awake):
    """Compare la camera et la veille a ce que l'ecran en cours doit donner."""
    seen_camera = settled(camera_open, camera)
    # Relus tout de suite : la lecture de la veille peut prendre dix secondes.
    clients, events = camera_clients(), camera_events()
    seen_awake = settled(keeps_screen_on, awake, timeout=10)
    said = {True: "ouverte", False: "fermee"}
    kept = {True: "interdite", False: "permise"}
    print(
        f"CONSTAT {where} : camera {said[seen_camera]} (attendu : {said[camera]}), "
        f"veille {kept[seen_awake]} (attendu : {kept[awake]})",
        flush=True,
    )
    # Ce que le telephone a repondu, pour relire un constat sans le rejouer.
    print(f"    clients de la camera : [{clients}]", flush=True)
    print(f"    derniers evenements : {events}", flush=True)
    if not seen_camera:
        print(f"    ce que le rapport garde d'elle : {camera_leftovers()}", flush=True)
    print(f"    drapeaux de la fenetre : {window_flags()}", flush=True)
    if seen_camera != camera:
        ECARTS.append(f"{where} : camera {said[seen_camera]}, attendue {said[camera]}")
    if seen_awake != awake:
        ECARTS.append(f"{where} : veille {kept[seen_awake]}, attendue {kept[awake]}")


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


def session_memory():
    """Ce que la derniere comparaison creee a retenu : mode | formule OCR | groupe."""
    return adb(
        "shell",
        f"sqlite3 {DB} \"SELECT IFNULL(scanMode, '-') || '|' || IFNULL(ocrPattern, '-') || '|' || ocrGroupIndex "
        f"FROM comparison_sessions ORDER BY id DESC LIMIT 1;\"",
    ).strip()


def expect_session_memory(expected, what):
    deadline = time.time() + 15
    while session_memory() != expected and time.time() < deadline:
        time.sleep(1)
    print(f"    Memoire de la comparaison {what} : {session_memory()}", flush=True)
    if session_memory() != expected:
        fail(f"la comparaison devait retenir « {expected} » {what}")


def pick_file(name):
    """Choisit un fichier dans le selecteur d'Android, qui s'ouvre ou non sur son dossier."""
    deadline = time.time() + 10
    while not shown(name) and time.time() < deadline:
        time.sleep(1)
    if not shown(name):
        show("Selecteur de fichiers a l'ouverture")
        tap_description("Show roots")
        tap("Downloads")
    tap(name)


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
    # Plus aucune fenetre « ... isn't responding » : celle du lanceur de l'emulateur a
    # couvert l'application a l'execution n° 14 sans que uiautomator la voie (la lecture
    # montrait l'application dessous, l'appui tombait sur la fenetre). Le reglage cache
    # ces fenetres ; un arret de l'application se verrait quand meme a l'ecran.
    adb("shell", "settings", "put", "global", "hide_error_dialogs", "1", check=False)
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    settle(25)
    today = adb("shell", "date", "+%Y-%m-%d").strip()
    cameras = camera_count()
    print(f"Cameras de l'emulateur : {cameras}", flush=True)
    if cameras < 1:
        fail("outil : l'emulateur n'a pas de camera, la reprise de la camera ne se verifierait pas")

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
    # Ouvert depuis le Suivi, sans changement de mode : le temoin des deux constats.
    # Le NFC ne prend pas la camera ; la veille est interdite tant qu'on scanne.
    constat("perception en NFC, ouverte depuis le Suivi (temoin)", camera=False, awake=True)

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
    constat("etat du stock, hors du scan (temoin)", camera=False, awake=False)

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
    constat("perception passee du NFC a l'OCR par la pastille", camera=True, awake=True)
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
    constat("reprise en OCR, ouverte depuis la fiche (temoin)", camera=True, awake=True)

    # D'un mode a camera a un autre. Le nouvel ecran arrive avant que l'ancien soit
    # retire : l'ancien ne doit lui prendre ni la camera ni l'ecran allume.
    tap("OCR")
    expect("NFC/RFID")
    tap("Code-barres")
    wait_until("dossier rouvert en code-barres", lambda: shown("Filtre") and not shown("NFC/RFID"))
    show("Dossier rouvert en code-barres")
    for label in ("Radios", "Code-barres", "aucun, tous les codes sont acceptés"):
        if not shown(label):
            fail(f"le dossier rouvert en code-barres ne montre pas « {label} »")
    refuse(FORMULE, "la formule de l'OCR ne devait pas devenir un filtre de codes")
    capture("19-passage-en-code-barres")
    constat("passage de l'OCR au code-barres par la pastille", camera=True, awake=True)
    expect_memory(f"BARCODE|{FORMULE}|0|-|-", "apres le passage au code-barres")
    tap("Code-barres")
    expect("NFC/RFID")
    tap("OCR")
    wait_until("dossier rouvert en OCR", lambda: shown("Formule") and not shown("NFC/RFID"))
    if not shown(FORMULE):
        fail("le detour par le code-barres a fait perdre la formule du dossier")
    constat("retour du code-barres a l'OCR par la pastille", camera=True, awake=True)

    # Un detour par le NFC : le dossier s'y rouvre, et sa formule OCR l'attend.
    tap("OCR")
    expect("Code-barres")
    tap("NFC/RFID")
    wait_until("dossier rouvert en NFC", lambda: shown("NFC/RFID") and not shown("Code-barres"))
    refuse("Formule", "le NFC n'a pas de formule")
    constat("passage de l'OCR au NFC par la pastille", camera=False, awake=True)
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
    tap("Importer / exporter")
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
    constat("dossier de codes 2D, ouvert depuis la fiche (temoin)", camera=True, awake=True)

    # 17. Comparer (decision 40) : la comparaison d'un dossier ouvre la camera dans le
    # mode de ce dossier, sans ecran de choix.
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    adb("shell", "am", "force-stop", APP)
    launch()
    tap("Comparer")
    tap("Radios")
    expect("Lancer le scan")
    show("Comparaison du dossier de puces")
    tap("Lancer le scan")
    expect("Liste de référence")
    show("Scan de la comparaison d'un dossier")
    refuse("Code-barres", "l'ecran de choix du mode ne devait plus preceder la camera")
    if not shown("NFC/RFID"):
        fail("la comparaison du dossier de puces ne s'est pas ouverte en NFC")
    capture("20-comparaison-du-dossier")
    constat("comparaison d'un dossier de puces, ouverte depuis sa liste (temoin)", camera=False, awake=True)
    expect_session_memory("NFC|-|0", "a l'ouverture, dans le mode de son dossier")

    # Elle passe a l'OCR : la formule du dossier l'y attend, et le dossier, lui, garde
    # son mode.
    tap("NFC/RFID")
    expect("Code-barres")
    tap("OCR")
    wait_until("comparaison rouverte en OCR", lambda: shown("Formule") and not shown("Code-barres"))
    show("Comparaison rouverte en OCR")
    if not shown(FORMULE):
        fail("la comparaison n'a pas repris la formule de son dossier")
    capture("21-comparaison-en-ocr")
    constat("comparaison passee du NFC a l'OCR par la pastille", camera=True, awake=True)
    expect_session_memory(f"OCR|{FORMULE}|0", "apres le passage a l'OCR")
    expect_memory(f"NFC|{FORMULE}|0|-|-", "apres le changement de mode de sa comparaison")

    # Relancee, elle s'ouvre dans son propre mode, plus dans celui du dossier.
    back()
    expect("Lancer le scan")
    tap("Lancer le scan")
    expect("Liste de référence")
    refuse("Code-barres", "l'ecran de choix du mode ne devait plus preceder la camera")
    for label in ("OCR", "Formule", FORMULE):
        if not shown(label):
            fail(f"la comparaison relancee ne montre pas « {label} »")
    refuse("NFC/RFID", "la comparaison devait se rouvrir dans son propre mode")

    # 18. La comparaison d'un fichier .csv n'a pas de dossier : le mode se demande la
    # premiere fois, puis se retient.
    local = os.path.join(noms.TRAVAIL, FICHIER_REFERENCE)
    with open(local, "wb") as csv:
        csv.write("valeur\r\nREF-0001\r\nREF-0002\r\nREF-0003\r\n".encode("utf-8"))
    adb("push", local, f"/sdcard/Download/{FICHIER_REFERENCE}")
    # Le selecteur de fichiers lit l'index des medias : le fichier doit y entrer.
    adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
        "-d", f"file:///sdcard/Download/{FICHIER_REFERENCE}", check=False)
    adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_file",
        "--arg", f"/sdcard/Download/{FICHIER_REFERENCE}", check=False)
    back()
    expect("Lancer le scan")
    back()
    # Depuis la 1.19, l'import de Comparer est une icone de l'en-tete, puis une feuille.
    tap_description("Importer")
    expect("Importer une liste")
    tap("Fichier .csv")
    time.sleep(2)
    pick_file(FICHIER_REFERENCE)
    expect("Lancer le scan")
    show("Comparaison du fichier .csv")
    for value in ("REF-0001", "REF-0002", "REF-0003"):
        if not shown(value):
            fail(f"la comparaison du fichier ne liste pas {value}")
    expect_session_memory("-|-|0", "a sa creation, avant tout scan")
    tap("Lancer le scan")
    for label in ("OCR", "Code 2D", "Code-barres", "NFC/RFID"):
        expect(label)
    show("Choix du mode, la premiere fois d'un fichier .csv")
    capture("22-choix-du-mode-fichier")
    tap("Code-barres")
    expect("Liste de référence")
    show("Scan de la comparaison d'un fichier")
    refuse("NFC/RFID", "le choix du mode devait laisser la place a la camera")
    refuse("Filtre", "en comparaison, les codes se lisent sans filtre")
    if not shown("Code-barres"):
        fail("la comparaison du fichier ne s'est pas ouverte dans le mode choisi")
    capture("23-comparaison-du-fichier")
    constat("comparaison d'un fichier, ouverte par le choix du mode (temoin)", camera=True, awake=True)
    expect_session_memory("BARCODE|-|0", "apres le choix du mode")

    # Le retour mene a la liste, pas au choix du mode ; relancee, la comparaison ne le
    # redemande pas.
    back()
    expect("Lancer le scan")
    refuse("NFC/RFID", "le retour devait quitter le choix du mode avec la camera")
    tap("Lancer le scan")
    expect("Liste de référence")
    refuse("NFC/RFID", "le mode ne devait se demander qu'une fois")
    if not shown("Code-barres"):
        fail("la comparaison du fichier ne s'est pas rouverte dans son mode")

    # 17. Import et partage (decisions 44 a 47, 1.19) : un fichier devient un dossier,
    # puis l'envoi et la reception se montrent. La liaison elle-meme ne se joue pas ici :
    # l'emulateur n'a pas de Bluetooth, il ne peut que montrer l'attente ou l'echec.
    partage()

    # Le bilan des constats, une fois tout le parcours joue.
    for ecart in ECARTS:
        print(f"ECART : {ecart}", flush=True)
    if ECARTS:
        fail(f"{len(ECARTS)} ecart(s) sur la camera ou la veille pendant le parcours")

    print(
        "VERIFICATION REUSSIE : mise a jour sans perte, suivi, historique, export, "
        "mode et formule retenus par dossier et par comparaison, camera et veille tenues "
        "au changement de mode, import d'un fichier comme dossier, ecrans du partage",
        flush=True,
    )


# Un fichier invente : le journal d'une execution est public.
FICHIER_DOSSIER = "Inventaire_essai.csv"
PERMISSIONS_PROXIMITE = (
    "android.permission.BLUETOOTH_ADVERTISE",
    "android.permission.BLUETOOTH_CONNECT",
    "android.permission.BLUETOOTH_SCAN",
    "android.permission.NEARBY_WIFI_DEVICES",
)


def partage():
    # Le fichier : un numero nomme, un sans nom, un autre nomme.
    local = os.path.join(noms.TRAVAIL, FICHIER_DOSSIER)
    with open(local, "wb") as csv:
        csv.write("valeur;nom\r\nM-1001;DUBOIS Hugo\r\nM-1002;\r\nM-1003;MARTIN Zoé\r\n".encode("utf-8"))
    adb("push", local, f"/sdcard/Download/{FICHIER_DOSSIER}")
    adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
        "-d", f"file:///sdcard/Download/{FICHIER_DOSSIER}", check=False)
    adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_file",
        "--arg", f"/sdcard/Download/{FICHIER_DOSSIER}", check=False)

    # L'application reste sur l'ecran de scan de l'etape precedente : on la relance a neuf.
    adb("shell", "am", "force-stop", APP)
    launch()
    tap("Dossiers")
    tap_description("Importer")
    expect("Importer un dossier")
    for label in ("Fichier .csv", "Autre téléphone"):
        expect(label)
    show("Feuille d'import de l'onglet Dossiers")
    capture("24-importer-un-dossier")
    tap("Fichier .csv")
    time.sleep(2)
    pick_file(FICHIER_DOSSIER)
    expect("Importer un fichier")
    show("Resume de l'import d'un fichier comme dossier")
    for label in ("3 numéros", "dont 2 avec un nom", "Inventaire_essai"):
        if not shown(label):
            fail(f"le resume de l'import ne dit pas « {label} »")
    capture("25-resume-import-dossier")
    # Le bouton seul, pas le titre « Importer un fichier » qui le precede.
    bouton = next((n for n in ui.nodes(screen()) if n.get("text") == "Importer"), None)
    if bouton is None:
        fail("le bouton « Importer » du resume est absent")
    ui.tap(bouton)
    time.sleep(1)
    expect("Reprendre le scan")
    expect("DUBOIS Hugo")
    expect("2 perçus")
    show("Fiche du dossier importe")
    capture("26-dossier-importe")

    # La fiche : « Importer / exporter » et sa feuille.
    tap("Importer / exporter")
    for label in ("Exporter en .csv", "Envoyer à un téléphone", "Importer des noms"):
        expect(label)
    capture("27-feuille-importer-exporter")

    # Le telephone qui envoie : autorisation donnee d'avance, puis l'ecran du code.
    for permission in PERMISSIONS_PROXIMITE:
        adb("shell", "pm", "grant", APP, permission, check=False)
    tap("Envoyer à un téléphone")
    deadline = time.time() + 30
    etat = None
    while etat is None and time.time() < deadline:
        for label, nom in (("En attente de l", "attente"), ("Allume le Bluetooth", "radio eteinte"),
                           ("La liaison n", "liaison impossible"), ("appareils à proximité", "autorisation")):
            if shown(label):
                etat = nom
                break
        time.sleep(1)
    show("Ecran du telephone qui envoie")
    capture("28-envoyer")
    etats = adb("shell", "dumpsys", "package", APP, check=False)
    for permission in PERMISSIONS_PROXIMITE:
        ligne = next((l.strip() for l in etats.splitlines() if permission + ":" in l), "absente")
        print(f"Autorisation {permission} : {ligne}", flush=True)
    journal = adb("shell", "logcat", "-d", "-s", "SuivieMAT-partage:*", "NearbyConnections:*", "NearbyMediums:*", check=False)
    print("Journal de la liaison : " + " | ".join(journal.strip().splitlines()[-12:]), flush=True)
    if etat is None:
        fail("l'ecran d'envoi ne montre ni l'attente ni un echec de la liaison")
    if adb("shell", "pidof", APP, check=False).strip() == "":
        fail("l'application s'est arretee en ouvrant la liaison")
    print(f"Envoi sur l'emulateur : {etat}", flush=True)
    back()

    # Le telephone qui recoit, depuis Comparer : la camera et le cadre de visee.
    back()
    tap("Comparer")
    tap_description("Importer")
    expect("Importer une liste")
    tap("Autre téléphone")
    expect("Vise le code de l")
    show("Ecran du telephone qui recoit")
    capture("29-recevoir")
    constat("reception d'un partage", camera=True, awake=True)
    back()


if __name__ == "__main__":
    main()
