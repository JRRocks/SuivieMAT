#!/usr/bin/env python3
"""Deroule la mise a jour integree de bout en bout sur l'emulateur que voit adb.

L'application installee est une « version 0.1 » (ancienne-version.init.gradle) : la
derniere release GitHub du depot est donc une mise a jour pour elle. Le script suit le
parcours d'un utilisateur — proposition a l'ouverture, « Plus tard », retour dans
l'application, reouverture, recherche a la demande, telechargement, confirmation
d'Android — et controle a la fin que la version installee est bien celle de la release,
puis qu'elle se dit a jour.

Depuis la decision 41, l'application cherche a chaque ouverture et a chaque retour, et
« Plus tard » ne vaut que jusqu'au retour suivant : les etapes 2 et 3 le jouent.

Usage : verifier.py <apk de l'ancienne version>
"""

import json
import re
import sys
import time
import urllib.request

from ui import adb, fail, find, show, tap_text, texts, wait_for

APP = "com.suiviemat.app"
ACTIVITY = f"{APP}/com.scanlist.app.MainActivity"
LATEST = "https://api.github.com/repos/JRRocks/SuivieMAT/releases/latest"


RATE_LIMIT = "https://api.github.com/rate_limit"


def quota():
    """Ce que GitHub accorde encore a cette adresse, celle de l'emulateur aussi.

    L'application se tait quand GitHub ne repond pas : sans cette ligne, un quota
    epuise se lirait comme une recherche qui n'est pas partie.
    """
    try:
        request = urllib.request.Request(RATE_LIMIT, headers={"User-Agent": "verif-maj"})
        core = json.load(urllib.request.urlopen(request, timeout=20))["resources"]["core"]
        return f"{core['remaining']} requetes restantes sur {core['limit']}"
    except Exception as error:  # noqa: BLE001 - un diagnostic ne doit pas faire echouer
        return f"illisible ({error})"


def network_validated():
    """Vrai si Android tient son reseau pour valide : il a reussi a joindre Internet."""
    report = adb("shell", "dumpsys", "connectivity", check=False)
    return re.search(r"Capabilities:[^\]\n]*\bVALIDATED\b", report) is not None


def wait_for_network(timeout=90):
    """Attend que l'emulateur ait vraiment du reseau avant d'ouvrir l'application.

    Il n'en a pas des la fin de son demarrage. L'execution n° 7 a ouvert l'application
    six secondes apres : sa recherche est tombee dans le vide, en silence comme le veut
    la regle, et le quota de l'API n'avait pas bouge. Ne rend pas d'echec : si cette
    lecture se trompe, le parcours le dira, et l'extrait ecrit ici dira pourquoi.
    """
    start = time.time()
    while time.time() - start < timeout:
        if network_validated():
            print(f"Reseau de l'emulateur valide apres {int(time.time() - start)} s", flush=True)
            return
        time.sleep(2)
    report = adb("shell", "dumpsys", "connectivity", check=False)
    seen = [" ".join(line.split())[:300] for line in report.splitlines() if "Capabilities:" in line][:3]
    print(f"Reseau de l'emulateur : pas vu valide en {timeout} s. Ce que dit Android : {seen}", flush=True)


def expect_offer(when):
    """La fenetre « Mise à jour disponible » doit etre la, [when]."""
    if wait_for("Mise à jour disponible", timeout=60) is None:
        print(f"Quota de l'API GitHub pour cette adresse : {quota()}", flush=True)
        fail(f"la mise a jour n'est pas proposee {when}")


def later():
    """« Plus tard » referme la fenetre."""
    tap_text("Plus tard")
    time.sleep(1)
    if find("Mise à jour disponible") is not None:
        fail("« Plus tard » n'a pas referme la fenetre")


def installed_version():
    for line in adb("shell", "dumpsys", "package", APP).splitlines():
        if "versionName=" in line:
            return line.split("versionName=")[1].strip()
    return None


def launch():
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)


def reach_footer():
    """Le pied de l'onglet est sous les quatre modes : on fait defiler jusqu'a lui."""
    for _ in range(4):
        if find("Rechercher une mise à jour") is not None:
            return
        adb("shell", "input", "swipe", "540", "1500", "540", "600", "200")
        time.sleep(1)
    fail("le pied « Rechercher une mise à jour » est introuvable")


def main():
    apk = sys.argv[1]
    request = urllib.request.Request(LATEST, headers={"User-Agent": "verif-maj"})
    release = json.load(urllib.request.urlopen(request))
    expected = release["tag_name"].lstrip("v")
    print(f"Derniere release : {release['tag_name']}, pieces jointes : "
          f"{[(a['name'], a['size'], a.get('digest')) for a in release['assets']]}", flush=True)
    print(f"ABI de l'emulateur : {adb('shell', 'getprop', 'ro.product.cpu.abilist').strip()}", flush=True)

    # Play Protect proposerait d'analyser un APK inconnu : ce n'est pas ce qu'on verifie.
    adb("shell", "settings", "put", "global", "package_verifier_enable", "0")
    adb("shell", "settings", "put", "global", "verifier_verify_adb_installs", "0")
    adb("install", "-r", apk)
    # L'autorisation « installer des applications inconnues » est accordee d'avance :
    # son ecran appartient a Android, pas a l'application.
    adb("shell", "appops", "set", APP, "REQUEST_INSTALL_PACKAGES", "allow")
    print(f"Version installee au depart : {installed_version()}", flush=True)

    wait_for_network()
    print(f"Quota de l'API GitHub pour cette adresse : {quota()}", flush=True)

    # 1. A l'ouverture, la recherche automatique propose la mise a jour.
    launch()
    expect_offer("a l'ouverture")
    show("Proposition a l'ouverture")
    if not any(expected in text for text in texts()):
        fail(f"la fenetre ne cite pas la version {expected}")

    # 2. « Plus tard » ne vaut que jusqu'au retour suivant (decision 41). Tant qu'on
    # reste dans l'application, rien ne revient...
    later()
    time.sleep(8)
    if find("Mise à jour disponible") is not None:
        fail("la fenetre est revenue sans qu'on ait quitte l'application")
    # ... mais passer a autre chose puis revenir la ramene : l'application, restee en
    # memoire, cherche de nouveau.
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    time.sleep(3)
    launch()
    expect_offer("au retour dans l'application")
    show("Proposition au retour dans l'application")

    # 3. Fermee puis rouverte, elle cherche encore, sans attendre six heures.
    later()
    adb("shell", "am", "force-stop", APP)
    time.sleep(2)
    launch()
    expect_offer("a la reouverture")
    show("Proposition a la reouverture")

    # 4. La recherche a la demande la propose aussi.
    later()
    reach_footer()
    show("Pied de l'onglet Nouveau scan")
    tap_text("Rechercher une mise à jour")
    if wait_for("Mise à jour disponible", timeout=60) is None:
        fail("la recherche a la demande ne repropose pas la mise a jour")

    # 5. « Installer » telecharge, controle le fichier, puis ouvre l'installateur d'Android.
    tap_text("Installer")
    time.sleep(2)
    show("Pendant le telechargement")
    update = wait_for("Update", timeout=240)
    if update is None:
        fail("l'installateur d'Android ne s'est pas ouvert")
    show("Confirmation d'Android")
    tap_text("Update")

    # 6. Android remplace l'application.
    deadline = time.time() + 180
    while time.time() < deadline and installed_version() != expected:
        time.sleep(3)
    version = installed_version()
    print(f"Version installee apres la mise a jour : {version}", flush=True)
    if version != expected:
        fail(f"la version installee n'est pas {expected}")

    # 7. La version mise a jour demarre, et se dit a jour.
    time.sleep(3)
    adb("shell", "am", "force-stop", "com.google.android.packageinstaller", check=False)
    launch()
    time.sleep(5)
    if find("Mise à jour disponible") is not None:
        fail("la version a jour propose encore une mise a jour")
    reach_footer()
    show("Pied de l'onglet apres la mise a jour")
    if not any(expected in text for text in texts()):
        fail(f"le pied n'affiche pas la version {expected}")
    tap_text("Rechercher une mise à jour")
    if wait_for("SuivieMAT est à jour", timeout=60, exact=False) is None:
        fail("la version a jour ne repond pas « à jour »")
    show("Reponse de la recherche a la demande")
    print(f"Quota de l'API GitHub pour cette adresse : {quota()}", flush=True)
    print("VERIFICATION REUSSIE : mise a jour proposee a chaque ouverture, installee de bout en bout", flush=True)


if __name__ == "__main__":
    main()
